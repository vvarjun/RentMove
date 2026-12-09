package in.rentmove.api.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static in.rentmove.api.service.ShortStayCancellationPolicy.*;
import static org.junit.jupiter.api.Assertions.*;

class ShortStayCancellationPolicyTest {
 private final LocalDate date = LocalDate.of(2027, 1, 2);
 private final Instant checkIn = Instant.parse("2027-01-02T08:30:00Z");
 private final BigDecimal paid = new BigDecimal("101.01");

 @Test void guestGetsFullRefundAtOrBefore24HourBoundary() {
  for (Instant time : new Instant[]{checkIn.minusSeconds(86401), checkIn.minusSeconds(86400)}) {
   Decision decision = evaluate(date, time, paid, Actor.GUEST);
   assertTrue(decision.allowed());
   assertEquals(100, decision.refundPercent());
   assertEquals(paid, decision.refundAmount());
   assertEquals(checkIn, decision.checkInAt());
  }
 }
 @Test void guestGetsHalfBeforeCheckInInsideCutoff() {
  Decision decision = evaluate(date, checkIn.minusSeconds(86399), paid, Actor.GUEST);
  assertTrue(decision.allowed());
  assertEquals(50, decision.refundPercent());
  assertEquals(new BigDecimal("50.51"), decision.refundAmount());
 }
 @Test void guestCannotCancelAtOrAfterCheckIn() {
  for (Instant time : new Instant[]{checkIn, checkIn.plusSeconds(1)}) {
   Decision decision = evaluate(date, time, paid, Actor.GUEST);
   assertFalse(decision.allowed());
   assertEquals(new BigDecimal("0.00"), decision.refundAmount());
  }
 }
 @Test void ownerCancellationReturnsFullAmountEvenAfterCheckIn() {
  Decision decision = evaluate(date, checkIn.plusSeconds(1), paid, Actor.OWNER);
  assertTrue(decision.allowed());
  assertEquals(100, decision.refundPercent());
  assertEquals(paid, decision.refundAmount());
 }
 @Test void rejectsInvalidAmounts() {
  assertThrows(IllegalArgumentException.class, () -> evaluate(date, checkIn, new BigDecimal("-1.00"), Actor.OWNER));
  assertThrows(ArithmeticException.class, () -> evaluate(date, checkIn, new BigDecimal("1.001"), Actor.OWNER));
 }
}
