package in.rentmove.api.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.*;

class TaxRulesTest {
 private static BigDecimal bd(String s) { return new BigDecimal(s); }

 @Test void panAndGstinChecks() {
  assertTrue(TaxRules.validPan("ABCPN1234F"));
  assertFalse(TaxRules.validPan("ABCPN1234"));
  assertTrue(TaxRules.validGstin("27AAPFU0939F1ZV"), "published sample GSTIN");
  assertFalse(TaxRules.validGstin("27AAPFU0939F1ZA"), "wrong check character");
  assertFalse(TaxRules.validGstin("00AAPFU0939F1ZV"), "no such state");
  assertTrue(TaxRules.validGstin("32ABCPN1234F1ZB"));
 }

 @Test void gstInsideAFeeSplitsByState() {
  var kerala = TaxRules.splitInclusive(bd("1180"), "32");
  assertEquals(bd("1000.00"), kerala.taxable());
  assertEquals(bd("90.00"), kerala.cgst()); assertEquals(bd("90.00"), kerala.sgst()); assertEquals(bd("0.00"), kerala.igst());
  var karnataka = TaxRules.splitInclusive(bd("1100"), "29");
  assertEquals(bd("932.20"), karnataka.taxable()); assertEquals(bd("167.80"), karnataka.igst());
  var odd = TaxRules.splitInclusive(bd("1100"), "32");
  assertEquals(bd("1100.00"), odd.taxable().add(odd.cgst()).add(odd.sgst()), "parts add back to the fee");
 }

 @Test void tdsAppliesOnlyAboveFiftyThousandAMonth() {
  var none = TaxRules.tds194IB(2026, bd("50000"), bd("600000"), null, true);
  assertFalse(none.applies());
  var full = TaxRules.tds194IB(2026, bd("60000"), bd("720000"), null, true);
  assertTrue(full.applies());
  assertEquals(bd("2"), full.ratePercent()); assertEquals(bd("14400.00"), full.amount());
  assertEquals(YearMonth.of(2027, 3), full.deductionMonth());
  assertEquals(LocalDate.of(2027, 4, 30), full.form26qcDue()); assertEquals(LocalDate.of(2027, 5, 15), full.form16cDue());
 }

 @Test void tdsIsDeductedInTheLastMonthAndCappedAtThatMonthsRent() {
  var early = TaxRules.tds194IB(2026, bd("55000"), bd("330000"), LocalDate.of(2026, 9, 30), true);
  assertEquals(YearMonth.of(2026, 9), early.deductionMonth());
  assertEquals(bd("6600.00"), early.amount());
  var noPan = TaxRules.tds194IB(2026, bd("60000"), bd("720000"), null, false);
  assertEquals(bd("20"), noPan.ratePercent());
  assertEquals(bd("60000.00"), noPan.amount(), "20% of the year is more than one month's rent");
  var old = TaxRules.tds194IB(2023, bd("60000"), bd("720000"), LocalDate.of(2024, 6, 30), true);
  assertEquals(bd("5"), old.ratePercent(), "5% before October 2024");
 }

 @Test void everyVoucherBalances() {
  LocalDate d = LocalDate.of(2027, 1, 5);
  assertTrue(AccountingRules.balanced(AccountingRules.rentInvoice(d, "RM-1", "Arun", "Flat", bd("22500"), bd("500"), "Jan")));
  assertTrue(AccountingRules.balanced(AccountingRules.receipt(d, "R-1", "Arun", bd("22500"), false, "Rent")));
  assertTrue(AccountingRules.balanced(AccountingRules.feePaid(d, "C-1", "RentMove commission", TaxRules.splitInclusive(bd("1100"), "32"), "Commission")));
  assertTrue(AccountingRules.balanced(AccountingRules.stayPayout(d, "S-1", "Cottage", bd("9000"), TaxRules.splitInclusive(bd("630"), "29"), "Stay")));
  assertTrue(AccountingRules.balanced(AccountingRules.billRaised(d, "B-1", "Arun", "Electricity", bd("1850"))));
 }
}
