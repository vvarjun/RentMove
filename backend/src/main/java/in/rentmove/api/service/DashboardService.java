package in.rentmove.api.service;
import in.rentmove.api.model.*;
import in.rentmove.api.repo.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal; import java.math.RoundingMode;
import java.time.Instant; import java.time.LocalDate; import java.time.YearMonth; import java.time.ZoneId;
import java.util.HashSet; import java.util.List; import java.util.Set;

@Service public class DashboardService {
 private final PropertyRepository properties;
 private final AgreementRepository agreements;
 private final RentInvoiceRepository invoices;
 private final UtilityBillRepository bills;
 private final PaymentRepository payments;
 private final PricingService pricing;
 private final BillingService billing;
 private final AgreementService agreementService;
 private final org.springframework.jdbc.core.JdbcTemplate jdbc;
 public DashboardService(PropertyRepository properties,AgreementRepository agreements,RentInvoiceRepository invoices,UtilityBillRepository bills,
                         PaymentRepository payments,PricingService pricing,BillingService billing,AgreementService agreementService,
                         org.springframework.jdbc.core.JdbcTemplate jdbc){
  this.properties=properties;this.agreements=agreements;this.invoices=invoices;this.bills=bills;this.payments=payments;
  this.pricing=pricing;this.billing=billing;this.agreementService=agreementService;this.jdbc=jdbc;
 }

 public record Totals(int propertyCount,int occupiedProperties,int activeAgreements,BigDecimal monthlyRentRoll,
                      BigDecimal collectedThisMonth,BigDecimal rentOutstanding,BigDecimal rentOverdue,
                      BigDecimal billsCollectedThisMonth,BigDecimal billsOutstanding,BigDecimal depositHeld,
                      BigDecimal commissionDue){}
 public record PropertyOutlook(Long propertyId,String title,String city,String listingStatus,boolean occupied,
                                String tenantName,String tenantEmail,BigDecimal monthlyRent,BigDecimal collectedThisMonth,
                                BigDecimal rentOutstanding,BigDecimal billsOutstanding,LocalDate nextDueDate,
                                String occupancyStatus,LocalDate upcomingStartDate,BigDecimal upcomingRent){}
 public record OwnerDashboard(boolean premium,BigDecimal premiumPricePerMonth,BigDecimal commissionPercent,
                              BigDecimal freeCommissionPercent,BigDecimal premiumCommissionPercent,Totals totals,
                              List<PropertyOutlook> outlook,String upsell,
                              BigDecimal stayCommissionPercent,BigDecimal stayGross,BigDecimal stayCommission,
                              BigDecimal stayPayoutPending,int confirmedStays,List<MonthPoint> analytics){}
 public record MonthPoint(String month,BigDecimal rent,BigDecimal stays){}
 public record TenantTotals(int activeRentals,BigDecimal monthlyRent,BigDecimal depositHeld,BigDecimal rentDue,
                            BigDecimal rentOverdue,BigDecimal billsDue,BigDecimal billsOverdue,LocalDate nextRentDue,
                            int openInvoices,int openBills){}
 public record TenantDashboard(TenantTotals totals,List<AgreementService.View> agreements,
                               List<BillingService.InvoiceView> invoices,List<BillingService.BillView> bills){}

