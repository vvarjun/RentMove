package in.rentmove.api.service;

import in.rentmove.api.model.*;
import in.rentmove.api.repo.*;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * Security deposit ledger: receipt, deductions, settlement proposal, tenant response and refund.
 * Only the owner moves money and lists deductions; the tenant accepts or disputes the proposal.
 * Receipts and refunds are also written to `payments` (type DEPOSIT) for both parties' history.
 */
@Service
public class DepositService {
 private static final Set<Agreement.Status> LIVE = EnumSet.of(Agreement.Status.ACTIVE, Agreement.Status.TERMINATED);

 public record DeductionView(Long id, String category, String description, BigDecimal amount, Long inspectionItemId) {}
 public record View(Long agreementId, Long propertyId, String propertyTitle, String ownerName, String tenantName, String myRole,
                    String agreementStatus, BigDecimal agreedAmount, BigDecimal receivedAmount, LocalDate receivedOn, String status,
                    List<DeductionView> deductions, BigDecimal deductionsTotal, BigDecimal refund, BigDecimal shortfall,
                    Instant proposedAt, BigDecimal proposedRefund, String tenantNote, Instant tenantRespondedAt,
                    BigDecimal refundedAmount, LocalDate refundedOn, String refundMethod, String refundReference,
                    LocalDate tenancyEnd, LocalDate refundDueBy, boolean refundOverdue, boolean canPropose) {}
 public record Receipt(@NotNull @DecimalMin("1") BigDecimal amount, LocalDate receivedOn, @NotNull Payment.Method method,
                       @Size(max = 120) String reference) {}
 public record NewDeduction(@NotNull DepositDeduction.Category category, @NotBlank @Size(max = 300) String description,
                            @NotNull @DecimalMin("1") BigDecimal amount, Long inspectionItemId) {}
 public record Response(boolean accept, @Size(max = 1000) String note) {}
 public record Refund(@NotNull Payment.Method method, @Size(max = 120) String reference, LocalDate refundedOn) {}

 private final AgreementRepository agreements;
 private final DepositAccountRepository accounts;
 private final RentInvoiceRepository invoices;
 private final UtilityBillRepository bills;
 private final InspectionRepository inspections;
 private final JdbcTemplate jdbc;
 private final OutboxService outbox;

 public DepositService(AgreementRepository agreements, DepositAccountRepository accounts, RentInvoiceRepository invoices,
                       UtilityBillRepository bills, InspectionRepository inspections, JdbcTemplate jdbc, OutboxService outbox) {
  this.agreements = agreements; this.accounts = accounts; this.invoices = invoices; this.bills = bills;
  this.inspections = inspections; this.jdbc = jdbc; this.outbox = outbox;
 }

 public static LocalDate today() { return LocalDate.now(DepositRules.INDIA); }

 // ------------------------------------------------------------------ reads
 /** Deposits on the user's active or ended tenancies that have a deposit (or already have an account). */
 @Transactional public List<View> list(AppUser user) {
  List<Agreement> mine = new ArrayList<>(agreements.findByOwnerIdOrderByIdDesc(user.id));
  mine.addAll(agreements.findByTenantIdOrderByIdDesc(user.id));
  List<View> out = new ArrayList<>();
  for (Agreement a : mine) {
   if (!LIVE.contains(a.status)) continue;
   Optional<DepositAccount> existing = accounts.findById(a.id);
   if (existing.isEmpty() && (a.depositAmount == null || a.depositAmount.signum() <= 0)) continue;
   out.add(view(existing.orElseGet(() -> ensure(a)), user));
  }
  return out;
 }

 @Transactional public View get(Long agreementId, AppUser user) {
  Agreement a = party(agreementId, user);
  return view(accounts.findById(a.id).orElseGet(() -> ensure(a)), user);
 }

