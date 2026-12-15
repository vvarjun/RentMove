package in.rentmove.api.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Double-entry vouchers for an owner's accounting export (one row per ledger line, Tally and Zoho style). Every
 * voucher balances: total debits equal total credits. Tenants are party ledgers; security deposits are liabilities.
 */
public final class AccountingRules {
 private AccountingRules() {}
 public static final String BANK = "Bank", LATE_FEES = "Late fee income", DEPOSITS = "Security deposits held",
   UTILITIES = "Utility recoveries", INPUT_CGST = "Input CGST", INPUT_SGST = "Input SGST", INPUT_IGST = "Input IGST";

 public record Entry(LocalDate date, String voucherType, String voucherNo, String ledger, BigDecimal debit, BigDecimal credit, String narration) {}

 /** Rent charged to the tenant: income, with any late fee in its own ledger. Residential rent is GST-exempt. */
 public static List<Entry> rentInvoice(LocalDate date, String no, String tenant, String property, BigDecimal amount, BigDecimal lateFee, String period) {
  List<Entry> v = new ArrayList<>();
  String why = "Rent " + period + ", " + property + " (GST exempt)";
  v.add(dr(date, "Sales", no, tenant, amount, why));
  v.add(cr(date, "Sales", no, "Rent income - " + property, amount.subtract(lateFee), why));
  if (lateFee.signum() > 0) v.add(cr(date, "Sales", no, LATE_FEES, lateFee, "Late fee on " + no));
  return v;
 }

 /** A utility bill passed on to the tenant. */
 public static List<Entry> billRaised(LocalDate date, String no, String tenant, String what, BigDecimal amount) {
  return List.of(dr(date, "Journal", no, tenant, amount, what), cr(date, "Journal", no, UTILITIES, amount, what));
 }

 /** Money received from the tenant against their account (rent or a bill), or as a security deposit. */
 public static List<Entry> receipt(LocalDate date, String no, String tenant, BigDecimal amount, boolean deposit, String narration) {
  return List.of(dr(date, "Receipt", no, BANK, amount, narration), cr(date, "Receipt", no, deposit ? DEPOSITS : tenant, amount, narration));
 }

 /** A RentMove fee paid by the owner (GST-inclusive): expense, input tax credit and bank. */
 public static List<Entry> feePaid(LocalDate date, String no, String ledger, TaxRules.GstSplit gst, String narration) {
  List<Entry> v = new ArrayList<>();
  v.add(dr(date, "Payment", no, ledger, gst.taxable(), narration));
  if (gst.cgst().signum() > 0) v.add(dr(date, "Payment", no, INPUT_CGST, gst.cgst(), narration));
  if (gst.sgst().signum() > 0) v.add(dr(date, "Payment", no, INPUT_SGST, gst.sgst(), narration));
  if (gst.igst().signum() > 0) v.add(dr(date, "Payment", no, INPUT_IGST, gst.igst(), narration));
  v.add(cr(date, "Payment", no, BANK, gst.gross(), narration));
  return v;
 }

 /** A short stay settled to the owner: the guest's payment is income; RentMove's commission (GST-inclusive) is kept back. */
 public static List<Entry> stayPayout(LocalDate date, String no, String property, BigDecimal gross, TaxRules.GstSplit commission, String narration) {
  List<Entry> v = new ArrayList<>();
  v.add(dr(date, "Receipt", no, BANK, gross.subtract(commission.gross()), narration));
  v.add(dr(date, "Receipt", no, "RentMove commission", commission.taxable(), narration));
  if (commission.cgst().signum() > 0) v.add(dr(date, "Receipt", no, INPUT_CGST, commission.cgst(), narration));
  if (commission.sgst().signum() > 0) v.add(dr(date, "Receipt", no, INPUT_SGST, commission.sgst(), narration));
  if (commission.igst().signum() > 0) v.add(dr(date, "Receipt", no, INPUT_IGST, commission.igst(), narration));
  v.add(cr(date, "Receipt", no, "Short stay income - " + property, gross, narration));
  return v;
 }

 public static boolean balanced(List<Entry> voucher) {
  BigDecimal d = BigDecimal.ZERO, c = BigDecimal.ZERO;
  for (Entry e : voucher) { if (e.debit() != null) d = d.add(e.debit()); if (e.credit() != null) c = c.add(e.credit()); }
  return d.compareTo(c) == 0;
 }

 private static Entry dr(LocalDate d, String t, String no, String ledger, BigDecimal amt, String why) { return new Entry(d, t, no, ledger, amt, null, why); }
 private static Entry cr(LocalDate d, String t, String no, String ledger, BigDecimal amt, String why) { return new Entry(d, t, no, ledger, null, amt, why); }
}
