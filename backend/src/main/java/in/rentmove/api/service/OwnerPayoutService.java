package in.rentmove.api.service;

import in.rentmove.api.model.AppUser;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Manual owner settlement for the pilot cohort: operator records an external bank transfer. */
@Service
public class OwnerPayoutService {
 private final JdbcTemplate jdbc;
 public OwnerPayoutService(JdbcTemplate jdbc){this.jdbc=jdbc;}
 public record Pending(Long bookingId,Long propertyId,String propertyTitle,LocalDate checkIn,LocalDate checkOut,
                       BigDecimal gross,BigDecimal commission,BigDecimal net,String receipt){}
 public record Paid(Long id,Long bookingId,BigDecimal net,String reference,Instant paidAt){}
 public record MarkPaid(Long bookingId,BigDecimal net,String reference,Instant paidAt){}

 @Transactional(readOnly=true)
 public List<Pending> pending(AppUser owner){
  if(owner.role!=AppUser.Role.OWNER)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Owner account required");
  return jdbc.query("""
   select b.id,b.property_id,p.title,b.check_in,b.check_out,b.total,b.commission_amount,b.owner_payout,o.receipt
   from short_stay_bookings b join properties p on p.id=b.property_id
   left join payment_intents i on i.kind='SHORT_STAY' and i.reference_id=b.id and i.state in ('CAPTURED','PARTIALLY_REFUNDED','REFUNDED')
   left join short_stay_test_orders o on o.booking_id=b.id
   where b.owner_id=? and b.status='CONFIRMED' and b.payout_status='PENDING'
   order by b.check_in desc,b.id desc
   """,(rs,n)->new Pending(rs.getLong("id"),rs.getLong("property_id"),rs.getString("title"),
    rs.getDate("check_in").toLocalDate(),rs.getDate("check_out").toLocalDate(),rs.getBigDecimal("total"),
    rs.getBigDecimal("commission_amount"),rs.getBigDecimal("owner_payout"),rs.getString("receipt")),owner.id);
 }

 @Transactional(readOnly=true)
 public List<Pending> pendingAll(){
  return jdbc.query("""
   select b.id,b.property_id,p.title,b.check_in,b.check_out,b.total,b.commission_amount,b.owner_payout,o.receipt
   from short_stay_bookings b join properties p on p.id=b.property_id
   join payment_intents i on i.kind='SHORT_STAY' and i.reference_id=b.id and i.state='CAPTURED'
   left join short_stay_test_orders o on o.booking_id=b.id
   where b.status='CONFIRMED' and b.payout_status='PENDING' order by b.check_in desc,b.id desc
   """,(rs,n)->new Pending(rs.getLong("id"),rs.getLong("property_id"),rs.getString("title"),
    rs.getDate("check_in").toLocalDate(),rs.getDate("check_out").toLocalDate(),rs.getBigDecimal("total"),
    rs.getBigDecimal("commission_amount"),rs.getBigDecimal("owner_payout"),rs.getString("receipt")));
 }

 @Transactional(readOnly=true)
 public List<Paid> history(AppUser owner){
  if(owner.role!=AppUser.Role.OWNER)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Owner account required");
  return jdbc.query("select id,booking_id,net,reference,paid_at from owner_payouts where owner_id=? order by id desc",
   (rs,n)->new Paid(rs.getLong("id"),rs.getLong("booking_id"),rs.getBigDecimal("net"),rs.getString("reference"),
    rs.getTimestamp("paid_at").toInstant()),owner.id);
 }

 @Transactional
 public MarkPaid markPaid(Long bookingId,String reference,AppUser actor){
  if(actor.role!=AppUser.Role.ADMIN)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Operator access required");
  var rows=jdbc.queryForList("select b.*,i.state as payment_state from short_stay_bookings b left join payment_intents i on i.kind='SHORT_STAY' and i.reference_id=b.id and i.state='CAPTURED' where b.id=?",bookingId);
  if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Booking not found");
  var row=rows.get(0);
  if(!"CONFIRMED".equals(row.get("status"))||!"COLLECTED".equals(row.get("commission_status"))
   ||!"CAPTURED".equals(row.get("payment_state")))
   throw new ResponseStatusException(HttpStatus.CONFLICT,"Only a provider-paid, confirmed stay can be paid out");
  if(!"PENDING".equals(row.get("payout_status")))throw new ResponseStatusException(HttpStatus.CONFLICT,"This payout is already recorded");
  if(reference==null||reference.isBlank()||reference.length()>120)
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A bank reference of at most 120 characters is required");
  BigDecimal net=(BigDecimal)row.get("owner_payout");
  jdbc.update("insert into owner_payouts(owner_id,booking_id,gross,commission,net,reference,recorded_by) values(?,?,?,?,?,?,?)",
   row.get("owner_id"),bookingId,row.get("total"),row.get("commission_amount"),net,reference.trim(),actor.id);
  jdbc.update("update short_stay_bookings set payout_status='PAID' where id=? and payout_status='PENDING'",bookingId);
  return new MarkPaid(bookingId,net,reference.trim(),Instant.now());
 }
}
