package in.rentmove.api.service;

import in.rentmove.api.model.Agreement.LateFeeType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** Late fees, notice and renewal timing for a running tenancy. Pure functions; no clock or database. */
public final class TenancyRules {
 private TenancyRules() {}

 /** A late fee may not exceed this share of the monthly rent, however it is expressed. */
 public static final BigDecimal MAX_LATE_FEE_SHARE = new BigDecimal("0.10");
 public static final int MAX_GRACE_DAYS = 30, MAX_NOTICE_DAYS = 90;
 /** Renewal is offered this many days before a long-term agreement ends. */
 public static final int RENEWAL_OFFER_DAYS = 45;

 /** Null when the terms are acceptable, otherwise what is wrong. */
 public static String checkLateFee(LateFeeType type, BigDecimal value, int graceDays, BigDecimal rent) {
  if (type == null || type == LateFeeType.NONE) return null;
  if (value == null || value.signum() <= 0) return "Enter the late fee amount or percentage";
  if (graceDays < 0 || graceDays > MAX_GRACE_DAYS) return "The grace period must be 0 to " + MAX_GRACE_DAYS + " days";
  if (type == LateFeeType.PERCENT && value.compareTo(MAX_LATE_FEE_SHARE.movePointRight(2)) > 0)
   return "A late fee can be at most 10% of the monthly rent";
  if (type == LateFeeType.FLAT && value.compareTo(rent.multiply(MAX_LATE_FEE_SHARE)) > 0)
   return "A late fee can be at most 10% of the monthly rent (Rs " + money(rent.multiply(MAX_LATE_FEE_SHARE)).toPlainString() + ")";
  return null;
 }

 /** The one-time fee for an invoice of this rent. */
 public static BigDecimal lateFee(LateFeeType type, BigDecimal value, BigDecimal rent) {
  if (type == null || type == LateFeeType.NONE || value == null) return BigDecimal.ZERO.setScale(2);
  BigDecimal fee = type == LateFeeType.FLAT ? value : rent.multiply(value).movePointLeft(2);
  return money(fee.min(rent.multiply(MAX_LATE_FEE_SHARE)));
 }

 /** The fee is charged once, from the day after the grace period, while the invoice is still unpaid. */
 public static boolean lateFeeDue(LocalDate dueDate, int graceDays, LocalDate today, boolean unpaid, boolean alreadyCharged) {
  return unpaid && !alreadyCharged && dueDate != null && today.isAfter(dueDate.plusDays(graceDays));
 }

 /** The earliest move-out date for notice given today. */
 public static LocalDate earliestMoveOut(LocalDate today, int noticeDays) { return today.plusDays(noticeDays); }

 /** Null when the move-out date works, otherwise why not. */
 public static String checkMoveOut(LocalDate moveOut, LocalDate today, int noticeDays, LocalDate start, LocalDate end) {
  if (moveOut == null) return "Choose the move-out date";
  if (moveOut.isBefore(earliestMoveOut(today, noticeDays)))
   return "With " + noticeDays + " days' notice the earliest move-out date is " + earliestMoveOut(today, noticeDays);
  if (start != null && !moveOut.isAfter(start)) return "The move-out date must be after the tenancy starts";
  if (end != null && !moveOut.isBefore(end)) return "The agreement already ends on " + end + "; no notice is needed";
  return null;
 }

 /** True on the days a renewal should be offered: the last {@link #RENEWAL_OFFER_DAYS} days of the term. */
 public static boolean renewalOfferDue(LocalDate end, LocalDate today) {
  if (end == null || today.isAfter(end)) return false;
  return ChronoUnit.DAYS.between(today, end) <= RENEWAL_OFFER_DAYS;
 }

 static BigDecimal money(BigDecimal v) { return v.setScale(2, RoundingMode.HALF_UP); }
}
