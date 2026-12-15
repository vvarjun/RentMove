package in.rentmove.api.service;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.service.AccountingRules.Entry;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;

/** Tax details, GST on RentMove's fees, TDS for high-rent tenants, and the owner's accounting export. */
@Service
public class TaxService {
 public record Profile(@Size(max = 160) String legalName, @Size(max = 10) String pan, @Size(max = 15) String gstin) {}
 public record FeeRow(LocalDate date, String description, String reference, BigDecimal gross, BigDecimal taxable,
                      BigDecimal cgst, BigDecimal sgst, BigDecimal igst) {}
 public record RentGst(Long propertyId, String propertyTitle, String propertyType, String note) {}
 public record OwnerSummary(int fy, String label, Profile profile, List<FeeRow> fees, FeeRow total, List<RentGst> rent, String note) {}
 public record TdsRow(Long agreementId, String propertyTitle, String landlord, String landlordPan, BigDecimal monthlyRent,
                      BigDecimal rentInYear, TaxRules.Tds tds) {}
 public record TenantSummary(int fy, String label, List<TdsRow> tenancies, String note) {}

 private final JdbcTemplate jdbc;
 public TaxService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

 // ------------------------------------------------------------------ profile
 public Profile profile(AppUser user) {
  return jdbc.query("SELECT legal_name, pan, gstin FROM tax_profiles WHERE user_id = ?",
    (rs, i) -> new Profile(rs.getString(1), rs.getString(2), rs.getString(3)), user.id).stream().findFirst().orElse(new Profile(null, null, null));
 }

 public Profile save(AppUser user, Profile p) {
  String pan = upper(p.pan()), gstin = upper(p.gstin()), name = p.legalName() == null || p.legalName().isBlank() ? null : p.legalName().trim();
  if (pan != null && !TaxRules.validPan(pan)) throw bad("Enter a PAN like ABCDE1234F");
  if (gstin != null) {
   if (!TaxRules.validGstin(gstin)) throw bad("This GSTIN is not valid. Check it against your registration certificate.");
   if (pan == null) pan = gstin.substring(2, 12);
   else if (!gstin.substring(2, 12).equals(pan)) throw bad("The GSTIN must contain your PAN (characters 3 to 12)");
  }
  jdbc.update("""
    INSERT INTO tax_profiles(user_id, legal_name, pan, gstin) VALUES (?,?,?,?)
    ON CONFLICT (user_id) DO UPDATE SET legal_name = excluded.legal_name, pan = excluded.pan, gstin = excluded.gstin, updated_at = now()""",
    user.id, name, pan, gstin);
  return profile(user);
 }

 // ------------------------------------------------------------------ owner: GST on fees
 public OwnerSummary owner(AppUser owner, int fy) {
  requireOwner(owner);
  Profile profile = profile(owner);
  LocalDate from = LocalDate.of(fy, 4, 1), to = LocalDate.of(fy + 1, 3, 31);
  List<FeeRow> fees = new ArrayList<>();
  for (Fee f : fees(owner, profile, from, to)) {
   TaxRules.GstSplit g = TaxRules.splitInclusive(f.gross(), f.stateCode());
   fees.add(new FeeRow(f.date(), f.description(), f.reference(), g.gross(), g.taxable(), g.cgst(), g.sgst(), g.igst()));
  }
  FeeRow total = new FeeRow(null, "Total", null, sum(fees, FeeRow::gross), sum(fees, FeeRow::taxable), sum(fees, FeeRow::cgst),
    sum(fees, FeeRow::sgst), sum(fees, FeeRow::igst));
  List<RentGst> rent = jdbc.query("SELECT id, title, property_type FROM properties WHERE owner_id = ? AND category = 'RENT' ORDER BY id",
    (rs, i) -> new RentGst(rs.getLong(1), rs.getString(2), rs.getString(3), TaxRules.rentGst(rs.getString(3))), owner.id);
  return new OwnerSummary(fy, label(fy), profile, fees, total, rent,
    "RentMove's commission and Premium price include GST at 18%. "
      + (profile.gstin() == null ? "Add your GSTIN to have these shown as business purchases you can claim input tax credit on."
         : "With your GSTIN on file you can claim the GST shown as input tax credit.")
      + " Figures are a guide; your accountant should confirm them.");
 }

