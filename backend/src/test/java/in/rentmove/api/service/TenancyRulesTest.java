package in.rentmove.api.service;

import in.rentmove.api.model.Agreement.LateFeeType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class TenancyRulesTest {
 private static final BigDecimal RENT = new BigDecimal("22000");
 private static final LocalDate DUE = LocalDate.of(2027, 1, 5);

 @Test void lateFeesAreCappedAtTenPercentOfRent() {
  assertNull(TenancyRules.checkLateFee(LateFeeType.NONE, null, 5, RENT));
  assertNull(TenancyRules.checkLateFee(LateFeeType.FLAT, new BigDecimal("2200"), 5, RENT));
  assertNotNull(TenancyRules.checkLateFee(LateFeeType.FLAT, new BigDecimal("2201"), 5, RENT));
  assertNull(TenancyRules.checkLateFee(LateFeeType.PERCENT, new BigDecimal("10"), 0, RENT));
  assertNotNull(TenancyRules.checkLateFee(LateFeeType.PERCENT, new BigDecimal("10.5"), 5, RENT));
  assertNotNull(TenancyRules.checkLateFee(LateFeeType.FLAT, BigDecimal.ZERO, 5, RENT));
  assertNotNull(TenancyRules.checkLateFee(LateFeeType.FLAT, new BigDecimal("500"), 31, RENT));
 }

 @Test void feeIsFlatOrAShareOfRent() {
  assertEquals(new BigDecimal("500.00"), TenancyRules.lateFee(LateFeeType.FLAT, new BigDecimal("500"), RENT));
  assertEquals(new BigDecimal("550.00"), TenancyRules.lateFee(LateFeeType.PERCENT, new BigDecimal("2.5"), RENT));
  assertEquals(new BigDecimal("0.00"), TenancyRules.lateFee(LateFeeType.NONE, new BigDecimal("500"), RENT));
 }

 @Test void feeIsChargedOnceAfterTheGracePeriod() {
  assertFalse(TenancyRules.lateFeeDue(DUE, 5, DUE.plusDays(5), true, false), "last day of grace");
  assertTrue(TenancyRules.lateFeeDue(DUE, 5, DUE.plusDays(6), true, false));
  assertFalse(TenancyRules.lateFeeDue(DUE, 5, DUE.plusDays(6), false, false), "paid");
  assertFalse(TenancyRules.lateFeeDue(DUE, 5, DUE.plusDays(6), true, true), "already charged");
  assertTrue(TenancyRules.lateFeeDue(DUE, 0, DUE.plusDays(1), true, false));
 }

 @Test void moveOutRespectsTheNoticePeriodAndTheTerm() {
  LocalDate today = LocalDate.of(2027, 1, 10), start = LocalDate.of(2026, 10, 1), end = LocalDate.of(2027, 8, 31);
  assertNull(TenancyRules.checkMoveOut(today.plusDays(30), today, 30, start, end));
  assertTrue(TenancyRules.checkMoveOut(today.plusDays(29), today, 30, start, end).contains("2027-02-09"));
  assertNotNull(TenancyRules.checkMoveOut(end, today, 30, start, end));
  assertNotNull(TenancyRules.checkMoveOut(null, today, 30, start, end));
 }

 @Test void renewalIsOfferedInTheLastWeeksOnly() {
  LocalDate end = LocalDate.of(2027, 8, 31);
  assertFalse(TenancyRules.renewalOfferDue(end, end.minusDays(TenancyRules.RENEWAL_OFFER_DAYS + 1)));
  assertTrue(TenancyRules.renewalOfferDue(end, end.minusDays(TenancyRules.RENEWAL_OFFER_DAYS)));
  assertTrue(TenancyRules.renewalOfferDue(end, end));
  assertFalse(TenancyRules.renewalOfferDue(end, end.plusDays(1)));
  assertFalse(TenancyRules.renewalOfferDue(null, end));
 }

 @Test void proratedRentCountsDaysInTheMonth() {
  assertEquals(new BigDecimal("22000.00"), BillingService.proratedRent(RENT, LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31)));
  assertEquals(new BigDecimal("10645.16"), BillingService.proratedRent(RENT, LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 15)));
 }
}
