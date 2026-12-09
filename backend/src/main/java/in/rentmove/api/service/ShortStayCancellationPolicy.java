package in.rentmove.api.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Objects;

/** Refund calculation only; callers must authorize cancellations and execute provider refunds. */
public final class ShortStayCancellationPolicy {
 private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
 private static final LocalTime CHECK_IN = LocalTime.of(14, 0);

 public enum Actor { GUEST, OWNER }
 public record Decision(boolean allowed, int refundPercent, BigDecimal refundAmount, Instant checkInAt) {}

 private ShortStayCancellationPolicy() {}

 public static Decision evaluate(LocalDate checkInDate, Instant requestedAt, BigDecimal paidAmount, Actor actor) {
  Objects.requireNonNull(checkInDate, "checkInDate");
  Objects.requireNonNull(requestedAt, "requestedAt");
  Objects.requireNonNull(paidAmount, "paidAmount");
  Objects.requireNonNull(actor, "actor");
  BigDecimal amount = paidAmount.setScale(2, RoundingMode.UNNECESSARY);
  if (amount.signum() < 0) throw new IllegalArgumentException("Paid amount cannot be negative");
  Instant checkInAt = checkInDate.atTime(CHECK_IN).atZone(INDIA).toInstant();
  if (actor == Actor.GUEST && !requestedAt.isBefore(checkInAt))
   return new Decision(false, 0, BigDecimal.ZERO.setScale(2), checkInAt);
  int percent = actor == Actor.OWNER || !requestedAt.isAfter(checkInAt.minusSeconds(24 * 60 * 60)) ? 100 : 50;
  BigDecimal refund = amount.multiply(BigDecimal.valueOf(percent)).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
  return new Decision(true, percent, refund, checkInAt);
 }
}
