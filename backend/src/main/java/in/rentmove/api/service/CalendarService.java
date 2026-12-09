package in.rentmove.api.service;

import in.rentmove.api.model.*;
import in.rentmove.api.repo.*;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;

/** All writes that reserve dates acquire the same property row lock. Dates are inclusive. */
@Service public class CalendarService {
 private final JdbcTemplate jdbc;private final PropertyRepository properties;private final AgreementRepository agreements;
 public CalendarService(JdbcTemplate jdbc,PropertyRepository properties,AgreementRepository agreements){this.jdbc=jdbc;this.properties=properties;this.agreements=agreements;}
 public record BlockRequest(@NotNull LocalDate startDate,@NotNull LocalDate endDate){}
 public record HoldRequest(@NotNull Long agreementId,@Min(1) @Max(168) int hours){}
 public record Entry(Long id,String kind,Long agreementId,LocalDate startDate,LocalDate endDate,Instant expiresAt,String status){}
 public void lock(Long propertyId){if(jdbc.query("select id from properties where id=? for update",(rs,n)->rs.getLong(1),propertyId).isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Property not found");}
 private Property owned(Long id,AppUser owner){Property p=properties.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Property not found"));if(!p.owner.id.equals(owner.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This property belongs to another owner");return p;}
 public boolean conflict(Long propertyId,LocalDate start,LocalDate end,Long ownAgreement){
  Long count=jdbc.queryForObject("select (select count(*) from agreements where property_id=? and status='ACTIVE' and (cast(? as bigint) is null or id<>?) and start_date <= coalesce(cast(? as date), 'infinity'::date) and (end_date is null or end_date>=?)) + (select count(*) from calendar_blocks where property_id=? and cancelled_at is null and (kind='BLOCK' or expires_at>now()) and (agreement_id is null or cast(? as bigint) is null or agreement_id<>?) and start_date <= coalesce(cast(? as date), 'infinity'::date) and end_date>=?) + (select count(*) from short_stay_bookings where property_id=? and (status='CONFIRMED' or (status='HELD' and hold_expires_at>now())) and check_in<=coalesce(cast(? as date),'infinity'::date) and check_out>=?)",Long.class,propertyId,ownAgreement,ownAgreement,end,start,propertyId,ownAgreement,ownAgreement,end,start,propertyId,end,start);
  return count!=null&&count>0;
 }
 public Set<Long> unavailable(LocalDate start,LocalDate end){
  return new HashSet<>(jdbc.queryForList("select property_id from agreements where status='ACTIVE' and start_date<=? and (end_date is null or end_date>=?) union select property_id from calendar_blocks where cancelled_at is null and (kind='BLOCK' or expires_at>now()) and start_date<=? and end_date>=? union select property_id from short_stay_bookings where (status='CONFIRMED' or (status='HELD' and hold_expires_at>now())) and check_in<=? and check_out>=?",Long.class,end,start,end,start,end,start));
 }
 public void requireFree(Long propertyId,LocalDate start,LocalDate end,Long agreementId){if(conflict(propertyId,start,end,agreementId))throw new ResponseStatusException(HttpStatus.CONFLICT,"These dates overlap a confirmed agreement, owner block or unexpired hold");}
 @Transactional public List<Entry> list(Long id,AppUser user){
  owned(id,user);List<Entry> result=new ArrayList<>();
  for(Agreement a:agreements.findByPropertyIdAndStatusOrderByStartDateAsc(id,Agreement.Status.ACTIVE))result.add(new Entry(a.id,"AGREEMENT",a.id,a.startDate,a.endDate,null,"ACTIVE"));
  result.addAll(jdbc.query("select id,kind,agreement_id,start_date,end_date,expires_at,cancelled_at from calendar_blocks where property_id=? and cancelled_at is null and (kind='BLOCK' or expires_at>now()) order by start_date,id",(rs,n)->{var expiry=rs.getTimestamp("expires_at");String status=rs.getTimestamp("cancelled_at")!=null?"CANCELLED":expiry!=null&&!expiry.toInstant().isAfter(Instant.now())?"EXPIRED":"ACTIVE";return new Entry(rs.getLong("id"),rs.getString("kind"),rs.getObject("agreement_id",Long.class),rs.getDate("start_date").toLocalDate(),rs.getDate("end_date").toLocalDate(),expiry==null?null:expiry.toInstant(),status);},id));
  result.addAll(jdbc.query("select id,check_in,check_out,hold_expires_at,status from short_stay_bookings where property_id=? and (status='CONFIRMED' or (status='HELD' and hold_expires_at>now()))",(rs,n)->new Entry(rs.getLong("id"),rs.getString("status").equals("HELD")?"SHORT_STAY_HOLD":"SHORT_STAY_BOOKING",null,rs.getDate("check_in").toLocalDate(),rs.getDate("check_out").toLocalDate(),rs.getString("status").equals("HELD")?rs.getTimestamp("hold_expires_at").toInstant():null,rs.getString("status")),id));
  result.sort(Comparator.comparing(Entry::startDate));return result;
 }
 @Transactional public Entry block(Long id,AppUser user,BlockRequest r){
  lock(id);owned(id,user);if(r.endDate().isBefore(r.startDate()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"End date must not be before start date");
  requireFree(id,r.startDate(),r.endDate(),null);
  Long created=jdbc.queryForObject("insert into calendar_blocks(property_id,kind,start_date,end_date) values (?,'BLOCK',?,?) returning id",Long.class,id,r.startDate(),r.endDate());
  return new Entry(created,"BLOCK",null,r.startDate(),r.endDate(),null,"ACTIVE");
 }
 @Transactional public Entry hold(Long id,AppUser user,HoldRequest r){
  lock(id);owned(id,user);Agreement a=agreements.findById(r.agreementId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Agreement not found"));
  if(!a.property.id.equals(id)||!a.owner.id.equals(user.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Agreement does not belong to this property");
  if(a.status!=Agreement.Status.DRAFT&&a.status!=Agreement.Status.PENDING_TENANT&&a.status!=Agreement.Status.PENDING_OWNER)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Only a draft or pending agreement can have a hold");
  if(a.endDate==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A hold requires an agreement end date");
  requireFree(id,a.startDate,a.endDate,null);
  Instant expiry=Instant.now().plus(Duration.ofHours(r.hours()));
  Long created=jdbc.queryForObject("insert into calendar_blocks(property_id,agreement_id,kind,start_date,end_date,expires_at) values (?,?,'HOLD',?,?,?) returning id",Long.class,id,a.id,a.startDate,a.endDate,java.sql.Timestamp.from(expiry));
  return new Entry(created,"HOLD",a.id,a.startDate,a.endDate,expiry,"ACTIVE");
 }
 @Transactional public void cancel(Long id,Long blockId,AppUser user){lock(id);owned(id,user);int n=jdbc.update("update calendar_blocks set cancelled_at=now() where id=? and property_id=? and cancelled_at is null",blockId,id);if(n==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Calendar entry not found");}
 public void releaseHold(Long agreementId){jdbc.update("update calendar_blocks set cancelled_at=now() where agreement_id=? and cancelled_at is null",agreementId);}
}
