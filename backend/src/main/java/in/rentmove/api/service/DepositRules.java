package in.rentmove.api.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/** Pure deposit rules, unit-tested without a database. */
public final class DepositRules {
 private DepositRules(){}

 /** Matches the default clause in the 11-month agreement: refund within 30 days of vacating. */
 public static final int REFUND_DAYS = 30;
 public static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

 public record Settlement(BigDecimal received, BigDecimal deductions, BigDecimal refund, BigDecimal shortfall) {}

 /** Refund = received minus deductions, never below zero; anything beyond the deposit is a shortfall the tenant still owes. */
 public static Settlement settle(BigDecimal received, List<BigDecimal> deductionAmounts) {
  BigDecimal total = deductionAmounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
  BigDecimal r = money(received), t = money(total);
  BigDecimal diff = r.subtract(t);
  return new Settlement(r, t, diff.signum() > 0 ? diff : money(BigDecimal.ZERO), diff.signum() < 0 ? diff.negate() : money(BigDecimal.ZERO));
 }

 /**
  * The day the tenancy ended, or null while it is still running: the termination date for a
  * terminated agreement, otherwise the end date once it has passed.
  */
 public static LocalDate tenancyEnd(String status, LocalDate endDate, Instant terminatedAt, LocalDate today) {
  if ("TERMINATED".equals(status) && terminatedAt != null) return LocalDate.ofInstant(terminatedAt, INDIA);
  if ("ACTIVE".equals(status) && endDate != null && endDate.isBefore(today)) return endDate;
  return null;
 }

 /** Weekly reminders while a refund is overdue, for at most this many weeks. */
 public static final int MAX_REMINDER_WEEKS = 8;

 /**
  * Which overdue-refund reminder is due today: 0 on the first day after the due date, 1 a week later, and so on;
  * empty while the refund is not overdue or after {@link #MAX_REMINDER_WEEKS} reminders. The caller sends each
  * week's reminder at most once, so a missed daily run is caught up the next day.
  */
 public static java.util.OptionalInt overdueReminderWeek(LocalDate dueBy, LocalDate today) {
  if (dueBy == null || !today.isAfter(dueBy)) return java.util.OptionalInt.empty();
  long week = (java.time.temporal.ChronoUnit.DAYS.between(dueBy, today) - 1) / 7;
  return week < MAX_REMINDER_WEEKS ? java.util.OptionalInt.of((int) week) : java.util.OptionalInt.empty();
 }

 public static LocalDate refundDueBy(LocalDate tenancyEnd) { return tenancyEnd == null ? null : tenancyEnd.plusDays(REFUND_DAYS); }

 public static BigDecimal money(BigDecimal v) { return v.setScale(2, RoundingMode.HALF_UP); }
}
