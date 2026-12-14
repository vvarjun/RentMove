package in.rentmove.api.service;

import in.rentmove.api.service.ReportRules.Lease;
import in.rentmove.api.service.ReportRules.Span;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReportRulesTest {
 private static LocalDate d(int y, int m, int day) { return LocalDate.of(y, m, day); }

 @Test void overlappingSpansCountOnceAndMonthsAreClipped() {
  var spans = List.of(new Span(d(2026, 10, 1), d(2027, 8, 31)), new Span(d(2026, 11, 10), d(2026, 11, 12)));
  var nov = ReportRules.occupancy(spans, YearMonth.of(2026, 11), d(2027, 1, 1));
  assertEquals(30, nov.occupiedDays()); assertEquals(30, nov.countedDays());
  assertEquals(new BigDecimal("100.0"), nov.percent());
  var sep = ReportRules.occupancy(spans, YearMonth.of(2026, 9), d(2027, 1, 1));
  assertEquals(0, sep.occupiedDays());
 }

 @Test void currentMonthCountsOnlyDaysSoFar() {
  var o = ReportRules.occupancy(List.of(new Span(d(2026, 12, 11), null)), YearMonth.of(2026, 12), d(2026, 12, 20));
  assertEquals(10, o.occupiedDays()); assertEquals(20, o.countedDays());
  assertEquals(new BigDecimal("50.0"), o.percent());
  assertNull(ReportRules.occupancy(List.of(), YearMonth.of(2027, 1), d(2026, 12, 20)).percent(), "future month");
 }

 @Test void forecastProratesStartsAndEnds() {
  var leases = List.of(new Lease(new BigDecimal("30000"), d(2026, 10, 1), d(2027, 2, 14)),
                       new Lease(new BigDecimal("31000"), d(2027, 1, 17), null));
  var f = ReportRules.forecast(leases, YearMonth.of(2027, 1), 3);
  assertEquals("2027-01", f.get(0).month());
  assertEquals(new BigDecimal("45000.00"), f.get(0).expectedRent()); // 30000 + 31000 * 15/31
  assertEquals(new BigDecimal("46000.00"), f.get(1).expectedRent()); // 30000 * 14/28 + 31000
  assertEquals(1, f.get(1).leasesEnding());
  assertEquals(new BigDecimal("31000.00"), f.get(2).expectedRent());
 }

 @Test void csvQuotesAndDefusesFormulas() {
  assertEquals("a,\"b,c\",\"say \"\"hi\"\"\",,12.50\r\n", ReportRules.csvLine("a", "b,c", "say \"hi\"", null, new BigDecimal("12.50")));
  assertEquals("'=HYPERLINK(1),'-x,-5\r\n", ReportRules.csvLine("=HYPERLINK(1)", "-x", new BigDecimal("-5")));
 }
}
