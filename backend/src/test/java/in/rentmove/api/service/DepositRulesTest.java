package in.rentmove.api.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DepositRulesTest {
 private static BigDecimal rs(String v) { return new BigDecimal(v); }

 @Test void refundIsReceivedMinusDeductions() {
  var s = DepositRules.settle(rs("44000"), List.of(rs("8800"), rs("1500.50")));
  assertEquals(rs("44000.00"), s.received());
  assertEquals(rs("10300.50"), s.deductions());
  assertEquals(rs("33699.50"), s.refund());
  assertEquals(rs("0.00"), s.shortfall());
 }

 @Test void deductionsBeyondTheDepositBecomeAShortfallNotANegativeRefund() {
  var s = DepositRules.settle(rs("20000"), List.of(rs("22000"), rs("640")));
  assertEquals(rs("0.00"), s.refund());
  assertEquals(rs("2640.00"), s.shortfall());
 }

 @Test void noDeductionsRefundsEverything() {
  var s = DepositRules.settle(rs("10000"), List.of());
  assertEquals(rs("10000.00"), s.refund());
  assertEquals(rs("0.00"), s.deductions());
 }

 @Test void tenancyEndIsTerminationDateInIndiaOrAPassedEndDate() {
  LocalDate today = LocalDate.of(2027, 3, 10);
  // 20:00 UTC on 1 March is 01:30 on 2 March in India.
  assertEquals(LocalDate.of(2027, 3, 2),
    DepositRules.tenancyEnd("TERMINATED", LocalDate.of(2027, 8, 31), Instant.parse("2027-03-01T20:00:00Z"), today));
  assertEquals(LocalDate.of(2027, 3, 9), DepositRules.tenancyEnd("ACTIVE", LocalDate.of(2027, 3, 9), null, today));
  assertNull(DepositRules.tenancyEnd("ACTIVE", LocalDate.of(2027, 3, 10), null, today), "ends today: not yet over");
  assertNull(DepositRules.tenancyEnd("ACTIVE", null, null, today));
  assertNull(DepositRules.tenancyEnd("CANCELLED", LocalDate.of(2027, 1, 1), Instant.parse("2027-01-01T00:00:00Z"), today));
 }

 @Test void refundIsDueThirtyDaysAfterTheEnd() {
  assertEquals(LocalDate.of(2027, 4, 1), DepositRules.refundDueBy(LocalDate.of(2027, 3, 2)));
  assertNull(DepositRules.refundDueBy(null));
 }
 @Test void overdueRefundRemindersGoOutWeeklyFromTheDayAfterTheDueDate() {
  LocalDate due = LocalDate.of(2027, 1, 30);
  assertTrue(DepositRules.overdueReminderWeek(due, due).isEmpty());
  assertTrue(DepositRules.overdueReminderWeek(null, due).isEmpty());
  assertEquals(0, DepositRules.overdueReminderWeek(due, due.plusDays(1)).getAsInt());
  assertEquals(0, DepositRules.overdueReminderWeek(due, due.plusDays(7)).getAsInt());
  assertEquals(1, DepositRules.overdueReminderWeek(due, due.plusDays(8)).getAsInt());
  assertEquals(DepositRules.MAX_REMINDER_WEEKS - 1, DepositRules.overdueReminderWeek(due, due.plusDays(7L * DepositRules.MAX_REMINDER_WEEKS)).getAsInt());
  assertTrue(DepositRules.overdueReminderWeek(due, due.plusDays(7L * DepositRules.MAX_REMINDER_WEEKS + 1)).isEmpty());
 }
}
