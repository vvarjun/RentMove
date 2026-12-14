package in.rentmove.api.service;

import in.rentmove.api.model.Agreement;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.model.RentInvoice;
import in.rentmove.api.repo.AgreementRepository;
import in.rentmove.api.repo.RentInvoiceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

/**
 * Emails tenants before and after rent is due. Runs once a day (09:00 India time by default) and
 * writes to notification_outbox; the insights notifier worker delivers the emails.
 *
 * <p>Safe to run on several API instances and to re-run: every email has a dedupe key and the outbox
 * ignores duplicates. Each agreement and invoice is handled in its own transaction, so one bad row
 * never stops the rest.
 */
@Service public class RentReminderService {
 private static final Logger log = LoggerFactory.getLogger(RentReminderService.class);
 private static final String INSERT = "INSERT INTO notification_outbox(kind,recipient_email,subject,body,dedupe_key) "
   + "VALUES (?,?,?,?,?) ON CONFLICT (dedupe_key) DO NOTHING";
 private static final String INSERT_PHONE = "INSERT INTO notification_outbox(kind,channel,recipient_phone,subject,body,params,dedupe_key) "
   + "VALUES (?,?,?,?,?,?::jsonb,?) ON CONFLICT (dedupe_key) DO NOTHING";
 private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

 public record RunSummary(int agreements, int invoicesChecked, int messagesQueued, int failures) {}

 private final AgreementRepository agreements;
 private final RentInvoiceRepository invoices;
 private final BillingService billing;
 private final JdbcTemplate jdbc;
 private final TransactionTemplate tx;
 private final NotificationService notifications;
 private final boolean enabled;
 private final ZoneId zone;
 private final RentReminderPlan.Settings settings;
 private final boolean smsEnabled, whatsappEnabled;

 public RentReminderService(AgreementRepository agreements, RentInvoiceRepository invoices, BillingService billing,
                            JdbcTemplate jdbc, TransactionTemplate tx, NotificationService notifications,
                            @Value("${app.reminders.enabled:true}") boolean enabled,
                            @Value("${app.reminders.zone:Asia/Kolkata}") String zone,
                            @Value("${app.reminders.lead-days:3}") int leadDays,
                            @Value("${app.reminders.overdue-every-days:7}") int overdueEveryDays,
                            @Value("${app.reminders.max-overdue:3}") int maxOverdue,
                            @Value("${app.reminders.sms-enabled:false}") boolean smsEnabled,
                            @Value("${app.reminders.whatsapp-enabled:false}") boolean whatsappEnabled) {
  this.agreements = agreements; this.invoices = invoices; this.billing = billing; this.jdbc = jdbc; this.tx = tx;
  this.notifications = notifications; this.enabled = enabled; this.zone = ZoneId.of(zone);
  this.settings = new RentReminderPlan.Settings(leadDays, overdueEveryDays, maxOverdue);
  this.smsEnabled = smsEnabled; this.whatsappEnabled = whatsappEnabled;
 }

 public LocalDate today() { return LocalDate.now(zone); }

 @Scheduled(cron = "${app.reminders.cron:0 0 9 * * *}", zone = "${app.reminders.zone:Asia/Kolkata}")
 public void scheduledRun() {
  if (!enabled) return;
  RunSummary s = run(today());
  log.info("Rent reminders: {} agreements, {} open invoices checked, {} messages queued, {} failures",
    s.agreements(), s.invoicesChecked(), s.messagesQueued(), s.failures());
 }

