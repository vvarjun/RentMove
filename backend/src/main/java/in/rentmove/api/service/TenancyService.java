package in.rentmove.api.service;

import in.rentmove.api.model.Agreement;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.model.RentInvoice;
import in.rentmove.api.repo.AgreementRepository;
import in.rentmove.api.repo.RentInvoiceRepository;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * The running tenancy: notice to move out, late fees on unpaid rent, upcoming invoices and renewal offers.
 * Notice moves the agreement's end date earlier, so invoicing, deposits and availability follow it without
 * special cases; the original end date is kept so the notice can be withdrawn.
 */
@Service
public class TenancyService {
 private static final Logger log = LoggerFactory.getLogger(TenancyService.class);
 public record Notice(@NotNull LocalDate moveOutDate, @Size(max = 500) String reason) {}

 private final AgreementRepository agreements;
 private final RentInvoiceRepository invoices;
 private final BillingService billing;
 private final AgreementService agreementService;
 private final OutboxService outbox;
 private final TransactionTemplate tx;

 public TenancyService(AgreementRepository agreements, RentInvoiceRepository invoices, BillingService billing,
                       AgreementService agreementService, OutboxService outbox, TransactionTemplate tx) {
  this.agreements = agreements; this.invoices = invoices; this.billing = billing;
  this.agreementService = agreementService; this.outbox = outbox; this.tx = tx;
 }

 // ------------------------------------------------------------------ notice
 @Transactional public AgreementService.View giveNotice(Long id, AppUser actor, Notice n) {
  Agreement a = party(id, actor);
  if (a.status != Agreement.Status.ACTIVE) throw bad("Notice can only be given on an active tenancy");
  if (a.noticeGivenAt != null) throw bad("Notice has already been given on this tenancy");
  LocalDate today = DepositService.today();
  String problem = TenancyRules.checkMoveOut(n.moveOutDate(), today, a.noticeDays, a.startDate, a.endDate);
  if (problem != null) throw bad(problem);
  a.noticeGivenAt = Instant.now(); a.noticeGivenBy = actor; a.noticeReason = blank(n.reason()) ? null : n.reason().trim();
  a.moveOutDate = n.moveOutDate(); a.originalEndDate = a.endDate; a.endDate = n.moveOutDate();
  for (RentInvoice inv : invoices.findByAgreementIdOrderByPeriodStartAsc(a.id)) {
   if (inv.status == RentInvoice.Status.VOID || inv.status == RentInvoice.Status.PAID) continue;
   if (inv.periodStart.isAfter(a.moveOutDate)) {
    if (inv.amountPaid.signum() == 0) { inv.status = RentInvoice.Status.VOID; invoices.save(inv); }
   } else if (inv.periodEnd.isAfter(a.moveOutDate)) {
    BigDecimal prorated = BillingService.proratedRent(a.rentAmount, inv.periodStart, a.moveOutDate).add(inv.lateFee);
    if (prorated.compareTo(inv.amountPaid) >= 0) { inv.periodEnd = a.moveOutDate; inv.amount = prorated; invoices.save(inv); }
   }
  }
  agreements.save(a);
  AppUser other = other(a, actor);
  outbox.email("TENANCY_NOTICE", other.email, "Notice to end the tenancy: " + a.property.title,
    hello(other.name) + actor.name + " has given notice to end the tenancy of \"" + a.property.title + "\". The last day of the tenancy is "
      + a.moveOutDate + "." + (a.noticeReason == null ? "" : "\n\nReason given: " + a.noticeReason)
      + "\n\nRent is charged up to that day. Plan the move-out inspection and the deposit settlement on the Deposits page in RentMove.",
    "AGR:" + a.id + ":NOTICE:" + a.noticeGivenAt.getEpochSecond());
  return agreementService.get(a.id, actor);
 }

