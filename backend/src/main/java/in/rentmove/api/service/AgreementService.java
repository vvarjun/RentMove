package in.rentmove.api.service;
import in.rentmove.api.model.*;
import in.rentmove.api.repo.*;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal; import java.math.RoundingMode;
import java.time.Instant; import java.time.LocalDate;
import java.util.List; import java.util.Locale; import java.util.UUID;

@Service public class AgreementService {
 private final AgreementRepository agreements;
 private final PropertyRepository properties;
 private final UserRepository users;
 private final RentInvoiceRepository invoices;
 private final DebitMandateRepository mandates;
 private final BillingService billing;
 private final PricingService pricing;
 private final CalendarService calendar;private final jakarta.persistence.EntityManager entityManager;
 private final org.springframework.jdbc.core.JdbcTemplate jdbc;
 @org.springframework.beans.factory.annotation.Value("${app.demo-data:false}") private boolean demoData;
 public AgreementService(AgreementRepository agreements,PropertyRepository properties,UserRepository users,RentInvoiceRepository invoices,
                          DebitMandateRepository mandates,BillingService billing,PricingService pricing,CalendarService calendar,jakarta.persistence.EntityManager entityManager,org.springframework.jdbc.core.JdbcTemplate jdbc){
  this.agreements=agreements;this.properties=properties;this.users=users;this.invoices=invoices;this.mandates=mandates;this.billing=billing;this.pricing=pricing;this.calendar=calendar;this.entityManager=entityManager;this.jdbc=jdbc;
 }

 public record CreateRequest(@NotNull Long propertyId,@NotBlank @Email String tenantEmail,@NotNull @DecimalMin("1") BigDecimal rentAmount,
                             @DecimalMin("0") BigDecimal depositAmount,@Min(1) @Max(28) Integer billingDay,
                             @NotNull LocalDate startDate,LocalDate endDate,Agreement.TermType termType,
                             @Size(max=2000) String notes,
                             Agreement.LateFeeType lateFeeType,@DecimalMin("0") BigDecimal lateFeeValue,
                             @Min(0) @Max(30) Integer lateFeeGraceDays,@Min(0) @Max(90) Integer noticeDays){
  /** Without late-fee or notice terms (no late fee, 30 days' notice). */
  public CreateRequest(Long propertyId,String tenantEmail,BigDecimal rentAmount,BigDecimal depositAmount,Integer billingDay,
                       LocalDate startDate,LocalDate endDate,Agreement.TermType termType,String notes){
   this(propertyId,tenantEmail,rentAmount,depositAmount,billingDay,startDate,endDate,termType,notes,null,null,null,null);
  }
 }
 /** Late fee and notice terms, and any notice given, as shown on the agreement. */
 public record Terms(String lateFeeType,BigDecimal lateFeeValue,int lateFeeGraceDays,String lateFeeText,int noticeDays,
                     Instant noticeGivenAt,String noticeGivenBy,String noticeReason,LocalDate moveOutDate,LocalDate originalEndDate,
                     LocalDate earliestMoveOut){}
 public record MandateRequest(@NotNull DebitMandate.Method method,@DecimalMin("1") BigDecimal maxAmount){}
 public record StayRequest(@NotNull Long propertyId,@NotNull LocalDate startDate,LocalDate endDate,@NotNull Agreement.TermType termType,
                           @Size(max=2000) String tenantRequests,@NotNull @AssertTrue Boolean acceptOwnerTerms,
                           @NotNull BigDecimal expectedRent,@NotNull BigDecimal expectedDeposit,@Size(max=2000) String expectedConditions){}
 public record View(Long id,Long propertyId,String propertyTitle,String city,String ownerName,String ownerEmail,
                    String tenantName,String tenantEmail,String status,String termType,BigDecimal rentAmount,
                    BigDecimal depositAmount,int billingDay,LocalDate startDate,LocalDate endDate,
                    BigDecimal commissionPercent,BigDecimal commissionAmount,String commissionStatus,
                    boolean autoDebitEnabled,String mandateMethod,String mandateReference,String notes,
                     Instant createdAt,Instant signedAt,Instant terminatedAt,String ownerTermsSnapshot,String tenantRequests,Instant tenantTermsAcceptedAt,
                     String signatureMode,String verificationCode,String state,StampDuty.Estimate stampDuty,Terms terms){}

 @Transactional public List<View> mine(AppUser user){
  List<Agreement> list=user.role==AppUser.Role.OWNER
    ?agreements.findByOwnerIdOrderByIdDesc(user.id)
    :agreements.findByTenantIdOrderByIdDesc(user.id);
  return list.stream().map(this::view).toList();
 }