 // ------------------------------------------------------------------ owner actions
 @Transactional public View recordReceipt(Long agreementId, AppUser owner, Receipt r) {
  DepositAccount d = lockedForOwner(agreementId, owner);
  if (!LIVE.contains(d.agreement.status)) throw bad("The deposit can be recorded only on an active or ended tenancy");
  if (d.status != DepositAccount.Status.AWAITING && d.status != DepositAccount.Status.HELD)
   throw bad("The deposit is already being settled");
  LocalDate on = r.receivedOn() == null ? today() : r.receivedOn();
  if (on.isAfter(today())) throw bad("The date received cannot be in the future");
  BigDecimal amount = DepositRules.money(r.amount());
  BigDecimal total = d.receivedAmount.add(amount);
  if (d.agreedAmount.signum() > 0 && total.compareTo(d.agreedAmount) > 0)
   throw bad("That is more than the agreed deposit of Rs. " + d.agreedAmount.toPlainString());
  insertPayment(d.agreement, d.agreement.tenant, d.agreement.owner, owner, amount, r.method(), r.reference(), on,
    "Security deposit received", "dep-in:" + d.agreementId + ":" + UUID.randomUUID());
  d.receivedAmount = total; d.receivedOn = on; d.status = DepositAccount.Status.HELD; touch(d);
  outbox.email("DEPOSIT_RECEIVED", d.agreement.tenant.email, "Deposit received: " + title(d),
    hello(d.agreement.tenant.name) + d.agreement.owner.name + " recorded that they received Rs. " + amount.toPlainString()
      + " of your security deposit for \"" + title(d) + "\" on " + on + ". Deposit held so far: Rs. " + total.toPlainString()
      + ".\n\nYou can see it on the Deposits page in RentMove. If this is wrong, tell your owner.",
    "DEP:" + d.agreementId + ":IN:" + System.currentTimeMillis());
  return view(accounts.save(d), owner);
 }

 @Transactional public View addDeduction(Long agreementId, AppUser owner, NewDeduction r) {
  DepositAccount d = editableForOwner(agreementId, owner);
  if (r.inspectionItemId() != null) requireMoveOutItem(d.agreementId, r.inspectionItemId());
  DepositDeduction x = new DepositDeduction();
  x.account = d; x.category = r.category(); x.description = r.description().trim(); x.amount = DepositRules.money(r.amount());
  x.inspectionItemId = r.inspectionItemId();
  d.deductions.add(x);
  reopen(d);
  return view(accounts.save(d), owner);
 }

 @Transactional public View removeDeduction(Long agreementId, Long deductionId, AppUser owner) {
  DepositAccount d = editableForOwner(agreementId, owner);
  if (!d.deductions.removeIf(x -> x.id.equals(deductionId))) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Deduction not found");
  reopen(d);
  return view(accounts.save(d), owner);
 }

 /** Adds every unpaid rent invoice and utility bill of this tenancy as a deduction, once each. */
 @Transactional public View addUnpaid(Long agreementId, AppUser owner) {
  DepositAccount d = editableForOwner(agreementId, owner);
  Set<String> have = new HashSet<>();
  d.deductions.forEach(x -> { if (x.sourceKey != null) have.add(x.sourceKey); });
  int added = 0;
  for (RentInvoice inv : invoices.findByAgreementIdOrderByPeriodStartAsc(d.agreementId)) {
   BigDecimal balance = inv.amount.subtract(inv.amountPaid);
   if (inv.status == RentInvoice.Status.VOID || balance.signum() <= 0 || inv.dueDate.isAfter(today()) || have.contains("inv:" + inv.id)) continue;
   d.deductions.add(deduction(d, DepositDeduction.Category.UNPAID_RENT,
     "Unpaid rent " + inv.invoiceNumber + " (" + inv.periodStart + " to " + inv.periodEnd + ")", balance, "inv:" + inv.id));
   added++;
  }
  for (UtilityBill b : bills.findByAgreementIdOrderByDueDateDesc(d.agreementId)) {
   if (b.status != UtilityBill.Status.UNPAID || have.contains("bill:" + b.id)) continue;
   d.deductions.add(deduction(d, DepositDeduction.Category.UNPAID_BILLS,
     "Unpaid " + b.billType.name().toLowerCase(Locale.ROOT) + " bill" + (b.billNumber == null ? "" : " " + b.billNumber)
       + " (" + b.periodStart + " to " + b.periodEnd + ")", b.amount, "bill:" + b.id));
   added++;
  }
  if (added == 0) throw bad("No unpaid rent or bills to add");
  reopen(d);
  return view(accounts.save(d), owner);
 }

