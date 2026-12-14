package in.rentmove.api.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StampDutyTest {
 private static LocalDate d(int y, int m, int day) { return LocalDate.of(y, m, day); }

 @Test void elevenMonthKeralaLeaseIsAFlatFiveHundred() {
  var e = StampDuty.lease("Kerala", d(2027, 1, 1), d(2027, 11, 30));
  assertEquals("LESS_THAN_ONE_YEAR", e.band());
  assertEquals(new BigDecimal("500"), e.duty());
  assertFalse(e.registrationCompulsory());
  assertEquals(334, e.termDays());
  assertTrue(e.basis().contains("No. 33"));
 }

 @Test void oneDayShortOfAYearIsStillUnderOneYear() {
  assertEquals("LESS_THAN_ONE_YEAR", StampDuty.lease("kerala ", d(2027, 3, 1), d(2028, 2, 28)).band());
 }

 @Test void aFullYearMovesToThePercentageBandAndNeedsRegistration() {
  var e = StampDuty.lease("Kerala", d(2027, 1, 1), d(2027, 12, 31));
  assertEquals("ONE_TO_FIVE_YEARS", e.band());
  assertNull(e.duty(), "needs a property valuation, so no figure");
  assertEquals(10, e.valuePercent());
  assertEquals(new BigDecimal("500"), e.minimumDuty());
  assertTrue(e.registrationCompulsory());
 }

 @Test void longerBandsFollowTheSchedule() {
  assertEquals(10, StampDuty.lease("Kerala", d(2027, 1, 1), d(2031, 12, 31)).valuePercent());
  assertEquals(20, StampDuty.lease("Kerala", d(2027, 1, 1), d(2032, 1, 1)).valuePercent(), "five years and a day");
  assertEquals(35, StampDuty.lease("Kerala", d(2027, 1, 1), d(2046, 12, 31)).valuePercent());
  assertEquals(60, StampDuty.lease("Kerala", d(2027, 1, 1), d(2056, 12, 31)).valuePercent());
  assertEquals(90, StampDuty.lease("Kerala", d(2027, 1, 1), d(2060, 1, 1)).valuePercent());
  assertEquals("NO_DEFINITE_TERM", StampDuty.lease("Kerala", d(2027, 1, 1), null).band());
 }

 @Test void otherStatesGetNoFigure() {
  var e = StampDuty.lease("Karnataka", d(2027, 1, 1), d(2027, 11, 30));
  assertFalse(e.kerala());
  assertNull(e.duty());
  assertTrue(e.advice().contains("Karnataka"));
 }

 @Test void endBeforeStartIsRejected() {
  assertThrows(IllegalArgumentException.class, () -> StampDuty.lease("Kerala", d(2027, 2, 1), d(2027, 1, 31)));
 }

 @Test void theLongestAgreementRentMoveAllowsStaysUnderOneYear() {
  for (LocalDate s = d(2027, 1, 1); s.getYear() < 2029; s = s.plusDays(1))
   assertEquals("LESS_THAN_ONE_YEAR", StampDuty.lease("Kerala", s, s.plusMonths(11).minusDays(1)).band(), s.toString());
 }
}