 private record Fee(LocalDate date, String description, String reference, BigDecimal gross, String stateCode) {}
 private List<Fee> fees(AppUser owner, Profile profile, LocalDate from, LocalDate to) {
  String gstinState = profile.gstin() == null ? null : profile.gstin().substring(0, 2);
  List<Fee> out = new ArrayList<>();
  jdbc.query("""
    SELECT (p.paid_at AT TIME ZONE 'Asia/Kolkata')::date, p.payment_type, p.reference, p.amount, pr.state, pr.title
      FROM payments p LEFT JOIN agreements a ON a.id = p.agreement_id LEFT JOIN properties pr ON pr.id = a.property_id
     WHERE p.payer_id = ? AND p.status = 'SUCCESS' AND p.payment_type IN ('COMMISSION', 'SUBSCRIPTION')
       AND (p.paid_at AT TIME ZONE 'Asia/Kolkata')::date BETWEEN ? AND ? ORDER BY p.paid_at""", rs -> {
   boolean premium = "SUBSCRIPTION".equals(rs.getString(2));
   out.add(new Fee(rs.getDate(1).toLocalDate(), premium ? "RentMove Premium" : "Agreement commission - " + rs.getString(6),
     rs.getString(3), rs.getBigDecimal(4), stateCode(gstinState, rs.getString(5))));
  }, owner.id, Date.valueOf(from), Date.valueOf(to));
  jdbc.query("""
    SELECT s.check_in, s.id, s.commission_amount, pr.state, pr.title FROM short_stay_bookings s JOIN properties pr ON pr.id = s.property_id
     WHERE s.owner_id = ? AND s.status = 'CONFIRMED' AND s.commission_amount > 0 AND s.check_in BETWEEN ? AND ? ORDER BY s.check_in""", rs -> {
   out.add(new Fee(rs.getDate(1).toLocalDate(), "Short stay commission - " + rs.getString(5), "STAY-" + rs.getLong(2),
     rs.getBigDecimal(3), stateCode(gstinState, rs.getString(4))));
  }, owner.id, Date.valueOf(from), Date.valueOf(to));
  out.sort(Comparator.comparing(Fee::date));
  return out;
 }
 /** The buyer's state: from their GSTIN if registered, otherwise the property's state (Kerala or elsewhere). */
 private static String stateCode(String gstinState, String propertyState) {
  if (gstinState != null) return gstinState;
  return propertyState == null || propertyState.trim().equalsIgnoreCase("Kerala") ? TaxRules.PLATFORM_STATE_CODE : "OTHER";
 }