 @Transactional public OwnerDashboard owner(AppUser owner){
  if(owner.role!=AppUser.Role.OWNER)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Owner account required");
  billing.ensureInvoicesForOwner(owner.id);
  List<Property> props=properties.findByOwnerIdOrderByIdDesc(owner.id);
  List<Agreement> ags=agreements.findByOwnerIdOrderByIdDesc(owner.id);
  List<RentInvoice> invs=invoices.findByOwnerIdOrderByDueDateDesc(owner.id);
  List<UtilityBill> bs=bills.findByOwnerIdOrderByDueDateDesc(owner.id);
  List<Payment> ps=payments.findByPayeeIdOrderByPaidAtDesc(owner.id);
  LocalDate today=LocalDate.now();YearMonth month=YearMonth.from(today);

  List<Agreement> active=ags.stream().filter(a->a.status==Agreement.Status.ACTIVE&&!a.startDate.isAfter(today)&&(a.endDate==null||!a.endDate.isBefore(today))).toList();
  BigDecimal rentRoll=active.stream().map(a->a.rentAmount).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal collected=ps.stream().filter(p->p.paymentType==Payment.Type.RENT&&inMonth(p.paidAt,month)).map(p->p.amount).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal billsCollected=ps.stream().filter(p->p.paymentType==Payment.Type.BILL&&inMonth(p.paidAt,month)).map(p->p.amount).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal rentOutstanding=invs.stream().filter(this::openInvoice).map(i->balance(i)).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal rentOverdue=invs.stream().filter(this::openInvoice).filter(i->i.dueDate.isBefore(today)).map(this::balance).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal billsOutstanding=bs.stream().filter(b->b.status==UtilityBill.Status.UNPAID).map(b->b.amount).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal deposit=depositHeld("owner_id",owner.id);
  BigDecimal commission=ags.stream().filter(a->a.status==Agreement.Status.ACTIVE&&a.commissionStatus==Agreement.CommissionStatus.PENDING).map(a->a.commissionAmount).reduce(BigDecimal.ZERO,BigDecimal::add);
  Set<Long> occupied=new HashSet<>();active.forEach(a->occupied.add(a.property.id));
  // "2/5 occupied" counts homes for rent only; sale listings have nothing to occupy.
  int rentals=(int)props.stream().filter(p->p.category==Property.Category.RENT||occupied.contains(p.id)).count();
  Totals totals=new Totals(rentals,occupied.size(),active.size(),money(rentRoll),money(collected),money(rentOutstanding),
    money(rentOverdue),money(billsCollected),money(billsOutstanding),money(deposit),money(commission));

  boolean premium=pricing.isPremium(owner.id);
  List<PropertyOutlook> outlook=premium?props.stream().map(p->outlook(p,ags,invs,bs,ps,today,month)).toList():List.of();
  String upsell=premium?null:"Upgrade to Premium to unlock per-property collection, dues, occupancy and next-due outlook.";
  java.util.Map<String,Object> stay=jdbc.queryForMap("select coalesce(sum(total),0) gross, coalesce(sum(commission_amount),0) commission, coalesce(sum(case when payout_status='PENDING' then owner_payout else 0 end),0) payout, count(*) stays from short_stay_bookings where owner_id=? and status='CONFIRMED'",owner.id);
  return new OwnerDashboard(premium,pricing.premiumPrice(),pricing.commissionPercent(owner.id),pricing.freeCommissionPercent(),
    pricing.premiumCommissionPercent(),totals,outlook,upsell,pricing.stayCommissionPercent(owner.id),
    money((BigDecimal)stay.get("gross")),money((BigDecimal)stay.get("commission")),
    money((BigDecimal)stay.get("payout")),((Number)stay.get("stays")).intValue(),
    premium?analytics(owner,ps):List.of());
 }

 /** Deposits recorded as received and not yet settled (the Deposits page), not the amounts agreed on paper. */
 private BigDecimal depositHeld(String partyColumn,Long userId){
  return jdbc.queryForObject("select coalesce(sum(d.received_amount),0) from deposit_accounts d join agreements a on a.id=d.agreement_id "
    +"where a."+partyColumn+"=? and d.status<>'SETTLED'",BigDecimal.class,userId);
 }

