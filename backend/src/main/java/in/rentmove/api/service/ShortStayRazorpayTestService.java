package in.rentmove.api.service;

import in.rentmove.api.model.AppUser;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** Test keys only. Unknown provider outcomes require manual reconciliation, never a blind retry. */
@Service
public class ShortStayRazorpayTestService {
 private final JdbcTemplate jdbc;private final CalendarService calendar;private final ShortStayHoldService holds;
 private final TransactionTemplate tx;private final String key,secret;private final Environment env;private final RestClient client;
 public ShortStayRazorpayTestService(JdbcTemplate jdbc,CalendarService calendar,ShortStayHoldService holds,TransactionTemplate tx,
   @Value("${app.razorpay-key-id:}") String key,@Value("${app.razorpay-key-secret:}") String secret,
   @Value("${app.razorpay-test-api-url:https://api.razorpay.com/v1}") String providerUrl,Environment env){
  this.jdbc=jdbc;this.calendar=calendar;this.holds=holds;this.tx=tx;this.key=key;this.secret=secret;this.env=env;
  SimpleClientHttpRequestFactory factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(10000);factory.setReadTimeout(15000);
  URI uri=URI.create(providerUrl);
  if(!providerUrl.equals("https://api.razorpay.com/v1")&&!(env.matchesProfiles("test")&&uri.getUserInfo()==null&&uri.getPort()>0&&"http".equals(uri.getScheme())&&("127.0.0.1".equals(uri.getHost())||"localhost".equals(uri.getHost()))))throw new IllegalStateException("Razorpay test API override is restricted to a loopback stub in the test profile");
  this.client=RestClient.builder().baseUrl(providerUrl).requestFactory(factory).build();
 }
 public record Order(String keyId,String orderId,long amount,String currency){}
 public record Result(String status,Long bookingId,String message){}
 public record Booking(Long id,Long propertyId,String propertyTitle,String guestName,java.time.LocalDate checkIn,java.time.LocalDate checkOut,BigDecimal total,String status,String notice){}
 private record Prepared(Long bookingId,String receipt,long amount,String providerOrderId,boolean create){}
 private void configured(){
  holds.requireEnabled();
  if(env.matchesProfiles("prod")||!key.startsWith("rzp_test_")||secret.isBlank())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Configure Razorpay test credentials in a non-production profile");
 }
 private Map<String,Object> lockBooking(Long id,AppUser user){
  var rows=jdbc.queryForList("select property_id from short_stay_bookings where id=? and guest_id=?",id,user.id);
  if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Hold not found");
  calendar.lock(((Number)rows.get(0).get("property_id")).longValue());
  return jdbc.queryForMap("select b.*,p.status as listing_status,p.category as listing_category,p.property_type,p.available_from,p.available_until,now() as db_now from short_stay_bookings b join properties p on p.id=b.property_id where b.id=?",id);
 }
 private static Instant instant(Object value){return ((java.sql.Timestamp)value).toInstant();}
 private boolean validHold(Map<String,Object> r){
  java.sql.Date from=(java.sql.Date)r.get("available_from"),until=(java.sql.Date)r.get("available_until");
  return "HELD".equals(r.get("status"))&&instant(r.get("hold_expires_at")).isAfter(instant(r.get("db_now")))&&
   "ACTIVE".equals(r.get("listing_status"))&&"RENT".equals(r.get("listing_category"))&&!"PLOT".equals(r.get("property_type"))&&
   from!=null&&until!=null&&!((java.sql.Date)r.get("check_in")).before(from)&&!((java.sql.Date)r.get("check_out")).after(until);
 }
 public Order order(Long id,AppUser user){
  configured();
  Prepared prepared=tx.execute(status->{
   var booking=lockBooking(id,user);
   var existing=jdbc.queryForList("select * from short_stay_test_orders where booking_id=?",id);
   if(!existing.isEmpty()){
    var o=existing.get(0);
    if("READY".equals(o.get("state"))&&validHold(booking))return new Prepared(id,(String)o.get("receipt"),((Number)o.get("amount_paise")).longValue(),(String)o.get("provider_order_id"),false);
    throw new ResponseStatusException(HttpStatus.CONFLICT,"Test order is already in progress or needs reconciliation; do not retry payment");
   }
   if(!validHold(booking))throw new ResponseStatusException(HttpStatus.CONFLICT,"Hold expired or listing changed; no payment was initiated");
   long amount=((BigDecimal)booking.get("total")).movePointRight(2).longValueExact();
   if(amount<100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Razorpay's minimum test amount is ₹1");
   String receipt="rm_stay_"+id;
   jdbc.update("insert into short_stay_test_orders(booking_id,receipt,amount_paise,state) values(?,?,?,'CREATING')",id,receipt,amount);
   return new Prepared(id,receipt,amount,null,true);
  });
  if(prepared==null)throw new IllegalStateException("Could not prepare test order");
  if(!prepared.create())return new Order(key,prepared.providerOrderId(),prepared.amount(),"INR");
  Map<?,?> response;
  try{
   response=client.post().uri("/orders").headers(h->h.setBasicAuth(key,secret)).body(Map.of("amount",prepared.amount(),"currency","INR","receipt",prepared.receipt(),"payment_capture",1,"notes",Map.of("booking_id",String.valueOf(id),"mode","test"))).retrieve().body(Map.class);
  }catch(RestClientException e){markUnknown(id);throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Razorpay test order outcome is unknown. Do not retry; reconcile in the test dashboard.");}
  if(response==null||!(response.get("id") instanceof String orderId)||!orderId.startsWith("order_")||!(response.get("amount") instanceof Number n)||n.longValue()!=prepared.amount()||!"INR".equals(response.get("currency"))){
   markUnknown(id);throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Razorpay test order response could not be verified. Reconcile before retrying.");
  }
  jdbc.update("update short_stay_test_orders set state='READY',provider_order_id=?,updated_at=now() where booking_id=? and state='CREATING'",orderId,id);
  return new Order(key,orderId,prepared.amount(),"INR");
 }
 private void markUnknown(Long id){jdbc.update("update short_stay_test_orders set state='UNKNOWN',updated_at=now() where booking_id=? and state='CREATING'",id);}
 public Result verify(Long id,String orderId,String paymentId,String signature,AppUser user){
  configured();
  var rows=jdbc.queryForList("select o.* from short_stay_test_orders o join short_stay_bookings b on b.id=o.booking_id where b.id=? and b.guest_id=?",id,user.id);
  if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Test order not found");
  var order=rows.get(0);
  if(!orderId.equals(order.get("provider_order_id"))||!validSignature(orderId+"|"+paymentId,signature))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid test checkout signature");
  if(("CAPTURED".equals(order.get("state"))||"LATE_CAPTURE".equals(order.get("state")))&&paymentId.equals(order.get("provider_payment_id")))return result((String)order.get("state"),id);
  if(!"READY".equals(order.get("state")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Test order requires reconciliation");
  Map<?,?> payment;
  try{payment=client.get().uri("/payments/{id}",paymentId).headers(h->h.setBasicAuth(key,secret)).retrieve().body(Map.class);}
  catch(RestClientException e){throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Could not verify test payment. Do not retry checkout; reconcile first.");}
  if(payment==null||!paymentId.equals(payment.get("id"))||!orderId.equals(payment.get("order_id"))||!"captured".equals(payment.get("status"))||!"INR".equals(payment.get("currency"))||!(payment.get("amount") instanceof Number n)||n.longValue()!=((Number)order.get("amount_paise")).longValue())
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Payment is not captured or does not match the test order");
  Result result=tx.execute(status->{
   var booking=lockBooking(id,user);var current=jdbc.queryForMap("select * from short_stay_test_orders where booking_id=? for update",id);
   if(("CAPTURED".equals(current.get("state"))||"LATE_CAPTURE".equals(current.get("state")))&&paymentId.equals(current.get("provider_payment_id")))return result((String)current.get("state"),id);
   if(!"READY".equals(current.get("state"))||!orderId.equals(current.get("provider_order_id")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Test order changed; reconcile payment");
   boolean free=validHold(booking);
   if(free){int changed=jdbc.update("update short_stay_bookings set status='CONFIRMED',confirmed_at=now(),commission_status='COLLECTED' where id=? and status='HELD' and hold_expires_at>now()",id);free=changed==1;}
   String state=free?"CAPTURED":"LATE_CAPTURE";
   jdbc.update("update short_stay_test_orders set state=?,provider_payment_id=?,updated_at=now() where booking_id=?",state,paymentId,id);
   return result(state,id);
  });
  if(result==null)throw new IllegalStateException("Payment verification failed");
  return result;
 }
 private Result result(String state,Long id){return new Result(state,id,"CAPTURED".equals(state)?"Razorpay test payment verified and booking confirmed; no real funds moved.":"Test payment captured after the hold expired or listing changed. Booking is not confirmed; reconcile or refund in Razorpay test mode before retrying.");}
 private boolean validSignature(String data,String signature){try{Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));return MessageDigest.isEqual(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)),HexFormat.of().parseHex(signature));}catch(Exception e){return false;}}
 public List<Booking> bookings(AppUser user){
  configured();return jdbc.query("select b.id,b.property_id,b.check_in,b.check_out,b.total,b.status,p.title,u.name as guest_name,o.state as provider_state,o.receipt from short_stay_bookings b join short_stay_test_orders o on o.booking_id=b.id join properties p on p.id=b.property_id join app_users u on u.id=b.guest_id where (b.guest_id=? or b.owner_id=?) and o.state in ('CAPTURED','LATE_CAPTURE') order by b.id desc",(rs,n)->{
   String state=rs.getString("provider_state");
   String notice="LATE_CAPTURE".equals(state)?"Test payment captured but the stay was not confirmed. Contact support with receipt "+rs.getString("receipt")+" before retrying; refunds are manual in test mode.":"Razorpay TEST payment; cancellation and provider refunds require manual reconciliation.";
   return new Booking(rs.getLong("id"),rs.getLong("property_id"),rs.getString("title"),rs.getString("guest_name"),rs.getDate("check_in").toLocalDate(),rs.getDate("check_out").toLocalDate(),rs.getBigDecimal("total"),"LATE_CAPTURE".equals(state)?"NOT CONFIRMED":rs.getString("status"),notice);
  },user.id,user.id);
 }
}
