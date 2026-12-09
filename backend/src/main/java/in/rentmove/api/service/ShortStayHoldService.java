package in.rentmove.api.service;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.model.Property;
import in.rentmove.api.repo.PropertyRepository;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Test-only hold foundation. It cannot confirm bookings or collect payment. */
@Service
public class ShortStayHoldService {
 private final JdbcTemplate jdbc; private final CalendarService calendar; private final ShortStayQuoteService quotes;
 private final PropertyRepository properties; private final boolean enabled;
 public ShortStayHoldService(JdbcTemplate jdbc,CalendarService calendar,ShortStayQuoteService quotes,PropertyRepository properties,
   @Value("${app.short-stay-test-holds:true}") boolean enabled,org.springframework.core.env.Environment environment){this.jdbc=jdbc;this.calendar=calendar;this.quotes=quotes;this.properties=properties;this.enabled=enabled&&!environment.matchesProfiles("prod");}
 public record HoldRequest(@NotNull Long propertyId,@NotNull LocalDate checkIn,@NotNull LocalDate checkOut,
   @NotNull BigDecimal expectedNightlyRate,@NotNull UUID requestKey,@NotNull @AssertTrue Boolean acceptCancellationTerms){}
 public record Hold(Long id,Long propertyId,LocalDate checkIn,LocalDate checkOut,BigDecimal nightlyRate,BigDecimal total,
   String status,Instant expiresAt,String message){}
 void requireEnabled(){if(!enabled)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Simulated short-stay checkout is not available");}
 private static Hold read(java.sql.ResultSet rs,int row) throws java.sql.SQLException{
  Instant expiry=rs.getTimestamp("hold_expires_at").toInstant();String status=rs.getString("status");
  if(status.equals("HELD")&&!expiry.isAfter(Instant.now()))status="EXPIRED";
  return new Hold(rs.getLong("id"),rs.getLong("property_id"),rs.getDate("check_in").toLocalDate(),rs.getDate("check_out").toLocalDate(),
   rs.getBigDecimal("nightly_rate"),rs.getBigDecimal("total"),status,expiry,"Test hold only: no payment or confirmed booking");
 }
 private List<Hold> byKey(Long guestId,UUID key){return jdbc.query("select * from short_stay_bookings where guest_id=? and request_key=?",ShortStayHoldService::read,guestId,key);}
 @Transactional public Hold create(AppUser guest,HoldRequest r){
  requireEnabled();
  if(guest.role!=AppUser.Role.USER)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"A guest account is required");
  // Serialize idempotency keys per guest, then all availability writes per property.
  jdbc.queryForObject("select id from app_users where id=? for update",Long.class,guest.id);
  List<Hold> prior=byKey(guest.id,r.requestKey());
  if(!prior.isEmpty()){
   Hold h=prior.get(0);
   if(!h.propertyId().equals(r.propertyId())||!h.checkIn().equals(r.checkIn())||!h.checkOut().equals(r.checkOut())||h.nightlyRate().compareTo(r.expectedNightlyRate())!=0)
    throw new ResponseStatusException(HttpStatus.CONFLICT,"Idempotency key was already used for different dates or terms");
   return h;
  }
  calendar.lock(r.propertyId());
  Property property=properties.findById(r.propertyId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Listing not found"));
  if(property.owner.id.equals(guest.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Cannot book your own listing");
  var quote=quotes.quote(r.propertyId(),r.checkIn(),r.checkOut());
  if(quote.nightlyRate().compareTo(r.expectedNightlyRate())!=0)throw new ResponseStatusException(HttpStatus.CONFLICT,"Nightly price changed; review a new quote");
  Long id=jdbc.queryForObject("insert into short_stay_bookings(property_id,owner_id,guest_id,request_key,check_in,check_out,nightly_rate,total,commission_percent,commission_amount,owner_payout,status,hold_expires_at) values(?,?,?,?,?,?,?,?,?,?,?, 'HELD', least(now()+interval '15 minutes',cast(? as timestamptz))) returning id",Long.class,
    r.propertyId(),property.owner.id,guest.id,r.requestKey(),r.checkIn(),r.checkOut(),quote.nightlyRate(),quote.total(),
    quote.platformCommissionPercent(),quote.platformCommission(),quote.ownerPayout(),java.sql.Timestamp.from(quote.checkInAt()));
  return jdbc.queryForObject("select * from short_stay_bookings where id=?",ShortStayHoldService::read,id);
 }
 @Transactional public Hold release(AppUser guest,Long id){
  requireEnabled();
  List<Long> ids=jdbc.query("select property_id from short_stay_bookings where id=? and guest_id=?",(rs,n)->rs.getLong(1),id,guest.id);
  if(ids.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Hold not found");
  calendar.lock(ids.get(0));
  Integer providerOrders=jdbc.queryForObject("select count(*) from short_stay_test_orders where booking_id=?",Integer.class,id);
  if(providerOrders!=null&&providerOrders>0)throw new ResponseStatusException(HttpStatus.CONFLICT,"This hold has a Razorpay test order; contact support before releasing it");
  Hold h=jdbc.queryForObject("select * from short_stay_bookings where id=? and guest_id=?",ShortStayHoldService::read,id,guest.id);
  if(h==null||(!h.status().equals("HELD")&&!h.status().equals("EXPIRED")&&!h.status().equals("CANCELLED")))throw new ResponseStatusException(HttpStatus.CONFLICT,"This is not a releasable hold");
  jdbc.update("update short_stay_bookings set status='CANCELLED' where id=? and status='HELD'",id);
  return jdbc.queryForObject("select * from short_stay_bookings where id=?",ShortStayHoldService::read,id);
 }
}