 @Transactional public TenantDashboard tenant(AppUser user){
  List<AgreementService.View> ags=agreementService.mine(user);
  List<BillingService.InvoiceView> invs=billing.listInvoices(user);
  List<BillingService.BillView> bs=billing.listBills(user);
  LocalDate today=LocalDate.now();
  List<AgreementService.View> active=ags.stream().filter(a->"ACTIVE".equals(a.status())&&!a.startDate().isAfter(today)&&(a.endDate()==null||!a.endDate().isBefore(today))).toList();
  BigDecimal rent=active.stream().map(AgreementService.View::rentAmount).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal deposit=depositHeld("tenant_id",user.id);
  BigDecimal rentDue=invs.stream().filter(i->i.balance().signum()>0&&!"VOID".equals(i.status())).map(BillingService.InvoiceView::balance).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal rentOverdue=invs.stream().filter(i->i.balance().signum()>0&&!"VOID".equals(i.status())&&i.dueDate().isBefore(today)).map(BillingService.InvoiceView::balance).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal billsDue=bs.stream().filter(b->"UNPAID".equals(b.status())).map(BillingService.BillView::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal billsOverdue=bs.stream().filter(b->"UNPAID".equals(b.status())&&b.dueDate().isBefore(today)).map(BillingService.BillView::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
  LocalDate next=invs.stream().filter(i->i.balance().signum()>0&&!"VOID".equals(i.status())).map(BillingService.InvoiceView::dueDate)
    .filter(d->!d.isBefore(today)).min(LocalDate::compareTo).orElse(null);
  int openInvoices=(int)invs.stream().filter(i->i.balance().signum()>0&&!"VOID".equals(i.status())).count();
  int openBills=(int)bs.stream().filter(b->"UNPAID".equals(b.status())).count();
  TenantTotals totals=new TenantTotals(active.size(),money(rent),money(deposit),money(rentDue),money(rentOverdue),
    money(billsDue),money(billsOverdue),next,openInvoices,openBills);
  return new TenantDashboard(totals,ags,invs,bs);
 }

 private PropertyOutlook outlook(Property p,List<Agreement> ags,List<RentInvoice> invs,List<UtilityBill> bs,List<Payment> ps,
                                 LocalDate today,YearMonth month){
  Agreement active=ags.stream().filter(a->a.property.id.equals(p.id)&&a.status==Agreement.Status.ACTIVE&&!a.startDate.isAfter(today)&&(a.endDate==null||!a.endDate.isBefore(today))).findFirst().orElse(null);
  Agreement upcoming=ags.stream().filter(a->a.property.id.equals(p.id)&&a.status==Agreement.Status.ACTIVE&&a.startDate.isAfter(today)).min(java.util.Comparator.comparing(a->a.startDate)).orElse(null);
  Agreement displayed=active!=null?active:upcoming;
  BigDecimal collected=ps.stream().filter(x->x.paymentType==Payment.Type.RENT&&x.invoice!=null&&x.invoice.agreement.property.id.equals(p.id)&&inMonth(x.paidAt,month))
    .map(x->x.amount).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal rentOutstanding=invs.stream().filter(i->i.agreement.property.id.equals(p.id)&&openInvoice(i)).map(this::balance).reduce(BigDecimal.ZERO,BigDecimal::add);
  BigDecimal billsOutstanding=bs.stream().filter(b->b.property.id.equals(p.id)&&b.status==UtilityBill.Status.UNPAID).map(b->b.amount).reduce(BigDecimal.ZERO,BigDecimal::add);
  LocalDate next=invs.stream().filter(i->i.agreement.property.id.equals(p.id)&&openInvoice(i)).map(i->i.dueDate)
    .filter(d->!d.isBefore(today)).min(LocalDate::compareTo).orElse(null);
  return new PropertyOutlook(p.id,p.title,p.city,p.status.name(),active!=null,displayed==null?null:displayed.tenant.name,
    displayed==null?null:displayed.tenant.email,active==null?BigDecimal.ZERO.setScale(2):active.rentAmount,money(collected),
    money(rentOutstanding),money(billsOutstanding),next,occupancyStatus(p.category,active!=null,upcoming!=null),
    upcoming==null?null:upcoming.startDate,upcoming==null?null:upcoming.rentAmount);
 }

 /** A listing for sale is never "vacant": it has no tenancy to fill (unless one is still running on it). */
 static String occupancyStatus(Property.Category category,boolean active,boolean upcoming){
  if(active)return "OCCUPIED";
  if(upcoming)return "SCHEDULED";
  return category==Property.Category.SALE?"FOR_SALE":"VACANT";
 }

 private boolean openInvoice(RentInvoice i){return i.status!=RentInvoice.Status.VOID&&i.status!=RentInvoice.Status.PAID&&balance(i).signum()>0;}
 private BigDecimal balance(RentInvoice i){return money(i.amount.subtract(i.amountPaid));}
 private boolean inMonth(Instant instant,YearMonth month){return instant!=null&&YearMonth.from(instant.atZone(ZoneId.systemDefault()).toLocalDate()).equals(month);}
 private List<MonthPoint> analytics(AppUser owner,List<Payment> ps){
  java.util.Map<String,BigDecimal> stays=new java.util.HashMap<>();
  jdbc.query("select to_char(date_trunc('month',check_in),'YYYY-MM') ym,coalesce(sum(total),0) total from short_stay_bookings where owner_id=? and status='CONFIRMED' group by 1",
    (java.sql.ResultSet rs)->{stays.put(rs.getString("ym"),rs.getBigDecimal("total"));},owner.id);
  List<MonthPoint> points=new java.util.ArrayList<>();
  for(int i=5;i>=0;i--){
   YearMonth m=YearMonth.now().minusMonths(i);
   BigDecimal rent=ps.stream().filter(p->p.paymentType==Payment.Type.RENT&&inMonth(p.paidAt,m)).map(p->p.amount).reduce(BigDecimal.ZERO,BigDecimal::add);
   points.add(new MonthPoint(m.toString(),money(rent),money(stays.getOrDefault(m.toString(),BigDecimal.ZERO))));
  }
  return points;
 }
 private BigDecimal money(BigDecimal value){return value.setScale(2,RoundingMode.HALF_UP);}
}
