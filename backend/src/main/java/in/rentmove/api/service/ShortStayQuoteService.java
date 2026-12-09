package in.rentmove.api.service;

import in.rentmove.api.model.Property;
import in.rentmove.api.repo.PropertyRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** A quote is indicative: it neither reserves dates nor starts checkout. */
@Service
public class ShortStayQuoteService {
 private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
 private final PropertyRepository properties;
 private final CalendarService calendar;
 private final PricingService pricing;

 public ShortStayQuoteService(PropertyRepository properties, CalendarService calendar, PricingService pricing) {
  this.properties = properties;
  this.calendar = calendar;
  this.pricing = pricing;
 }

 public record Quote(Long propertyId, LocalDate checkIn, LocalDate checkOut, int nights,
                     BigDecimal nightlyRate, BigDecimal total, String currency,
                     BigDecimal platformCommissionPercent, BigDecimal platformCommission,
                     BigDecimal ownerPayout,
                     LocalDate blockedThrough, Instant checkInAt, Instant fullRefundUntil,
                     String cancellationPolicy, boolean reserved) {}

 @Transactional(readOnly = true)
 public Quote quote(Long propertyId, LocalDate checkIn, LocalDate checkOut) {
  if (checkIn == null || checkOut == null || !checkOut.isAfter(checkIn))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a check-out date after check-in");
  if (checkIn.isBefore(LocalDate.now(INDIA)))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Check-in cannot be in the past");
  long nights = ChronoUnit.DAYS.between(checkIn, checkOut);
  if (nights > 365) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Short stays cannot exceed 365 nights");
  Property p = properties.findById(propertyId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Listing not found"));
  if (p.status != Property.Status.ACTIVE || p.category != Property.Category.RENT || p.propertyType == Property.PropertyType.PLOT ||
      (p.stayType != Property.StayType.SHORT_TERM && p.stayType != Property.StayType.BOTH) || p.nightlyRate == null)
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This listing does not offer a priced short stay");
  if (p.availableFrom == null || p.availableUntil == null || checkIn.isBefore(p.availableFrom) || checkOut.isAfter(p.availableUntil))
   throw new ResponseStatusException(HttpStatus.CONFLICT, "Dates and cleaning buffer must fit the owner's availability window");
  if (calendar.conflict(p.id, checkIn, checkOut, null))
   throw new ResponseStatusException(HttpStatus.CONFLICT, "Dates or cleaning buffer are unavailable");
  Instant checkInAt = checkIn.atTime(LocalTime.of(14, 0)).atZone(INDIA).toInstant();
  if (!Instant.now().isBefore(checkInAt))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Check-in is at 2 PM IST and that time has already passed today. Choose a later check-in date");
  BigDecimal total = p.nightlyRate.multiply(BigDecimal.valueOf(nights));
  BigDecimal commissionPercent = pricing.stayCommissionPercent(p.owner.id);
  BigDecimal commission = pricing.stayCommissionFor(p.owner.id, total);
  return new Quote(p.id, checkIn, checkOut, (int) nights, p.nightlyRate, total,
    "INR", commissionPercent, commission, total.subtract(commission),
    checkOut, checkInAt, checkInAt.minusSeconds(86400),
    "Guest: full refund at least 24 hours before check-in, otherwise 50% until check-in; no guest self-service cancellation at or after check-in. Owner cancellation: full refund.", false);
 }
}
