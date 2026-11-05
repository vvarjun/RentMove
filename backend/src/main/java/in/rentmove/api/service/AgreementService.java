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
 public AgreementService(AgreementRepository agreements,PropertyRepository properties,UserRepository users,RentInvoiceRepository invoices,
                         DebitMandateRepository mandates,BillingService billing,PricingService pricing,CalendarService calendar,jakarta.persistence.EntityManager entityManager){
  this.agreements=agreements;this.properties=properties;this.users=users;this.invoices=invoices;this.mandates=mandates;this.billing=billing;this.pricing=pricing;this.calendar=calendar;this.entityManager=entityManager;
 }

 public record CreateRequest(@NotNull Long propertyId,@NotBlank @Email String tenantEmail,@NotNull @DecimalMin("1") BigDecimal rentAmount,
                             @DecimalMin("0") BigDecimal depositAmount,@Min(1) @Max(28) Integer billingDay,
                             @NotNull LocalDate startDate,LocalDate endDate,Agreement.TermType termType,
                             @Size(max=2000) String notes){}
 public record MandateRequest(@NotNull DebitMandate.Method method,@DecimalMin("1") BigDecimal maxAmount){}
 public record View(Long id,Long propertyId,String propertyTitle,String city,String ownerName,String ownerEmail,
                    String tenantName,String tenantEmail,String status,String termType,BigDecimal rentAmount,
                    BigDecimal depositAmount,int billingDay,LocalDate startDate,LocalDate endDate,
                    BigDecimal commissionPercent,BigDecimal commissionAmount,String commissionStatus,
                    boolean autoDebitEnabled,String mandateMethod,String mandateReference,String notes,
                    Instant createdAt,Instant signedAt,Instant terminatedAt){}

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
  if(property.category!=Property.Category.RENT)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Agreements can only be created for rental listings");
  if(property.status!=Property.Status.ACTIVE)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Reopen the listing before creating an agreement");
  AppUser tenant=users.findByEmail(r.tenantEmail().trim().toLowerCase(Locale.ROOT))
    .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Tenant is not registered. Ask them to sign up first."));
  if(tenant.id.equals(owner.id))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"You cannot rent your own property");
  if(r.endDate()!=null&&!r.endDate().isAfter(r.startDate()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"End date must be after the start date");
  Agreement a=new Agreement();
  a.property=property;a.owner=owner;a.tenant=tenant;a.status=Agreement.Status.DRAFT;
  a.termType=r.termType()==null?Agreement.TermType.LONG_TERM:r.termType();
  a.rentAmount=scale(r.rentAmount());a.depositAmount=r.depositAmount()==null?BigDecimal.ZERO.setScale(2):scale(r.depositAmount());
  a.billingDay=r.billingDay()==null?Math.min(r.startDate().getDayOfMonth(),28):r.billingDay();
  a.startDate=r.startDate();a.endDate=r.endDate();a.notes=r.notes();
  a.commissionPercent=pricing.commissionPercent(owner.id);a.commissionAmount=pricing.commissionFor(owner.id,a.rentAmount);
  a.commissionStatus=Agreement.CommissionStatus.PENDING;a.autoDebitEnabled=false;
  return view(agreements.saveAndFlush(a));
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
  a.status=Agreement.Status.ACTIVE;a.signedAt=Instant.now();
  a.commissionPercent=pricing.commissionPercent(a.owner.id);a.commissionAmount=pricing.commissionFor(a.owner.id,a.rentAmount);
  a.commissionStatus=Agreement.CommissionStatus.PENDING;
  agreements.saveAndFlush(a);
  calendar.releaseHold(a.id);
  billing.generateInvoices(a,LocalDate.now().plusMonths(1));
  return view(a);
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
    a.createdAt,a.signedAt,a.terminatedAt);
 }

 private BigDecimal scale(BigDecimal value){return value.setScale(2,RoundingMode.HALF_UP);}
}