 @Transactional public View propose(Long agreementId, AppUser owner) {
  DepositAccount d = editableForOwner(agreementId, owner);
  if (end(d) == null) throw bad("The settlement can be proposed once the tenancy has ended");
  var s = settlement(d);
  d.proposedRefund = s.refund(); d.proposedAt = Instant.now(); d.status = DepositAccount.Status.SETTLEMENT_PROPOSED;
  d.tenantNote = null; d.tenantRespondedAt = null; touch(d);
  StringBuilder lines = new StringBuilder();
  for (DepositDeduction x : d.deductions)
   lines.append("  - ").append(x.description).append(": Rs. ").append(x.amount.toPlainString()).append('\n');
  outbox.email("DEPOSIT_SETTLEMENT_PROPOSED", d.agreement.tenant.email, "Deposit settlement for " + title(d),
    hello(d.agreement.tenant.name) + d.agreement.owner.name + " has proposed how to settle your security deposit for \""
      + title(d) + "\".\n\nDeposit held: Rs. " + s.received().toPlainString() + "\nDeductions: Rs. " + s.deductions().toPlainString()
      + (lines.length() > 0 ? "\n" + lines : "\n") + "Refund to you: Rs. " + s.refund().toPlainString()
      + (s.shortfall().signum() > 0 ? "\nStill owed beyond the deposit: Rs. " + s.shortfall().toPlainString() : "")
      + "\n\nAccept it or dispute it, with your reasons, on the Deposits page in RentMove.",
    "DEP:" + d.agreementId + ":PROPOSED:" + d.proposedAt.toEpochMilli());
  return view(accounts.save(d), owner);
 }

 @Transactional public View refund(Long agreementId, AppUser owner, Refund r) {
  DepositAccount d = lockedForOwner(agreementId, owner);
  if (d.status != DepositAccount.Status.SETTLEMENT_PROPOSED && d.status != DepositAccount.Status.ACCEPTED
    && d.status != DepositAccount.Status.DISPUTED) throw bad("Propose the settlement before recording the refund");
  LocalDate on = r.refundedOn() == null ? today() : r.refundedOn();
  if (on.isAfter(today())) throw bad("The refund date cannot be in the future");
  BigDecimal amount = d.proposedRefund;
  if (amount.signum() > 0)
   insertPayment(d.agreement, d.agreement.owner, d.agreement.tenant, owner, amount, r.method(), r.reference(), on,
     "Security deposit refund", "dep-out:" + d.agreementId);
  d.refundedAmount = amount; d.refundedOn = on; d.refundMethod = r.method().name();
  d.refundReference = blank(r.reference()) ? null : r.reference().trim();
  d.status = DepositAccount.Status.SETTLED; touch(d);
  outbox.email("DEPOSIT_REFUNDED", d.agreement.tenant.email, "Deposit settled: " + title(d),
    hello(d.agreement.tenant.name) + d.agreement.owner.name + (amount.signum() > 0
      ? " recorded a refund of Rs. " + amount.toPlainString() + " of your security deposit on " + on + " (" + r.method().name().replace('_', ' ').toLowerCase(Locale.ROOT) + ")."
      : " recorded that nothing is refunded from your security deposit, after the deductions listed on the Deposits page.")
      + "\n\nThe deposit for \"" + title(d) + "\" is now settled. If you did not receive this, raise it with your owner.",
    "DEP:" + d.agreementId + ":REFUNDED");
  return view(accounts.save(d), owner);
 }