 // ------------------------------------------------------------------ tenant: TDS
 public TenantSummary tenant(AppUser tenant, int fy) {
  LocalDate from = LocalDate.of(fy, 4, 1), to = LocalDate.of(fy + 1, 3, 31);
  List<TdsRow> rows = jdbc.query("""
    SELECT a.id, p.title, o.name, tp.pan, a.rent_amount,
           coalesce((SELECT sum(i.amount - i.late_fee) FROM rent_invoices i WHERE i.agreement_id = a.id AND i.status <> 'VOID'
                     AND i.period_start BETWEEN ? AND ?), 0),
           CASE WHEN a.status = 'TERMINATED' AND a.terminated_at IS NOT NULL
                THEN least(coalesce(a.end_date, (a.terminated_at AT TIME ZONE 'Asia/Kolkata')::date), (a.terminated_at AT TIME ZONE 'Asia/Kolkata')::date)
                ELSE a.end_date END
      FROM agreements a JOIN properties p ON p.id = a.property_id JOIN app_users o ON o.id = a.owner_id
      LEFT JOIN tax_profiles tp ON tp.user_id = a.owner_id
     WHERE a.tenant_id = ? AND a.status IN ('ACTIVE', 'TERMINATED') AND a.start_date <= ? AND (a.end_date IS NULL OR a.end_date >= ?)
     ORDER BY a.id DESC""", (rs, i) -> {
   BigDecimal rent = rs.getBigDecimal(5);
   Date end = rs.getDate(7);
   return new TdsRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rent, rs.getBigDecimal(6),
     TaxRules.tds194IB(fy, rent, rs.getBigDecimal(6), end == null ? null : end.toLocalDate(), rs.getString(4) != null));
  }, Date.valueOf(from), Date.valueOf(to), tenant.id, Date.valueOf(to), Date.valueOf(from));
  return new TenantSummary(fy, label(fy), rows,
    "Section 194-IB applies to individuals and HUFs not required to have their accounts audited. If it applies, deduct the TDS "
      + "from the rent for the month shown, deposit it with Form 26QC using your PAN and the landlord's (no TAN needed), and give "
      + "the landlord Form 16C. This is a guide, not tax advice.");
 }

 // ------------------------------------------------------------------ owner: accounting export
 public byte[] accountingCsv(AppUser owner, LocalDate from, LocalDate to) {
  requireOwner(owner);
  if (from == null || to == null || to.isBefore(from)) throw bad("Choose a start date on or before the end date");
  if (from.plusDays(ReportService.MAX_STATEMENT_DAYS).isBefore(to)) throw bad("An export can cover at most two years");
  Profile profile = profile(owner);
  Date f = Date.valueOf(from), t = Date.valueOf(to);
  List<List<Entry>> vouchers = new ArrayList<>();
  jdbc.query("""
    SELECT i.due_date, i.invoice_number, u.name, p.title, i.amount, i.late_fee, i.period_start, i.period_end
      FROM rent_invoices i JOIN agreements a ON a.id = i.agreement_id JOIN properties p ON p.id = a.property_id JOIN app_users u ON u.id = i.tenant_id
     WHERE i.owner_id = ? AND i.status <> 'VOID' AND i.due_date BETWEEN ? AND ?""", rs -> {
   vouchers.add(AccountingRules.rentInvoice(rs.getDate(1).toLocalDate(), rs.getString(2), rs.getString(3), rs.getString(4),
     rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getDate(7) + " to " + rs.getDate(8)));
  }, owner.id, f, t);
  jdbc.query("""
    SELECT b.due_date, coalesce(b.bill_number, 'BILL-' || b.id), u.name, initcap(replace(b.bill_type, '_', ' ')) || ' bill, ' || p.title, b.amount
      FROM utility_bills b JOIN properties p ON p.id = b.property_id JOIN app_users u ON u.id = b.tenant_id
     WHERE b.owner_id = ? AND b.status <> 'VOID' AND b.due_date BETWEEN ? AND ?""", rs -> {
   vouchers.add(AccountingRules.billRaised(rs.getDate(1).toLocalDate(), rs.getString(2), rs.getString(3), rs.getString(4), rs.getBigDecimal(5)));
  }, owner.id, f, t);
  jdbc.query("""
    SELECT (p.paid_at AT TIME ZONE 'Asia/Kolkata')::date, coalesce(p.reference, 'PAY-' || p.id), u.name, p.amount, p.payment_type, p.method
      FROM payments p JOIN app_users u ON u.id = p.payer_id
     WHERE p.payee_id = ? AND p.status = 'SUCCESS' AND p.payment_type IN ('RENT', 'BILL', 'DEPOSIT')
       AND (p.paid_at AT TIME ZONE 'Asia/Kolkata')::date BETWEEN ? AND ?""", rs -> {
   String type = rs.getString(5);
   vouchers.add(AccountingRules.receipt(rs.getDate(1).toLocalDate(), rs.getString(2), rs.getString(3), rs.getBigDecimal(4),
     "DEPOSIT".equals(type), (type.equals("RENT") ? "Rent" : type.equals("BILL") ? "Bill payment" : "Security deposit")
       + " from " + rs.getString(3) + (rs.getString(6) == null ? "" : " by " + ReportService.method(rs.getString(6)))));
  }, owner.id, f, t);
  String gstinState = profile.gstin() == null ? null : profile.gstin().substring(0, 2);
  jdbc.query("""
    SELECT (p.paid_at AT TIME ZONE 'Asia/Kolkata')::date, coalesce(p.reference, 'PAY-' || p.id), p.amount, p.payment_type, pr.state
      FROM payments p LEFT JOIN agreements a ON a.id = p.agreement_id LEFT JOIN properties pr ON pr.id = a.property_id
     WHERE p.payer_id = ? AND p.status = 'SUCCESS' AND p.payment_type IN ('COMMISSION', 'SUBSCRIPTION')
       AND (p.paid_at AT TIME ZONE 'Asia/Kolkata')::date BETWEEN ? AND ?""", rs -> {
   boolean premium = "SUBSCRIPTION".equals(rs.getString(4));
   vouchers.add(AccountingRules.feePaid(rs.getDate(1).toLocalDate(), rs.getString(2), premium ? "RentMove Premium" : "RentMove commission",
     TaxRules.splitInclusive(rs.getBigDecimal(3), stateCode(gstinState, rs.getString(5))), premium ? "Premium subscription" : "Agreement commission"));
  }, owner.id, f, t);
  jdbc.query("""
    SELECT s.check_in, s.id, pr.title, s.total, s.commission_amount, pr.state, s.check_out
      FROM short_stay_bookings s JOIN properties pr ON pr.id = s.property_id
     WHERE s.owner_id = ? AND s.status = 'CONFIRMED' AND s.check_in BETWEEN ? AND ?""", rs -> {
   vouchers.add(AccountingRules.stayPayout(rs.getDate(1).toLocalDate(), "STAY-" + rs.getLong(2), rs.getString(3), rs.getBigDecimal(4),
     TaxRules.splitInclusive(rs.getBigDecimal(5), stateCode(gstinState, rs.getString(6))), "Short stay " + rs.getDate(1) + " to " + rs.getDate(7)));
  }, owner.id, f, t);
  vouchers.sort(Comparator.comparing((List<Entry> v) -> v.get(0).date()).thenComparing(v -> v.get(0).voucherNo()));

  StringBuilder sb = new StringBuilder("﻿");
  sb.append(ReportRules.csvLine("Date", "Voucher type", "Voucher no", "Ledger", "Debit", "Credit", "Narration"));
  for (List<Entry> v : vouchers) {
   if (!AccountingRules.balanced(v)) throw new IllegalStateException("Unbalanced voucher " + v.get(0).voucherNo());
   for (Entry e : v) sb.append(ReportRules.csvLine(e.date(), e.voucherType(), e.voucherNo(), e.ledger(), e.debit(), e.credit(), e.narration()));
  }
  return sb.toString().getBytes(StandardCharsets.UTF_8);
 }

 // ------------------------------------------------------------------ helpers
 public static String label(int fy) { return "FY " + fy + "-" + String.format("%02d", (fy + 1) % 100); }
 private static BigDecimal sum(List<FeeRow> rows, java.util.function.Function<FeeRow, BigDecimal> f) {
  return rows.stream().map(f).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, java.math.RoundingMode.HALF_UP);
 }
 private static String upper(String s) { return s == null || s.isBlank() ? null : s.trim().toUpperCase(Locale.ROOT).replace(" ", ""); }
 private static void requireOwner(AppUser u) { if (u.role != AppUser.Role.OWNER) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Owner account required"); }
 private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
}
