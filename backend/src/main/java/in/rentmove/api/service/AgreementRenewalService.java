package in.rentmove.api.service;

import in.rentmove.api.model.Agreement;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.AgreementRepository;
import in.rentmove.api.repo.UserRepository;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Eleven-month fixed terms renew only by request and mutual approval.
 *  Every approved renewal is a brand new agreement, never an extension of the old one. */
@Service public class AgreementRenewalService {
 private static final int WINDOW_DAYS=90;
 private final JdbcTemplate jdbc; private final AgreementRepository agreements; private final UserRepository users;
 private final AgreementService agreementService; private final CalendarService calendar;
 public AgreementRenewalService(JdbcTemplate jdbc,AgreementRepository agreements,UserRepository users,
   AgreementService agreementService,CalendarService calendar){
  this.jdbc=jdbc;this.agreements=agreements;this.users=users;this.agreementService=agreementService;this.calendar=calendar;
 }
 public record Request(@NotNull Long agreementId,@Size(max=2000) String note){}
 public record View(Long id,Long agreementId,Long propertyId,String propertyTitle,String tenantName,String ownerName,
   String requestedBy,String requestedByName,String status,String note,LocalDate proposedStart,LocalDate proposedEnd,
   Long newAgreementId,Instant createdAt,Instant decidedAt,String decidedByName){}
 private static final String SELECT="""
  select r.id,r.agreement_id,a.property_id,p.title,a.tenant_id,tenant.name as tenant_name,
         a.owner_id,owner.name as owner_name,r.requested_by,requester.name as requester_name,
         r.status,r.note,r.proposed_start,r.proposed_end,r.new_agreement_id,
         r.created_at,r.decided_at,decider.name as decider_name
  from agreement_renewals r
  join agreements a on a.id=r.agreement_id
  join properties p on p.id=a.property_id
  join app_users tenant on tenant.id=a.tenant_id
  join app_users owner on owner.id=a.owner_id
  join app_users requester on requester.id=r.requested_by
  left join app_users decider on decider.id=r.decided_by
  """;
 private View map(java.sql.ResultSet rs,int row) throws java.sql.SQLException {
  Timestamp decided=rs.getTimestamp("decided_at");
  return new View(rs.getLong("id"),rs.getLong("agreement_id"),rs.getLong("property_id"),rs.getString("title"),
   rs.getString("tenant_name"),rs.getString("owner_name"),rs.getString("requested_by"),rs.getString("requester_name"),
   rs.getString("status"),rs.getString("note"),
   rs.getDate("proposed_start").toLocalDate(),rs.getDate("proposed_end").toLocalDate(),
   (Long)rs.getObject("new_agreement_id"),rs.getTimestamp("created_at").toInstant(),
   decided==null?null:decided.toInstant(),rs.getString("decider_name"));
 }
 private View get(Long id){
  List<View> rows=jdbc.query(SELECT+" where r.id=?",this::map,id);
  if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Renewal request not found");
  return rows.get(0);
 }
 private Agreement partyAgreement(Long id,AppUser user){
  Agreement a=agreements.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Agreement not found"));
  if(!a.owner.id.equals(user.id)&&!a.tenant.id.equals(user.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You are not part of this agreement");
  return a;
 }
 @Transactional public List<View> mine(AppUser user){
  return jdbc.query(SELECT+" where a.owner_id=? or a.tenant_id=? order by r.id desc",this::map,user.id,user.id);
 }
 @Transactional public List<View> forAgreement(Long agreementId,AppUser user){
  partyAgreement(agreementId,user);
  return jdbc.query(SELECT+" where r.agreement_id=? order by r.id desc",this::map,agreementId);
 }
 @Transactional public View request(Request r,AppUser user){
  Agreement a=partyAgreement(r.agreementId(),user);
  if(a.status!=Agreement.Status.ACTIVE)throw new ResponseStatusException(HttpStatus.CONFLICT,"Only an active agreement can be renewed");
  if(a.termType!=Agreement.TermType.LONG_TERM||a.endDate==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Only fixed-term long-term agreements can be renewed");
  LocalDate today=LocalDate.now();
  if(a.endDate.isBefore(today))throw new ResponseStatusException(HttpStatus.CONFLICT,"The agreement has already ended. A new tenancy must be created.");
  if(a.endDate.isAfter(today.plusDays(WINDOW_DAYS)))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Renewal requests open within "+WINDOW_DAYS+" days of the end date");
  Long pending=jdbc.queryForObject("select count(*) from agreement_renewals where agreement_id=? and status in ('PENDING','APPROVED')",Long.class,a.id);
  if(pending!=null&&pending>0)throw new ResponseStatusException(HttpStatus.CONFLICT,"A renewal request for this agreement is already in progress");
  LocalDate start=a.endDate.plusDays(1);
  LocalDate end=start.plusMonths(11).minusDays(1);
  calendar.requireFree(a.property.id,start,end,null);
  Long id=jdbc.queryForObject("insert into agreement_renewals(agreement_id,requested_by,status,note,proposed_start,proposed_end) values (?,?,'PENDING',?,?,?) returning id",
    Long.class,a.id,user.id,r.note(),java.sql.Date.valueOf(start),java.sql.Date.valueOf(end));
  return get(id);
 }
 @Transactional public View decide(Long renewalId,AppUser user,boolean approve){
  View view=get(renewalId);
  Agreement a=partyAgreement(view.agreementId(),user);
  if(!view.status().equals("PENDING"))throw new ResponseStatusException(HttpStatus.CONFLICT,"This renewal request has already been decided");
  boolean requesterIsOwner=view.requestedBy().equals(String.valueOf(a.owner.id));
  boolean requesterIsTenant=view.requestedBy().equals(String.valueOf(a.tenant.id));
  boolean allowed=approve
    ?(requesterIsOwner?user.id.equals(a.tenant.id):user.id.equals(a.owner.id))
    :(requesterIsOwner||requesterIsTenant);
  if(!allowed)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Only the other party can approve this renewal");
  if(!approve){
   jdbc.update("update agreement_renewals set status='DECLINED',decided_at=now(),decided_by=? where id=? and status='PENDING'",user.id,renewalId);
   return get(renewalId);
  }
  calendar.lock(a.property.id);
  a=agreements.findById(a.id).orElseThrow();
  view=get(renewalId);
  if(!view.status().equals("PENDING"))throw new ResponseStatusException(HttpStatus.CONFLICT,"This renewal request has already been decided");
  if(a.status!=Agreement.Status.ACTIVE)throw new ResponseStatusException(HttpStatus.CONFLICT,"The agreement is no longer active");
  if(a.property.status!=in.rentmove.api.model.Property.Status.ACTIVE)throw new ResponseStatusException(HttpStatus.CONFLICT,"The listing is no longer active");
  if(view.proposedStart().isBefore(LocalDate.now()))throw new ResponseStatusException(HttpStatus.CONFLICT,"The renewal dates are no longer available");
  calendar.requireFree(a.property.id,view.proposedStart(),view.proposedEnd(),null);
  AgreementService.CreateRequest next=new AgreementService.CreateRequest(a.property.id,a.tenant.email,
    a.rentAmount,a.depositAmount,a.billingDay,view.proposedStart(),view.proposedEnd(),Agreement.TermType.LONG_TERM,
    "Renewal of agreement #"+a.id+". A fresh agreement and stamp duty are required for this term.",
    a.lateFeeType,a.lateFeeValue,a.lateFeeGraceDays,a.noticeDays);
  var created=agreementService.create(a.owner,next);
  agreementService.send(created.id(),a.owner);
  jdbc.update("update agreement_renewals set status='APPROVED',decided_at=now(),decided_by=?,new_agreement_id=? where id=? and status='PENDING'",
    user.id,created.id(),renewalId);
  return get(renewalId);
 }
 @Transactional public View cancel(Long renewalId,AppUser user){
  View view=get(renewalId);
  partyAgreement(view.agreementId(),user);
  if(!view.requestedBy().equals(String.valueOf(user.id)))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Only the requester can withdraw a renewal");
  if(!view.status().equals("PENDING"))throw new ResponseStatusException(HttpStatus.CONFLICT,"This renewal request has already been decided");
  jdbc.update("update agreement_renewals set status='CANCELLED',decided_at=now(),decided_by=? where id=? and status='PENDING'",user.id,renewalId);
  return get(renewalId);
 }
}