 // ------------------------------------------------------------------ tenant action
 @Transactional public View respond(Long agreementId, AppUser tenant, Response r) {
  DepositAccount d = accounts.findLocked(party(agreementId, tenant).id).orElseThrow(() -> bad("No deposit settlement to respond to"));
  if (!d.agreement.tenant.id.equals(tenant.id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the tenant can respond");
  if (d.status != DepositAccount.Status.SETTLEMENT_PROPOSED) throw bad("There is no open settlement proposal");
  String note = r.note() == null ? "" : r.note().trim();
  if (!r.accept() && note.length() < 5) throw bad("Say what you disagree with (at least 5 characters)");
  d.status = r.accept() ? DepositAccount.Status.ACCEPTED : DepositAccount.Status.DISPUTED;
  d.tenantNote = note.isEmpty() ? null : note; d.tenantRespondedAt = Instant.now(); touch(d);
  outbox.email(r.accept() ? "DEPOSIT_ACCEPTED" : "DEPOSIT_DISPUTED", d.agreement.owner.email,
    (r.accept() ? "Deposit settlement accepted: " : "Deposit settlement disputed: ") + title(d),
    hello(d.agreement.owner.name) + d.agreement.tenant.name + (r.accept()
      ? " accepted your deposit settlement for \"" + title(d) + "\". Record the refund of Rs. " + d.proposedRefund.toPlainString() + " once paid."
      : " disputed your deposit settlement for \"" + title(d) + "\":\n\n" + note
        + "\n\nYou can change the deductions and propose again, or record the refund as proposed.")
      + "\n\nOpen the Deposits page in RentMove.",
    "DEP:" + d.agreementId + ":RESPONSE:" + d.tenantRespondedAt.toEpochMilli());
  return view(accounts.save(d), tenant);
 }

 // ------------------------------------------------------------------ helpers
 private DepositAccount ensure(Agreement a) {
  jdbc.update("INSERT INTO deposit_accounts(agreement_id, agreed_amount) VALUES (?, ?) ON CONFLICT DO NOTHING",
    a.id, a.depositAmount == null ? BigDecimal.ZERO : a.depositAmount);
  return accounts.findById(a.id).orElseThrow();
 }

 private Agreement party(Long agreementId, AppUser user) {
  Agreement a = agreements.findById(agreementId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agreement not found"));
  if (!a.owner.id.equals(user.id) && !a.tenant.id.equals(user.id))
   throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not part of this agreement");
  return a;
 }

 private DepositAccount lockedForOwner(Long agreementId, AppUser owner) {
  Agreement a = party(agreementId, owner);
  if (!a.owner.id.equals(owner.id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the owner can do this");
  ensure(a);
  return accounts.findLocked(a.id).orElseThrow();
 }

 /** Deductions can change while the deposit is held, proposed or disputed, not before it is received or after settling. */
 private DepositAccount editableForOwner(Long agreementId, AppUser owner) {
  DepositAccount d = lockedForOwner(agreementId, owner);
  if (d.status == DepositAccount.Status.AWAITING) throw bad("Record the deposit received first");
  if (d.status == DepositAccount.Status.SETTLED) throw bad("This deposit is already settled");
  return d;
 }

 /** Any change after a proposal withdraws it: the owner proposes again. */
 private void reopen(DepositAccount d) {
  if (d.status == DepositAccount.Status.SETTLEMENT_PROPOSED || d.status == DepositAccount.Status.ACCEPTED
    || d.status == DepositAccount.Status.DISPUTED) {
   d.status = DepositAccount.Status.HELD; d.proposedRefund = null; d.proposedAt = null;
  }
  touch(d);
 }

 private void requireMoveOutItem(Long agreementId, Long itemId) {
  boolean ok = inspections.findByAgreementIdAndKind(agreementId, Inspection.Kind.MOVE_OUT)
    .map(i -> i.items.stream().anyMatch(it -> it.id.equals(itemId))).orElse(false);
  if (!ok) throw bad("That item is not on this tenancy's move-out inspection");
 }

 private DepositDeduction deduction(DepositAccount d, DepositDeduction.Category c, String text, BigDecimal amount, String key) {
  DepositDeduction x = new DepositDeduction();
  x.account = d; x.category = c; x.description = text.length() > 300 ? text.substring(0, 300) : text;
  x.amount = DepositRules.money(amount); x.sourceKey = key;  // invoice and bill ids are global, so the key is unique
  return x;
 }

 private void insertPayment(Agreement a, AppUser payer, AppUser payee, AppUser recordedBy, BigDecimal amount, Payment.Method method,
                            String reference, LocalDate on, String note, String key) {
  String ref = blank(reference) ? "DEP-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT) : reference.trim();
  jdbc.update("INSERT INTO payments(payment_type,agreement_id,payer_id,payee_id,amount,method,reference,status,paid_at,recorded_by,note,idempotency_key) "
      + "VALUES ('DEPOSIT',?,?,?,?,?,?,'SUCCESS',?,?,?,?) ON CONFLICT (idempotency_key) DO NOTHING",
    a.id, payer.id, payee.id, amount, method.name(), ref, Timestamp.from(on.atStartOfDay(DepositRules.INDIA).toInstant()),
    recordedBy.id, note, key);
 }

 /**
  * Daily job: while a refund is past its due date, remind the owner once a week and copy the tenant.
  * @return the number of emails queued
  */
 @Transactional public int remindOverdueRefunds(LocalDate today) {
  int queued = 0;
  for (DepositAccount d : accounts.findByStatusNot(DepositAccount.Status.SETTLED)) {
   if (d.receivedAmount.signum() <= 0) continue;
   Agreement a = d.agreement;
   LocalDate due = DepositRules.refundDueBy(DepositRules.tenancyEnd(a.status.name(), a.endDate, a.terminatedAt, today));
   var week = DepositRules.overdueReminderWeek(due, today);
   if (week.isEmpty()) continue;
   var s = settlement(d);
   String amount = "Rs " + DepositRules.money(d.status == DepositAccount.Status.ACCEPTED && d.proposedRefund != null ? d.proposedRefund : s.refund()).toPlainString();
   long late = java.time.temporal.ChronoUnit.DAYS.between(due, today);
   String key = "DEP:" + a.id + ":OVERDUE:" + week.getAsInt();
   if (outbox.email("DEPOSIT_REFUND_OVERDUE", a.owner.email, "Deposit refund overdue: " + title(d),
     hello(a.owner.name) + "The security deposit refund for \"" + title(d) + "\" was due on " + due + " and is now " + late
       + " day" + (late == 1 ? "" : "s") + " late. The amount to refund is " + amount + ".\n\n"
       + (d.status == DepositAccount.Status.HELD || d.status == DepositAccount.Status.DISPUTED
          ? "Propose the settlement on the Deposits page in RentMove, listing any deductions with the move-out inspection as evidence."
          : "Record the refund on the Deposits page in RentMove once you have paid it."), key + ":OWNER")) queued++;
   if (outbox.email("DEPOSIT_REFUND_OVERDUE", a.tenant.email, "Your deposit refund is overdue: " + title(d),
     hello(a.tenant.name) + "Your security deposit refund for \"" + title(d) + "\" was due on " + due
       + ". We have reminded " + a.owner.name + ". You can follow the settlement on the Deposits page in RentMove.", key + ":TENANT")) queued++;
  }
  return queued;
 }

 private LocalDate end(DepositAccount d) {
  Agreement a = d.agreement;
  return DepositRules.tenancyEnd(a.status.name(), a.endDate, a.terminatedAt, today());
 }

 private DepositRules.Settlement settlement(DepositAccount d) {
  return DepositRules.settle(d.receivedAmount, d.deductions.stream().map(x -> x.amount).toList());
 }

 private View view(DepositAccount d, AppUser user) {
  Agreement a = d.agreement;
  var s = settlement(d);
  LocalDate end = end(d), due = DepositRules.refundDueBy(end);
  boolean overdue = due != null && d.status != DepositAccount.Status.SETTLED && d.receivedAmount.signum() > 0 && today().isAfter(due);
  boolean canPropose = end != null && (d.status == DepositAccount.Status.HELD || d.status == DepositAccount.Status.DISPUTED);
  return new View(a.id, a.property.id, a.property.title, a.owner.name, a.tenant.name, a.owner.id.equals(user.id) ? "OWNER" : "TENANT",
    a.status.name(), d.agreedAmount, d.receivedAmount, d.receivedOn, d.status.name(),
    d.deductions.stream().map(x -> new DeductionView(x.id, x.category.name(), x.description, x.amount, x.inspectionItemId)).toList(),
    s.deductions(), s.refund(), s.shortfall(), d.proposedAt, d.proposedRefund, d.tenantNote, d.tenantRespondedAt,
    d.refundedAmount, d.refundedOn, d.refundMethod, d.refundReference, end, due, overdue, canPropose);
 }

 private static void touch(DepositAccount d) { d.updatedAt = Instant.now(); }
 private static String title(DepositAccount d) { return d.agreement.property.title; }
 private static String hello(String name) { return "Hello" + (blank(name) ? "" : " " + name.trim()) + ",\n\n"; }
 private static boolean blank(String s) { return s == null || s.isBlank(); }
 private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
}
