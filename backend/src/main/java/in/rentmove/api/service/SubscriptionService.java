package in.rentmove.api.service;
import in.rentmove.api.model.*;
import in.rentmove.api.repo.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal; import java.time.Instant; import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service public class SubscriptionService {
 private final SubscriptionRepository subscriptions;
 private final PaymentRepository payments;
 private final PricingService pricing;
 public SubscriptionService(SubscriptionRepository subscriptions,PaymentRepository payments,PricingService pricing){this.subscriptions=subscriptions;this.payments=payments;this.pricing=pricing;}

 public record PlanView(String plan,String status,boolean premium,BigDecimal price,Instant startedAt,Instant expiresAt,
                        BigDecimal freeCommissionPercent,BigDecimal premiumCommissionPercent,BigDecimal premiumPricePerMonth,int premiumDays){}
 public record SubscribeRequest(String plan){}

 public PlanView view(AppUser owner){
  Subscription s=subscriptions.findByOwnerId(owner.id).orElse(null);
  boolean premium=pricing.isPremium(owner.id);
  return new PlanView(premium?Subscription.Plan.PREMIUM.name():Subscription.Plan.FREE.name(),
    s==null?"NONE":s.status.name(),premium,s==null?BigDecimal.ZERO:s.price,
    s==null?null:s.startedAt,s==null?null:s.expiresAt,
    pricing.freeCommissionPercent(),pricing.premiumCommissionPercent(),pricing.premiumPrice(),pricing.premiumDays());
 }

 @Transactional public PlanView subscribe(AppUser owner,SubscribeRequest request){
  requireOwner(owner);
  String plan=request.plan()==null?"PREMIUM":request.plan().trim().toUpperCase();
  if(!plan.equals("PREMIUM"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Only the PREMIUM plan can be purchased");
  Instant now=Instant.now();
  Subscription s=subscriptions.findByOwnerId(owner.id).orElseGet(()->{Subscription n=new Subscription();n.owner=owner;return n;});
  s.plan=Subscription.Plan.PREMIUM;s.status=Subscription.Status.ACTIVE;s.price=pricing.premiumPrice();
  s.startedAt=now;s.expiresAt=now.plus(pricing.premiumDays(),ChronoUnit.DAYS);s.updatedAt=now;
  subscriptions.saveAndFlush(s);
  Payment p=new Payment();p.paymentType=Payment.Type.SUBSCRIPTION;p.subscription=s;p.payer=owner;p.amount=s.price;
  p.method=Payment.Method.MOCK;p.reference="SUB-"+UUID.randomUUID().toString().substring(0,8).toUpperCase();
  p.status=Payment.Status.SUCCESS;p.paidAt=now;p.recordedBy=owner;p.note="Premium subscription ("+pricing.premiumDays()+" days, mock payment)";
  payments.save(p);
  return view(owner);
 }

 @Transactional public PlanView cancel(AppUser owner){
  requireOwner(owner);
  Subscription s=subscriptions.findByOwnerId(owner.id).orElseThrow(()->new ResponseStatusException(HttpStatus.BAD_REQUEST,"No subscription found"));
  s.status=Subscription.Status.CANCELLED;s.updatedAt=Instant.now();subscriptions.save(s);
  return view(owner);
 }

 private void requireOwner(AppUser owner){if(owner.role!=AppUser.Role.OWNER)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Owner account required");}
}