 @Transactional public AgreementService.View withdrawNotice(Long id, AppUser actor) {
  Agreement a = party(id, actor);
  if (a.noticeGivenAt == null) throw bad("No notice has been given");
  if (!a.noticeGivenBy.id.equals(actor.id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the person who gave notice can withdraw it");
  if (a.status != Agreement.Status.ACTIVE || !DepositService.today().isBefore(a.moveOutDate)) throw bad("The move-out date has passed");
  LocalDate moveOut = a.moveOutDate;
  a.endDate = a.originalEndDate;
  for (RentInvoice inv : invoices.findByAgreementIdOrderByPeriodStartAsc(a.id)) {
   if (inv.status == RentInvoice.Status.VOID && inv.periodStart.isAfter(moveOut) && inv.amountPaid.signum() == 0) {
    inv.status = RentInvoice.Status.ISSUED; invoices.save(inv);
   } else if (inv.status != RentInvoice.Status.VOID && inv.periodEnd.equals(moveOut)) {
    LocalDate full = inv.periodStart.plusMonths(1).minusDays(1);
    inv.periodEnd = a.endDate != null && a.endDate.isBefore(full) ? a.endDate : full;
    inv.amount = BillingService.proratedRent(a.rentAmount, inv.periodStart, inv.periodEnd).add(inv.lateFee);
    invoices.save(inv);
   }
  }
  AppUser other = other(a, actor);
  outbox.email("TENANCY_NOTICE_WITHDRAWN", other.email, "Notice withdrawn: " + a.property.title,
    hello(other.name) + actor.name + " has withdrawn the notice to end the tenancy of \"" + a.property.title
      + "\". The tenancy continues until " + a.endDate + ".", "AGR:" + a.id + ":NOTICE_WITHDRAWN:" + a.noticeGivenAt.getEpochSecond());
  a.noticeGivenAt = null; a.noticeGivenBy = null; a.noticeReason = null; a.moveOutDate = null; a.originalEndDate = null;
  agreements.save(a);
  return agreementService.get(a.id, actor);
 }

 // ------------------------------------------------------------------ daily steps
 /** Creates the invoices falling due in the next week for every active tenancy, reminders on or off. */
 public int generateUpcomingInvoices(LocalDate today) {
  int n = 0;
  for (Agreement a : agreements.findByStatus(Agreement.Status.ACTIVE)) {
   try { tx.executeWithoutResult(s -> billing.generateInvoices(a, today.plusDays(7))); n++; }
   catch (RuntimeException e) { log.warn("Invoice generation failed for agreement {}: {}", a.id, e.toString()); }
  }
  return n;
 }

 /** Adds the agreed one-time late fee to rent invoices still unpaid after the grace period. */
 @Transactional public int applyLateFees(LocalDate today) {
  int n = 0;
  for (RentInvoice inv : invoices.findLateFeeCandidates(today)) {
   Agreement a = inv.agreement;
   if (!TenancyRules.lateFeeDue(inv.dueDate, a.lateFeeGraceDays, today, true, false)) continue;
   BigDecimal fee = TenancyRules.lateFee(a.lateFeeType, a.lateFeeValue, a.rentAmount);
   if (fee.signum() <= 0) continue;
   inv.lateFee = fee; inv.amount = inv.amount.add(fee); inv.lateFeeAppliedOn = today;
   if (inv.status == RentInvoice.Status.ISSUED) inv.status = RentInvoice.Status.OVERDUE;
   invoices.save(inv); n++;
   String text = "A late fee of Rs " + fee.toPlainString() + " has been added to rent invoice " + inv.invoiceNumber + " for \""
     + a.property.title + "\", which was due on " + inv.dueDate + ". The agreement allows " + a.lateFeeGraceDays
     + " days' grace. The amount now due is Rs " + inv.amount.subtract(inv.amountPaid).toPlainString() + ".";
   outbox.email("RENT_LATE_FEE", inv.tenant.email, "Late fee added: " + inv.invoiceNumber, hello(inv.tenant.name) + text
     + "\n\nPay on the Rent & bills page in RentMove.", "INV:" + inv.id + ":LATE_FEE");
   outbox.email("RENT_LATE_FEE", inv.owner.email, "Late fee charged: " + inv.invoiceNumber, hello(inv.owner.name) + text,
     "INV:" + inv.id + ":LATE_FEE:OWNER");
  }
  return n;
 }

 /** Once per agreement, in its last weeks: invite both parties to agree a renewal before it ends. */
 @Transactional public int offerRenewals(LocalDate today) {
  int n = 0;
  for (Agreement a : agreements.findByStatus(Agreement.Status.ACTIVE)) {
   if (a.termType != Agreement.TermType.LONG_TERM || a.noticeGivenAt != null || !TenancyRules.renewalOfferDue(a.endDate, today)) continue;
   String body = "The 11-month agreement for \"" + a.property.title + "\" ends on " + a.endDate + ". If you would like to continue, "
     + "request a renewal on the Agreements page in RentMove. A renewal is a fresh 11-month agreement with fresh stamp duty, "
     + "approved by both of you; nothing renews automatically. If you are moving on, plan the move-out inspection on the Deposits page.";
   if (outbox.email("RENEWAL_OFFER", a.owner.email, "Agreement ending on " + a.endDate + ": " + a.property.title,
     hello(a.owner.name) + body, "AGR:" + a.id + ":RENEWAL_OFFER:" + a.endDate + ":OWNER")) n++;
   if (outbox.email("RENEWAL_OFFER", a.tenant.email, "Your agreement ends on " + a.endDate + ": " + a.property.title,
     hello(a.tenant.name) + body, "AGR:" + a.id + ":RENEWAL_OFFER:" + a.endDate + ":TENANT")) n++;
  }
  return n;
 }

 // ------------------------------------------------------------------ helpers
 private Agreement party(Long id, AppUser user) {
  Agreement a = agreements.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agreement not found"));
  if (!a.owner.id.equals(user.id) && !a.tenant.id.equals(user.id))
   throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not part of this agreement");
  return a;
 }
 private static AppUser other(Agreement a, AppUser me) { return a.owner.id.equals(me.id) ? a.tenant : a.owner; }
 private static String hello(String name) { return "Hello" + (blank(name) ? "" : " " + name.trim()) + ",\n\n"; }
 private static boolean blank(String s) { return s == null || s.isBlank(); }
 private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
}
