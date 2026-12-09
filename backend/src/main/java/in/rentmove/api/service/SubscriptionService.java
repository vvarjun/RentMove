package in.rentmove.api.service;
import in.rentmove.api.model.*;
import in.rentmove.api.repo.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal; import java.time.Instant; import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service public class SubscriptionService {
 private final SubscriptionRepository subscriptions;
 private final PaymentRepository payments;
 private final PricingService pricing;
 private final EntityManager entityManager; private final JdbcTemplate jdbc;
 public SubscriptionService(SubscriptionRepository subscriptions,PaymentRepository payments,PricingService pricing,EntityManager entityManager,JdbcTemplate jdbc){this.subscriptions=subscriptions;this.payments=payments;this.pricing=pricing;this.entityManager=entityManager;this.jdbc=jdbc;}

 public record PlanView(String plan,String status,boolean premium,BigDecimal price,Instant startedAt,Instant expiresAt,
                        BigDecimal freeCommissionPercent,BigDecimal premiumCommissionPercent,BigDecimal premiumPricePerMonth,int premiumDays,
                        BigDecimal stayFreeCommissionPercent,BigDecimal stayPremiumCommissionPercent){}
 public record SubscribeRequest(String plan){}

 public PlanView view(AppUser owner){
  Subscription s=subscriptions.findByOwnerId(owner.id).orElse(null);
  boolean premium=pricing.isPremium(owner.id);
  return new PlanView(premium?Subscription.Plan.PREMIUM.name():Subscription.Plan.FREE.name(),
    s==null?"NONE":s.status.name(),premium,s==null?BigDecimal.ZERO:s.price,
    s==null?null:s.startedAt,s==null?null:s.expiresAt,
    pricing.freeCommissionPercent(),pricing.premiumCommissionPercent(),pricing.premiumPrice(),pricing.premiumDays(),
    pricing.stayFreeCommissionPercent(),pricing.stayPremiumCommissionPercent());
 }

 @Transactional public PlanView subscribe(AppUser owner,SubscribeRequest request){
  requireOwner(owner);
  String plan=request.plan()==null?"PREMIUM":request.plan().trim().toUpperCase();
  if(!plan.equals("PREMIUM"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Only the PREMIUM plan can be purchased");
  entityManager.find(AppUser.class,owner.id,LockModeType.PESSIMISTIC_WRITE);
  Instant now=Instant.now();
  Subscription s=subscriptions.findByOwnerId(owner.id).orElseGet(()->{Subscription n=new Subscription();n.owner=owner;return n;});
  if(s.id!=null)entityManager.refresh(s);
  if(s.id!=null&&s.plan==Subscription.Plan.PREMIUM&&s.status==Subscription.Status.ACTIVE&&(s.expiresAt==null||s.expiresAt.isAfter(now)))return view(owner);
  s.plan=Subscription.Plan.PREMIUM;s.status=Subscription.Status.ACTIVE;s.price=pricing.premiumPrice();
  s.startedAt=now;s.expiresAt=now.plus(pricing.premiumDays(),ChronoUnit.DAYS);s.updatedAt=now;
  subscriptions.saveAndFlush(s);
  Payment p=new Payment();p.paymentType=Payment.Type.SUBSCRIPTION;p.subscription=s;p.payer=owner;p.amount=s.price;
  p.method=Payment.Method.MOCK;p.reference="SUB-"+UUID.randomUUID().toString().substring(0,8).toUpperCase();
  p.status=Payment.Status.SUCCESS;p.paidAt=now;p.recordedBy=owner;p.note="Premium subscription ("+pricing.premiumDays()+" days, mock payment)";
  jdbc.update("insert into payments(payment_type,subscription_id,payer_id,amount,method,reference,status,paid_at,recorded_by,note,idempotency_key) values('SUBSCRIPTION',?,?,?,?,?,?,?,?,?,?) on conflict (idempotency_key) do nothing",
   s.id,owner.id,s.price,Payment.Method.MOCK.name(),p.reference,p.status.name(),java.sql.Timestamp.from(now),owner.id,p.note,
   "sub:"+owner.id+":"+s.id+":"+java.time.YearMonth.now());
  return view(owner);
 }

 @Transactional public PlanView cancel(AppUser owner){
  requireOwner(owner);
  entityManager.find(AppUser.class,owner.id,LockModeType.PESSIMISTIC_WRITE);
  Subscription s=subscriptions.findByOwnerId(owner.id).orElseThrow(()->new ResponseStatusException(HttpStatus.BAD_REQUEST,"No subscription found"));
  entityManager.refresh(s);
  s.status=Subscription.Status.CANCELLED;s.updatedAt=Instant.now();subscriptions.save(s);
  return view(owner);
 }

 private void requireOwner(AppUser owner){if(owner.role!=AppUser.Role.OWNER)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Owner account required");}
}