 /** One pass for the given day. Not @Transactional on purpose: each step commits on its own. */
 public RunSummary run(LocalDate today) {
  int agreementCount = 0, checked = 0, queued = 0, failures = 0;
  LocalDate through = today.plusDays(settings.leadDays());
  // Invoices are otherwise created only when someone opens the Rent page, so make sure the ones
  // falling due soon exist before deciding what to send.
  for (Agreement a : agreements.findByStatus(Agreement.Status.ACTIVE)) {
   if (!a.rentRemindersEnabled) continue;
   agreementCount++;
   try { tx.executeWithoutResult(s -> billing.generateInvoices(a, through)); }
   catch (RuntimeException e) { failures++; log.warn("Rent reminders: invoice generation failed for agreement {}: {}", a.id, e.toString()); }
  }
  for (RentInvoice inv : invoices.findOpenForReminders(through)) {
   checked++;
   Optional<RentReminderPlan.Step> step = RentReminderPlan.stepFor(inv.dueDate, today, settings);
   if (step.isEmpty()) continue;
   try {
    Integer n = tx.execute(s -> {
     int sent = 0;
     RentReminderPlan.Invoice pi = planInvoice(inv);
     for (RentReminderPlan.Email e : RentReminderPlan.emailsFor(pi, step.get())) if (queue(e)) sent++;
     sent += queuePhone(inv.tenant, RentReminderPlan.shortMessage(pi, step.get()), "RENT:" + inv.id + ":" + step.get().keySuffix());
     if (sent > 0) jdbc.update("UPDATE rent_invoices SET last_reminder_at = now() WHERE id = ?", inv.id);
     return sent;
    });
    queued += n == null ? 0 : n;
   } catch (RuntimeException e) {
    failures++;
    log.warn("Rent reminders: could not queue reminder for invoice {}: {}", inv.id, e.toString());
   }
  }
  return new RunSummary(agreementCount, checked, queued, failures);
 }

 /** The owner's "Send reminder" button. Works even when automatic reminders are off. */
 @Transactional public BillingService.InvoiceView remindNow(Long invoiceId, AppUser actor) {
  RentInvoice inv = invoices.findById(invoiceId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invoice not found"));
  if (!inv.owner.id.equals(actor.id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the owner can send a rent reminder");
  if (inv.status == RentInvoice.Status.VOID || balance(inv).signum() <= 0)
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This invoice has nothing left to pay");
  RentReminderPlan.Invoice pi = planInvoice(inv);
  RentReminderPlan.Email email = RentReminderPlan.manualEmail(pi, today());
  if (!queue(email))
   throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "A reminder for this invoice was already sent today");
  queuePhone(inv.tenant, RentReminderPlan.shortManual(pi, today()), email.dedupeKey());
  inv.lastReminderAt = java.time.Instant.now();
  invoices.save(inv);
  return billing.invoiceView(inv);
 }

 /** Turns automatic reminders on or off for one tenancy. Owner only. */
 @Transactional public boolean setEnabled(Long agreementId, AppUser actor, boolean on) {
  Agreement a = agreements.findById(agreementId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agreement not found"));
  if (!a.owner.id.equals(actor.id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the owner can change rent reminders");
  a.rentRemindersEnabled = on;
  agreements.save(a);
  return on;
 }

 private boolean queue(RentReminderPlan.Email e) {
  if (e.to() == null || e.to().isBlank()) return false;
  boolean queued = jdbc.update(INSERT, e.kind(), cut(e.to(), 200), cut(e.subject(), 200), e.body(), cut(e.dedupeKey(), 120)) == 1;
  if (queued) notifications.fromEmail(e.kind(), e.to(), e.subject(), e.body(), e.dedupeKey());
  return queued;
 }

 /** SMS and/or WhatsApp copies for a tenant who opted in, when this deployment sends that channel. */
 private int queuePhone(AppUser tenant, RentReminderPlan.ShortMessage m, String baseKey) {
  if (tenant.phone == null || tenant.phone.isBlank()) return 0;
  int n = 0;
  if (smsEnabled && tenant.smsReminders && queuePhone("SMS", tenant.phone, m, baseKey + ":SMS")) n++;
  if (whatsappEnabled && tenant.whatsappReminders && queuePhone("WHATSAPP", tenant.phone, m, baseKey + ":WA")) n++;
  return n;
 }
 private boolean queuePhone(String channel, String phone, RentReminderPlan.ShortMessage m, String key) {
  String params;
  try { params = JSON.writeValueAsString(m.params()); }
  catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); }
  return jdbc.update(INSERT_PHONE, m.kind(), channel, phone, m.kind(), m.text(), params, cut(key, 120)) == 1;
 }

 private static RentReminderPlan.Invoice planInvoice(RentInvoice inv) {
  return new RentReminderPlan.Invoice(inv.id, inv.invoiceNumber, inv.agreement.property.title, inv.tenant.name, inv.tenant.email,
    inv.owner.name, inv.owner.email, inv.dueDate, balance(inv));
 }
 private static BigDecimal balance(RentInvoice inv) { return inv.amount.subtract(inv.amountPaid); }
 private static String cut(String s, int max) { return s.length() <= max ? s : s.substring(0, max); }
}
