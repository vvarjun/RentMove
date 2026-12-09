package in.rentmove.api.service;

import in.rentmove.api.model.Property;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.PropertyRepository;
import in.rentmove.api.repo.SubscriptionRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.lang.reflect.Proxy;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class ShortStayQuoteServiceTest {
 private Property listing;
 private boolean blocked;
 private LocalDate checkedEnd;
 private final PropertyRepository properties = (PropertyRepository) Proxy.newProxyInstance(PropertyRepository.class.getClassLoader(), new Class<?>[]{PropertyRepository.class},
   (proxy, method, args) -> { if (method.getName().equals("findById")) return Optional.ofNullable(listing); throw new UnsupportedOperationException(method.getName()); });
 private final CalendarService calendar = new CalendarService(null, null, null) {
  @Override public boolean conflict(Long propertyId, LocalDate start, LocalDate end, Long ownAgreement) { checkedEnd = end; return blocked; }
 };
 private final PricingService pricing = new PricingService((SubscriptionRepository) Proxy.newProxyInstance(SubscriptionRepository.class.getClassLoader(), new Class<?>[]{SubscriptionRepository.class},
   (proxy, method, args) -> { if (method.getName().equals("findByOwnerId")) return Optional.empty(); throw new UnsupportedOperationException(method.getName()); }));
 private final ShortStayQuoteService service = new ShortStayQuoteService(properties, calendar, pricing);
 { ReflectionTestUtils.setField(pricing, "stayFreeCommission", BigDecimal.ZERO);
   ReflectionTestUtils.setField(pricing, "stayPremiumCommission", BigDecimal.ZERO); }
 private final LocalDate start = LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(10);

 @BeforeEach void setup() {
  listing = new Property(); listing.id = 1L; listing.category = Property.Category.RENT;
  AppUser owner = new AppUser(); owner.id = 7L; listing.owner = owner;
  listing.propertyType = Property.PropertyType.HOUSE; listing.stayType = Property.StayType.BOTH;
  listing.nightlyRate = new BigDecimal("1250.00"); listing.availableFrom = start;
  listing.availableUntil = start.plusDays(30);
 }
 @Test void pricesNightsAndChecksCheckoutDayAsCleaningBuffer() {
  var quote = service.quote(1L, start, start.plusDays(2));
  assertEquals(2, quote.nights());
  assertEquals(new BigDecimal("2500.00"), quote.total());
  assertEquals(start.plusDays(2), quote.blockedThrough());
  assertFalse(quote.reserved());
  assertEquals(start.plusDays(2), checkedEnd);
 }
 @Test void rejectsBlockedCleaningDayAndUnavailableWindow() {
  blocked = true;
  assertThrows(ResponseStatusException.class, () -> service.quote(1L, start, start.plusDays(2)));
  listing.availableUntil = start.plusDays(1);
  assertThrows(ResponseStatusException.class, () -> service.quote(1L, start, start.plusDays(2)));
 }
 @Test void rejectsPlotsMissingRateAndInvalidDates() {
  listing.propertyType = Property.PropertyType.PLOT;
  assertThrows(ResponseStatusException.class, () -> service.quote(1L, start, start.plusDays(1)));
  listing.propertyType = Property.PropertyType.HOUSE; listing.nightlyRate = null;
  assertThrows(ResponseStatusException.class, () -> service.quote(1L, start, start.plusDays(1)));
  assertThrows(ResponseStatusException.class, () -> service.quote(1L, start, start));
 }
}
