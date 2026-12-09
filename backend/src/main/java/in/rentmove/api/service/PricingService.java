package in.rentmove.api.service;
import in.rentmove.api.model.Subscription;
import in.rentmove.api.repo.SubscriptionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.math.BigDecimal; import java.math.RoundingMode; import java.time.Instant;

@Service public class PricingService {
 private final SubscriptionRepository subscriptions;
 @Value("${app.billing.commission-free-percent:5}") private BigDecimal freeCommission;
 @Value("${app.billing.commission-premium-percent:2}") private BigDecimal premiumCommission;
 @Value("${app.billing.premium-price:499}") private BigDecimal premiumPrice;
 @Value("${app.billing.premium-days:30}") private int premiumDays;
 @Value("${app.billing.stay-commission-free-percent:10}") private BigDecimal stayFreeCommission;
 @Value("${app.billing.stay-commission-premium-percent:7}") private BigDecimal stayPremiumCommission;
 public PricingService(SubscriptionRepository subscriptions){this.subscriptions=subscriptions;}
 public boolean isPremium(Long ownerId){return subscriptions.findByOwnerId(ownerId).map(this::activePremium).orElse(false);}
 private boolean activePremium(Subscription s){return s.plan==Subscription.Plan.PREMIUM&&s.status==Subscription.Status.ACTIVE&&(s.expiresAt==null||s.expiresAt.isAfter(Instant.now()));}
 public BigDecimal commissionPercent(Long ownerId){return isPremium(ownerId)?premiumCommission:freeCommission;}
 public BigDecimal commissionFor(Long ownerId,BigDecimal rent){return rent.multiply(commissionPercent(ownerId)).divide(BigDecimal.valueOf(100),2,RoundingMode.HALF_UP);}
 /** Short-stay commission is retained from the owner payout; the guest pays the quoted total. */
 public BigDecimal stayCommissionPercent(Long ownerId){return isPremium(ownerId)?stayPremiumCommission:stayFreeCommission;}
 public BigDecimal stayCommissionFor(Long ownerId,BigDecimal stayTotal){return stayTotal.multiply(stayCommissionPercent(ownerId)).divide(BigDecimal.valueOf(100),2,RoundingMode.HALF_UP);}
 public BigDecimal freeCommissionPercent(){return freeCommission;}
 public BigDecimal premiumCommissionPercent(){return premiumCommission;}
 public BigDecimal stayFreeCommissionPercent(){return stayFreeCommission;}
 public BigDecimal stayPremiumCommissionPercent(){return stayPremiumCommission;}
 public BigDecimal premiumPrice(){return premiumPrice;}
 public int premiumDays(){return premiumDays;}
}
