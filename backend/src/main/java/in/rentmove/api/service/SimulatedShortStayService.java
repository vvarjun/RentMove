package in.rentmove.api.service;

import in.rentmove.api.model.AppUser;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Demo ledger only: no Razorpay API call, real payment, payout or refund. */
@Service
public class SimulatedShortStayService {
 private final JdbcTemplate jdbc;private final CalendarService calendar;private final ShortStayHoldService holds;
 public SimulatedShortStayService(JdbcTemplate jdbc,CalendarService calendar,ShortStayHoldService holds){this.jdbc=jdbc;this.calendar=calendar;this.holds=holds;}
 public record Booking(Long id,Long propertyId,String propertyTitle,String guestName,LocalDate checkIn,LocalDate checkOut,
   BigDecimal total,String status,Instant confirmedAt,Instant cancelledAt,BigDecimal simulatedRefundAmount,String notice){}
 private Booking read(java.sql.ResultSet rs,int n) throws java.sql.SQLException{
  var confirmed=rs.getTimestamp("confirmed_at");var cancelled=rs.getTimestamp("cancelled_at");
  return new Booking(rs.getLong("id"),rs.getLong("property_id"),rs.getString("title"),rs.getString("guest_name"),
   rs.getDate("check_in").toLocalDate(),rs.getDate("check_out").toLocalDate(),rs.getBigDecimal("total"),rs.getString("status"),
   confirmed==null?null:confirmed.toInstant(),cancelled==null?null:cancelled.toInstant(),rs.getBigDecimal("simulated_refund_amount"),
   "SIMULATION ONLY: no Razorpay transaction or real money moved");
 }
 private List<Booking> find(Long id,Long userId){return jdbc.query("select b.*,p.title,u.name as guest_name from short_stay_bookings b join properties p on p.id=b.property_id join app_users u on u.id=b.guest_id where b.id=? and (b.guest_id=? or b.owner_id=?)",this::read,id,userId,userId);}
 private Map<String,Object> lock(Long id,AppUser actor){
  var rows=jdbc.queryForList("select property_id from short_stay_bookings where id=? and (guest_id=? or owner_id=?)",id,actor.id,actor.id);
  if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Booking not found");
  calendar.lock(((Number)rows.get(0).get("property_id")).longValue());
  return jdbc.queryForMap("select b.*,p.status as listing_status,p.category as listing_category,p.property_type,p.available_from,p.available_until,now() as db_now from short_stay_bookings b join properties p on p.id=b.property_id where b.id=?",id);
 }
 private static Instant instant(Object timestamp){return ((java.sql.Timestamp)timestamp).toInstant();}
 @Transactional public Booking confirm(Long id,AppUser actor){
  holds.requireEnabled();var row=lock(id,actor);
  if(((Number)row.get("guest_id")).longValue()!=actor.id)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Only the guest can complete test checkout");
  Integer providerOrders=jdbc.queryForObject("select count(*) from short_stay_test_orders where booking_id=?",Integer.class,id);
  if(providerOrders!=null&&providerOrders>0)throw new ResponseStatusException(HttpStatus.CONFLICT,"This hold has a Razorpay test order and cannot use simulated checkout");
  if("CONFIRMED".equals(row.get("status")))return find(id,actor.id).get(0);
  if(!"HELD".equals(row.get("status"))||!instant(row.get("hold_expires_at")).isAfter(instant(row.get("db_now"))))throw new ResponseStatusException(HttpStatus.CONFLICT,"Hold expired or was released; no payment was recorded");
  LocalDate start=((java.sql.Date)row.get("check_in")).toLocalDate(),end=((java.sql.Date)row.get("check_out")).toLocalDate();
  java.sql.Date from=(java.sql.Date)row.get("available_from"),until=(java.sql.Date)row.get("available_until");
  if(!"ACTIVE".equals(row.get("listing_status"))||!"RENT".equals(row.get("listing_category"))||"PLOT".equals(row.get("property_type"))||from==null||until==null||start.isBefore(from.toLocalDate())||end.isAfter(until.toLocalDate()))
   throw new ResponseStatusException(HttpStatus.CONFLICT,"Listing or dates are no longer available; no payment was recorded");
  int changed=jdbc.update("update short_stay_bookings set status='CONFIRMED',confirmed_at=now() where id=? and status='HELD' and hold_expires_at>now()",id);
  if(changed!=1)throw new ResponseStatusException(HttpStatus.CONFLICT,"Hold expired; no payment was recorded");
  return find(id,actor.id).get(0);
 }
 @Transactional public Booking cancel(Long id,AppUser actor){
  holds.requireEnabled();var row=lock(id,actor);
  Integer providerOrders=jdbc.queryForObject("select count(*) from short_stay_test_orders where booking_id=?",Integer.class,id);
  if(providerOrders!=null&&providerOrders>0)throw new ResponseStatusException(HttpStatus.CONFLICT,"Razorpay test bookings require provider refund reconciliation; simulated cancellation is not available");
  if(!"CONFIRMED".equals(row.get("status"))){
   if("CANCELLED".equals(row.get("status"))&&row.get("confirmed_at")!=null)return find(id,actor.id).get(0);
   throw new ResponseStatusException(HttpStatus.CONFLICT,"Booking is not confirmed");
  }
  boolean owner=((Number)row.get("owner_id")).longValue()==actor.id;
  var decision=ShortStayCancellationPolicy.evaluate(((java.sql.Date)row.get("check_in")).toLocalDate(),instant(row.get("db_now")),(BigDecimal)row.get("total"),owner?ShortStayCancellationPolicy.Actor.OWNER:ShortStayCancellationPolicy.Actor.GUEST);
  if(!decision.allowed())throw new ResponseStatusException(HttpStatus.CONFLICT,"Guest self-service cancellation is unavailable at or after check-in");
  jdbc.update("update short_stay_bookings set status='CANCELLED',cancelled_at=now(),cancelled_by=?,simulated_refund_amount=? where id=? and status='CONFIRMED'",actor.id,decision.refundAmount(),id);
  return find(id,actor.id).get(0);
 }
 @Transactional(readOnly=true) public List<Booking> list(AppUser actor){
  holds.requireEnabled();return jdbc.query("select b.*,p.title,u.name as guest_name from short_stay_bookings b join properties p on p.id=b.property_id join app_users u on u.id=b.guest_id where (b.guest_id=? or b.owner_id=?) and b.confirmed_at is not null and not exists (select 1 from short_stay_test_orders o where o.booking_id=b.id) order by b.id desc",this::read,actor.id,actor.id);
 }
}