 @Transactional public View get(Long id,AppUser user){
  Agreement a=load(id);
  if(!a.owner.id.equals(user.id)&&!a.tenant.id.equals(user.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You are not part of this agreement");
  return view(a);
 }

 @Transactional public View create(AppUser owner,CreateRequest r){
  if(owner.role!=AppUser.Role.OWNER)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Owner account required");
  Property property=properties.findById(r.propertyId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Property not found"));
  if(!property.owner.id.equals(owner.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This property belongs to another owner");
  if(property.category!=Property.Category.RENT||property.propertyType==Property.PropertyType.PLOT)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Agreements can only be created for residential rental listings; plot arrangements are handled outside RentMove");
  if(property.status!=Property.Status.ACTIVE)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Reopen the listing before creating an agreement");
  AppUser tenant=users.findByEmail(r.tenantEmail().trim().toLowerCase(Locale.ROOT))
    .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Tenant is not registered. Ask them to sign up first."));
  if(tenant.id.equals(owner.id))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"You cannot rent your own property");
  if(r.endDate()!=null&&!r.endDate().isAfter(r.startDate()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"End date must be after the start date");
  Agreement.TermType term=r.termType()==null?Agreement.TermType.LONG_TERM:r.termType();
  requireTermLimit(term,r.startDate(),r.endDate());
  Agreement a=new Agreement();
  a.property=property;a.owner=owner;a.tenant=tenant;a.status=Agreement.Status.DRAFT;
  a.termType=term;
  a.rentAmount=scale(r.rentAmount());a.depositAmount=r.depositAmount()==null?BigDecimal.ZERO.setScale(2):scale(r.depositAmount());
  a.billingDay=r.billingDay()==null?Math.min(r.startDate().getDayOfMonth(),28):r.billingDay();
  a.startDate=r.startDate();a.endDate=r.endDate();a.notes=r.notes();
  Agreement.LateFeeType feeType=r.lateFeeType()==null?Agreement.LateFeeType.NONE:r.lateFeeType();
  int grace=r.lateFeeGraceDays()==null?5:r.lateFeeGraceDays();
  String feeProblem=TenancyRules.checkLateFee(feeType,r.lateFeeValue(),grace,a.rentAmount);
  if(feeProblem!=null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,feeProblem);
  a.lateFeeType=feeType;a.lateFeeValue=feeType==Agreement.LateFeeType.NONE?BigDecimal.ZERO.setScale(2):scale(r.lateFeeValue());
  a.lateFeeGraceDays=grace;a.noticeDays=r.noticeDays()==null?30:r.noticeDays();
  a.commissionPercent=pricing.commissionPercent(owner.id);a.commissionAmount=pricing.commissionFor(owner.id,a.rentAmount);
  a.commissionStatus=Agreement.CommissionStatus.PENDING;a.autoDebitEnabled=false;
  return view(agreements.saveAndFlush(a));
 }

 @Transactional public View requestStay(AppUser tenant,StayRequest r){
  if(tenant.role!=AppUser.Role.USER)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"A tenant account is required to request a stay");
  calendar.lock(r.propertyId());
  Property p=properties.findById(r.propertyId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Property not found"));
  if(p.owner.id.equals(tenant.id)||p.status!=Property.Status.ACTIVE||p.category!=Property.Category.RENT||p.propertyType==Property.PropertyType.PLOT)
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"This residential rental is not available for requests");
  if(p.securityDeposit==null||p.stayType==Property.StayType.UNSPECIFIED)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"The owner has not yet set the deposit and stay type for direct requests");
  if(p.stayType!=Property.StayType.BOTH&&!p.stayType.name().equals(r.termType().name()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"This stay type is not offered by the owner");
  if(r.startDate().isBefore(LocalDate.now())||r.endDate()!=null&&!r.endDate().isAfter(r.startDate()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose valid future dates; the end date must be after the start date");
  if(r.termType()==Agreement.TermType.SHORT_TERM&&r.endDate()==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Short stays require an end date");
  requireTermLimit(r.termType(),r.startDate(),r.endDate());
  if(p.availableFrom!=null&&r.startDate().isBefore(p.availableFrom)||p.availableUntil!=null&&(r.endDate()==null||r.endDate().isAfter(p.availableUntil)))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Requested dates are outside the owner's availability window");
  String conditions=p.rentalConditions==null?"":p.rentalConditions.trim();
  String expected=r.expectedConditions()==null?"":r.expectedConditions().trim();
  if(p.price.compareTo(r.expectedRent())!=0||p.securityDeposit.compareTo(r.expectedDeposit())!=0||!conditions.equals(expected))throw new ResponseStatusException(HttpStatus.CONFLICT,"The listing terms changed. Refresh and review them before requesting.");
  calendar.requireFree(p.id,r.startDate(),r.endDate(),null);
  Agreement a=new Agreement();a.property=p;a.owner=p.owner;a.tenant=tenant;a.status=Agreement.Status.PENDING_OWNER;
  a.termType=r.termType();a.rentAmount=scale(p.price);a.depositAmount=scale(p.securityDeposit);a.billingDay=Math.min(r.startDate().getDayOfMonth(),28);
  a.startDate=r.startDate();a.endDate=r.endDate();a.ownerTermsSnapshot=conditions;
  a.tenantRequests=r.tenantRequests()==null?null:r.tenantRequests().trim();a.tenantTermsAcceptedAt=Instant.now();
  a.commissionPercent=pricing.commissionPercent(p.owner.id);a.commissionAmount=pricing.commissionFor(p.owner.id,a.rentAmount);
  return view(agreements.saveAndFlush(a));
 }

 @Transactional public View approveRequest(Long id,AppUser owner){
  Agreement a=load(id);calendar.lock(a.property.id);entityManager.refresh(a);entityManager.refresh(a.property);
  if(!a.owner.id.equals(owner.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This request belongs to another owner");
  if(a.status!=Agreement.Status.PENDING_OWNER)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"This request is not awaiting owner approval");
  if(a.property.status!=Property.Status.ACTIVE||a.property.category!=Property.Category.RENT||a.startDate.isBefore(LocalDate.now()))throw new ResponseStatusException(HttpStatus.CONFLICT,"The listing or requested dates are no longer available");
  if(a.property.availableFrom!=null&&a.startDate.isBefore(a.property.availableFrom)||a.property.availableUntil!=null&&(a.endDate==null||a.endDate.isAfter(a.property.availableUntil)))throw new ResponseStatusException(HttpStatus.CONFLICT,"Requested dates are outside the current availability window");
  calendar.requireFree(a.property.id,a.startDate,a.endDate,a.id);return activate(a);
 }
 @Transactional public View declineRequest(Long id,AppUser owner){
  Agreement a=load(id);calendar.lock(a.property.id);entityManager.refresh(a);
  if(!a.owner.id.equals(owner.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This request belongs to another owner");
  if(a.status!=Agreement.Status.PENDING_OWNER)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"This request is not awaiting owner approval");
  a.status=Agreement.Status.CANCELLED;a.terminatedAt=Instant.now();agreements.save(a);calendar.releaseHold(a.id);return view(a);
 }

 @Transactional public View send(Long id,AppUser owner){
  Agreement a=load(id);
  calendar.lock(a.property.id);entityManager.refresh(a);
  if(!a.owner.id.equals(owner.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This agreement belongs to another owner");
  if(a.status!=Agreement.Status.DRAFT)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Only draft agreements can be sent");
  a.status=Agreement.Status.PENDING_TENANT;agreements.save(a);
  return view(a);
 }

 @Transactional public View accept(Long id,AppUser tenant){
  Agreement a=load(id);
  calendar.lock(a.property.id);entityManager.refresh(a);entityManager.refresh(a.property);
  if(!a.tenant.id.equals(tenant.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This invitation is for another tenant");
  if(a.status!=Agreement.Status.PENDING_TENANT)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"This agreement is not awaiting your acceptance");
  if(a.property.status!=Property.Status.ACTIVE)throw new ResponseStatusException(HttpStatus.CONFLICT,"This listing is no longer active");
  calendar.requireFree(a.property.id,a.startDate,a.endDate,a.id);
  return activate(a);
 }
 private View activate(Agreement a){return activate(a,false);}
 private View activate(Agreement a,boolean demoSeed){
  if(a.property.propertyType==Property.PropertyType.PLOT)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Plot arrangements are handled outside RentMove");
  if(a.termType==Agreement.TermType.LONG_TERM&&!demoSeed){
   Integer confirmed=jdbc.queryForObject("select count(*) from (select owner_confirmed_at,tenant_confirmed_at from executed_agreement_documents where agreement_id=? order by id desc limit 1) d where owner_confirmed_at is not null and tenant_confirmed_at is not null",Integer.class,a.id);
   if(confirmed==null||confirmed!=1)throw new ResponseStatusException(HttpStatus.CONFLICT,"Both parties must confirm the latest executed agreement before activation");
  }
  a.status=Agreement.Status.ACTIVE;a.signedAt=Instant.now();
  a.commissionPercent=pricing.commissionPercent(a.owner.id);a.commissionAmount=pricing.commissionFor(a.owner.id,a.rentAmount);
  a.commissionStatus=Agreement.CommissionStatus.PENDING;
  agreements.saveAndFlush(a);
  calendar.releaseHold(a.id);
  billing.generateInvoices(a,LocalDate.now().plusMonths(1));
  return view(a);
 }

 // Only called by the explicitly enabled local demo seeder; never exposed through a controller.
 @Transactional View activateDemo(Long id,AppUser tenant){
  if(!demoData)throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  Agreement a=load(id);calendar.lock(a.property.id);entityManager.refresh(a);
  if(!a.tenant.id.equals(tenant.id)||a.status!=Agreement.Status.PENDING_TENANT)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  calendar.requireFree(a.property.id,a.startDate,a.endDate,a.id);return activate(a,true);
 }

 @Transactional public View activateConfirmed(Long id,AppUser actor){
  Agreement a=load(id);calendar.lock(a.property.id);entityManager.refresh(a);entityManager.refresh(a.property);
  if(!a.owner.id.equals(actor.id)&&!a.tenant.id.equals(actor.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  if(a.termType!=Agreement.TermType.LONG_TERM||(a.status!=Agreement.Status.PENDING_OWNER&&a.status!=Agreement.Status.PENDING_TENANT))throw new ResponseStatusException(HttpStatus.CONFLICT,"Agreement is not awaiting confirmation");
  if(a.property.status!=Property.Status.ACTIVE||a.property.category!=Property.Category.RENT||a.startDate.isBefore(LocalDate.now()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Listing or dates are no longer available");
  if(a.property.availableFrom!=null&&a.startDate.isBefore(a.property.availableFrom)||a.property.availableUntil!=null&&(a.endDate==null||a.endDate.isAfter(a.property.availableUntil)))throw new ResponseStatusException(HttpStatus.CONFLICT,"Dates are outside the availability window");
  calendar.requireFree(a.property.id,a.startDate,a.endDate,a.id);return activate(a);
 }

 @Transactional public View decline(Long id,AppUser tenant){
  Agreement a=load(id);
  calendar.lock(a.property.id);entityManager.refresh(a);
  if(!a.tenant.id.equals(tenant.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This invitation is for another tenant");
  if(a.status!=Agreement.Status.PENDING_TENANT)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"This agreement is not awaiting your acceptance");
  a.status=Agreement.Status.CANCELLED;a.terminatedAt=Instant.now();agreements.save(a);calendar.releaseHold(a.id);
  return view(a);
 }

 @Transactional public View terminate(Long id,AppUser actor){
  Agreement a=load(id);
  calendar.lock(a.property.id);entityManager.refresh(a);
  if(!a.owner.id.equals(actor.id)&&!a.tenant.id.equals(actor.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You are not part of this agreement");
  if(a.status==Agreement.Status.TERMINATED||a.status==Agreement.Status.CANCELLED)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Agreement is already closed");
  boolean wasActive=a.status==Agreement.Status.ACTIVE;
  a.status=wasActive?Agreement.Status.TERMINATED:Agreement.Status.CANCELLED;a.terminatedAt=Instant.now();
  agreements.save(a);
  calendar.releaseHold(a.id);
  mandates.findByAgreementId(a.id).ifPresent(m->{m.status=DebitMandate.Status.REVOKED;m.revokedAt=Instant.now();mandates.save(m);});
  a.autoDebitEnabled=false;agreements.save(a);
  if(wasActive){
   LocalDate today=LocalDate.now();
   for(RentInvoice inv:invoices.findByAgreementIdOrderByPeriodStartAsc(a.id)){
    if(inv.status!=RentInvoice.Status.PAID&&inv.status!=RentInvoice.Status.VOID&&inv.periodStart.isAfter(today)){
     inv.status=RentInvoice.Status.VOID;invoices.save(inv);
    }
   }
  }
  return view(a);
 }

 @Transactional public View settleCommission(Long id,AppUser owner){
  Agreement a=load(id);
  billing.settleCommission(a,owner);
  return view(a);
 }

 @Transactional public View enableMandate(Long id,AppUser tenant,MandateRequest request){
  Agreement a=load(id);
  if(!a.tenant.id.equals(tenant.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Only the tenant can set up auto-debit");
  if(a.status!=Agreement.Status.ACTIVE)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Auto-debit can only be enabled on an active agreement");
  DebitMandate m=mandates.findByAgreementId(a.id).orElseGet(()->{DebitMandate n=new DebitMandate();n.agreement=a;n.tenant=tenant;return n;});
  if(m.status==DebitMandate.Status.REVOKED||m.mandateReference==null)
   m.mandateReference="MAND-"+a.id+"-"+UUID.randomUUID().toString().substring(0,6).toUpperCase();
  m.method=request.method();m.maxAmount=request.maxAmount();m.status=DebitMandate.Status.ACTIVE;m.revokedAt=null;
  mandates.save(m);
  a.autoDebitEnabled=true;agreements.save(a);
  return view(a);
 }

 @Transactional public View revokeMandate(Long id,AppUser tenant){
  Agreement a=load(id);
  if(!a.tenant.id.equals(tenant.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Only the tenant can revoke auto-debit");
  DebitMandate m=mandates.findByAgreementId(a.id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"No auto-debit mandate found"));
  m.status=DebitMandate.Status.REVOKED;m.revokedAt=Instant.now();mandates.save(m);
  a.autoDebitEnabled=false;agreements.save(a);
  return view(a);
 }

 private Agreement load(Long id){return agreements.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Agreement not found"));}

 private View view(Agreement a){
  DebitMandate m=mandates.findByAgreementId(a.id).orElse(null);
  String mandateMethod=m==null||m.status!=DebitMandate.Status.ACTIVE?null:m.method.name();
  String mandateReference=m==null||m.status!=DebitMandate.Status.ACTIVE?null:m.mandateReference;
  return new View(a.id,a.property.id,a.property.title,a.property.city,a.owner.name,a.owner.email,a.tenant.name,a.tenant.email,
    a.status.name(),a.termType.name(),a.rentAmount,a.depositAmount,a.billingDay,a.startDate,a.endDate,a.commissionPercent,
    a.commissionAmount,a.commissionStatus.name(),a.autoDebitEnabled,mandateMethod,mandateReference,a.notes,
     a.createdAt,a.signedAt,a.terminatedAt,a.ownerTermsSnapshot,a.tenantRequests,a.tenantTermsAcceptedAt,
     a.signatureMode,a.verificationCode,a.property.state,
     a.termType==Agreement.TermType.LONG_TERM&&a.startDate!=null&&(a.endDate==null||!a.endDate.isBefore(a.startDate))
       ?StampDuty.lease(a.property.state,a.startDate,a.endDate):null,
     terms(a));
 }

 static Terms terms(Agreement a){
  return new Terms(a.lateFeeType.name(),a.lateFeeValue,a.lateFeeGraceDays,lateFeeText(a),a.noticeDays,a.noticeGivenAt,
    a.noticeGivenBy==null?null:a.noticeGivenBy.name,a.noticeReason,a.moveOutDate,a.originalEndDate,
    TenancyRules.earliestMoveOut(LocalDate.now(DepositRules.INDIA),a.noticeDays));
 }

 /** The late-fee term in words, as printed on the agreement. */
 public static String lateFeeText(Agreement a){
  if(a.lateFeeType==Agreement.LateFeeType.NONE)return "No late fee";
  String fee=a.lateFeeType==Agreement.LateFeeType.FLAT?"Rs "+a.lateFeeValue.setScale(0,RoundingMode.HALF_UP).toPlainString()
    :a.lateFeeValue.stripTrailingZeros().toPlainString()+"% of the month's rent";
  return fee+", charged once if rent is unpaid "+a.lateFeeGraceDays+" day"+(a.lateFeeGraceDays==1?"":"s")+" after the due date";
 }

 /** Long-term agreements are fixed 11-month terms. Renewal creates a fresh agreement. */
 private void requireTermLimit(Agreement.TermType type,LocalDate start,LocalDate end){
  if(type!=Agreement.TermType.LONG_TERM)return;
  if(end==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Long-term agreements need an end date; the maximum fixed term is 11 months");
  LocalDate max=start.plusMonths(11).minusDays(1);
  if(end.isAfter(max))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Long-term agreements are limited to an 11-month fixed term. Renewal creates a fresh agreement.");
 }
 private BigDecimal scale(BigDecimal value){return value.setScale(2,RoundingMode.HALF_UP);}
}
