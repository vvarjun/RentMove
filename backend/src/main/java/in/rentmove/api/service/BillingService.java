package in.rentmove.api.service;
import in.rentmove.api.model.*;
import in.rentmove.api.repo.*;
import jakarta.validation.constraints.*;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal; import java.math.RoundingMode;
import java.time.Instant; import java.time.LocalDate; import java.time.YearMonth; import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList; import java.util.List; import java.util.UUID;

@Service public class BillingService {
 private static final DateTimeFormatter INVOICE_MONTH=DateTimeFormatter.ofPattern("yyyyMM");
 private final AgreementRepository agreements;
 private final RentInvoiceRepository invoices;
 private final UtilityBillRepository bills;
 private final PaymentRepository payments;
 private final DebitMandateRepository mandates;
 private final EntityManager entityManager; private final JdbcTemplate jdbc;
 public BillingService(AgreementRepository agreements,RentInvoiceRepository invoices,UtilityBillRepository bills,PaymentRepository payments,DebitMandateRepository mandates,EntityManager entityManager,JdbcTemplate jdbc){
  this.agreements=agreements;this.invoices=invoices;this.bills=bills;this.payments=payments;this.mandates=mandates;this.entityManager=entityManager;this.jdbc=jdbc;
 }

 public record InvoiceView(Long id,String invoiceNumber,Long agreementId,Long propertyId,String propertyTitle,String tenantName,
                           String tenantEmail,String ownerName,LocalDate periodStart,LocalDate periodEnd,LocalDate dueDate,
                           BigDecimal amount,BigDecimal amountPaid,BigDecimal balance,String status,boolean overdue,
                           Instant paidAt,Instant createdAt,Instant lastReminderAt,boolean remindersEnabled,
                           BigDecimal lateFee,LocalDate lateFeeAppliedOn){}
 public record BillView(Long id,Long agreementId,Long propertyId,String propertyTitle,String billType,String provider,
                        String billNumber,LocalDate periodStart,LocalDate periodEnd,LocalDate dueDate,BigDecimal amount,
                        String status,boolean overdue,String tenantName,String tenantEmail,String ownerName,String note,
                        Instant paidAt,Instant createdAt){}
 public record PaymentView(Long id,String type,Long invoiceId,String invoiceNumber,Long billId,String billType,
                           Long agreementId,String propertyTitle,Long subscriptionId,String payerName,String payeeName,
                           BigDecimal amount,String method,String reference,String status,Instant paidAt,String note,String direction){}
 public record PayRequest(BigDecimal amount,Payment.Method method,String reference,@Size(max=500) String note,
                          String providerOrderId,String providerPaymentId,Long intentId){
  public PayRequest(BigDecimal amount,Payment.Method method,String reference,String note){this(amount,method,reference,note,null,null,null);}
 }
 public record NewBill(@NotNull Long agreementId,@NotNull UtilityBill.BillType billType,String provider,@Size(max=80) String billNumber,
                       @NotNull LocalDate periodStart,@NotNull LocalDate periodEnd,@NotNull LocalDate dueDate,
                       @NotNull @DecimalMin("1") BigDecimal amount,@Size(max=1000) String note){}
 public record AutoDebitAttempt(String kind,Long id,String label,BigDecimal amount,String status,String message){}
 public record AutoDebitResult(int paid,BigDecimal total,List<AutoDebitAttempt> attempts){}

 /** Rent for the days from {@code start} to {@code end} (inclusive) of the month beginning on {@code start}. */
 public static BigDecimal proratedRent(BigDecimal rent,LocalDate start,LocalDate end){
  LocalDate fullEnd=start.plusMonths(1).minusDays(1);
  if(!end.isBefore(fullEnd))return money(rent);
  long days=ChronoUnit.DAYS.between(start,end)+1,fullDays=ChronoUnit.DAYS.between(start,fullEnd)+1;
  return money(rent.multiply(BigDecimal.valueOf(days)).divide(BigDecimal.valueOf(fullDays),4,RoundingMode.HALF_UP));
 }

 @Transactional public void generateInvoices(Agreement agreement,LocalDate through){
  if(agreement.status!=Agreement.Status.ACTIVE||agreement.startDate==null)return;
  LocalDate cursor=agreement.startDate;
  for(int i=0;i<240&&!cursor.isAfter(through);i++){
   if(agreement.endDate!=null&&cursor.isAfter(agreement.endDate))break;
   if(!invoices.existsByAgreementIdAndPeriodStart(agreement.id,cursor)){
    LocalDate fullEnd=cursor.plusMonths(1).minusDays(1);
    LocalDate periodEnd=fullEnd;
    if(agreement.endDate!=null&&periodEnd.isAfter(agreement.endDate))periodEnd=agreement.endDate;
    BigDecimal amount=agreement.rentAmount;
    if(periodEnd.isBefore(fullEnd)){
     long days=ChronoUnit.DAYS.between(cursor,periodEnd)+1;
     long fullDays=ChronoUnit.DAYS.between(cursor,fullEnd)+1;
     amount=money(agreement.rentAmount.multiply(BigDecimal.valueOf(days)).divide(BigDecimal.valueOf(fullDays),4,RoundingMode.HALF_UP));
    }
    LocalDate due=cursor.withDayOfMonth(Math.min(agreement.billingDay,YearMonth.from(cursor).lengthOfMonth()));
    if(due.isBefore(cursor)){
     LocalDate next=cursor.plusMonths(1);
     due=next.withDayOfMonth(Math.min(agreement.billingDay,YearMonth.from(next).lengthOfMonth()));
    }
    RentInvoice inv=new RentInvoice();
    inv.agreement=agreement;inv.owner=agreement.owner;inv.tenant=agreement.tenant;
    inv.invoiceNumber="RM-R-"+agreement.id+"-"+cursor.format(INVOICE_MONTH);
    inv.periodStart=cursor;inv.periodEnd=periodEnd;inv.dueDate=due;inv.amount=amount;
    inv.amountPaid=BigDecimal.ZERO;inv.status=RentInvoice.Status.ISSUED;
    invoices.save(inv);
   }
   cursor=cursor.plusMonths(1);
  }
 }

 @Transactional public void ensureInvoicesForOwner(Long ownerId){
  agreements.findByStatusAndOwnerId(Agreement.Status.ACTIVE,ownerId).forEach(a->generateInvoices(a,LocalDate.now().plusMonths(1)));
 }
 @Transactional public void ensureInvoicesForTenant(Long tenantId){
  agreements.findByStatusAndTenantId(Agreement.Status.ACTIVE,tenantId).forEach(a->generateInvoices(a,LocalDate.now().plusMonths(1)));
 }

 @Transactional public List<InvoiceView> listInvoices(AppUser user){
  if(user.role==AppUser.Role.OWNER)ensureInvoicesForOwner(user.id);else ensureInvoicesForTenant(user.id);
  List<RentInvoice> list=user.role==AppUser.Role.OWNER
    ?invoices.findByOwnerIdOrderByDueDateDesc(user.id)
    :invoices.findByTenantIdOrderByDueDateDesc(user.id);
  return list.stream().map(this::invoiceView).toList();
 }

 @Transactional public InvoiceView payInvoice(Long id,AppUser actor,PayRequest request){
  RentInvoice inv=invoices.findLockedById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Invoice not found"));
  boolean tenant=inv.tenant.id.equals(actor.id);boolean owner=inv.owner.id.equals(actor.id);
  if(!tenant&&!owner)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You are not part of this agreement");
  return invoiceView(settleInvoice(inv,actor,request,null,null));
 }

 private RentInvoice settleInvoice(RentInvoice inv,AppUser actor,PayRequest request,Payment.Method forcedMethod,String autoNote){
  if(inv.status==RentInvoice.Status.VOID)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invoice is void");
  BigDecimal balance=money(inv.amount.subtract(inv.amountPaid));
  if(balance.signum()<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invoice is already paid");
  BigDecimal amount=request.amount()==null?balance:money(request.amount());
  if(amount.signum()<=0||amount.compareTo(balance)>0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Payment must be between 0 and the outstanding balance");
  Payment.Method method=forcedMethod!=null?forcedMethod:(request.method()==null?Payment.Method.MOCK:request.method());
  Instant now=Instant.now();
  Payment p=new Payment();p.paymentType=Payment.Type.RENT;p.invoice=inv;p.agreement=inv.agreement;
  p.payer=inv.tenant;p.payee=inv.owner;p.amount=amount;p.method=method;
  p.reference=reference(request.reference(),"RENT-"+inv.invoiceNumber);p.status=Payment.Status.SUCCESS;
  p.paidAt=now;p.recordedBy=actor;p.note=autoNote!=null?autoNote:request.note();
  p.providerOrderId=request.providerOrderId();p.providerPaymentId=request.providerPaymentId();
  p.intentId=request.intentId();
  String rentKey=request.intentId()!=null?"pi-"+request.intentId()
    :"rent:"+inv.id+":"+amount+":"+inv.tenant.id+":"+java.time.LocalDate.now();
  if(!insertPayment(p,rentKey))return inv;
  inv.amountPaid=money(inv.amountPaid.add(amount));
  if(inv.amountPaid.compareTo(inv.amount)>=0){inv.status=RentInvoice.Status.PAID;inv.paidAt=now;}
  else inv.status=RentInvoice.Status.PARTIALLY_PAID;
  return invoices.save(inv);
 }

 @Transactional public List<BillView> listBills(AppUser user){
  List<UtilityBill> list=user.role==AppUser.Role.OWNER
    ?bills.findByOwnerIdOrderByDueDateDesc(user.id)
    :bills.findByTenantIdOrderByDueDateDesc(user.id);
  return list.stream().map(this::billView).toList();
 }

 @Transactional public BillView createBill(AppUser owner,NewBill request){
  if(owner.role!=AppUser.Role.OWNER)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Owner account required");
  Agreement agreement=agreements.findById(request.agreementId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Agreement not found"));
  if(!agreement.owner.id.equals(owner.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This agreement belongs to another owner");
  if(agreement.status!=Agreement.Status.ACTIVE)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Utility bills can only be raised on an active agreement");
  if(!request.periodEnd().isAfter(request.periodStart()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Billing period end must be after the start");
  if(request.dueDate().isBefore(request.periodStart()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Due date cannot be before the billing period");
  UtilityBill bill=new UtilityBill();
  bill.agreement=agreement;bill.property=agreement.property;bill.owner=agreement.owner;bill.tenant=agreement.tenant;
  bill.billType=request.billType();bill.provider=request.provider();bill.billNumber=request.billNumber();
  bill.periodStart=request.periodStart();bill.periodEnd=request.periodEnd();bill.dueDate=request.dueDate();
  bill.amount=money(request.amount());bill.status=UtilityBill.Status.UNPAID;bill.note=request.note();
  return billView(bills.saveAndFlush(bill));
 }

 @Transactional public BillView payBill(Long id,AppUser actor,PayRequest request){
  UtilityBill bill=bills.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Bill not found"));
  lockBill(bill);
  boolean tenant=bill.tenant.id.equals(actor.id);boolean owner=bill.owner.id.equals(actor.id);
  if(!tenant&&!owner)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You are not part of this agreement");
  return billView(settleBill(bill,actor,request,null,null));
 }

 private UtilityBill settleBill(UtilityBill bill,AppUser actor,PayRequest request,Payment.Method forcedMethod,String autoNote){
  if(bill.status==UtilityBill.Status.VOID)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Bill is void");
  if(bill.status==UtilityBill.Status.PAID)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Bill is already paid");
  Payment.Method method=forcedMethod!=null?forcedMethod:(request.method()==null?Payment.Method.MOCK:request.method());
  Instant now=Instant.now();
  Payment p=new Payment();p.paymentType=Payment.Type.BILL;p.bill=bill;p.agreement=bill.agreement;
  p.payer=bill.tenant;p.payee=bill.owner;p.amount=bill.amount;p.method=method;
  p.reference=reference(request.reference(),"BILL-"+bill.id);p.status=Payment.Status.SUCCESS;
  p.paidAt=now;p.recordedBy=actor;p.note=autoNote!=null?autoNote:request.note();
  if(!insertPayment(p,"bill:"+bill.id))return bill;
  bill.status=UtilityBill.Status.PAID;bill.paidAt=now;
  return bills.save(bill);
 }

 @Transactional public BillView voidBill(Long id,AppUser owner){
  UtilityBill bill=bills.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Bill not found"));
  lockBill(bill);
  if(!bill.owner.id.equals(owner.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This bill belongs to another owner");
  if(bill.status==UtilityBill.Status.PAID)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A paid bill cannot be voided");
  bill.status=UtilityBill.Status.VOID;bills.save(bill);
  return billView(bill);
 }

 @Transactional public List<PaymentView> listPayments(AppUser user){
  return payments.findForUser(user.id).stream().map(p->paymentView(p,user)).toList();
 }

 @Transactional public AutoDebitResult runAutoDebit(AppUser tenant){
  List<DebitMandate> active=mandates.findByTenantIdAndStatus(tenant.id,DebitMandate.Status.ACTIVE);
  List<AutoDebitAttempt> attempts=new ArrayList<>();
  BigDecimal total=BigDecimal.ZERO;int paid=0;
  for(DebitMandate mandate:active){
   Agreement agreement=mandate.agreement;
   if(agreement.status!=Agreement.Status.ACTIVE)continue;
   generateInvoices(agreement,LocalDate.now());
    for(RentInvoice inv:invoices.findByAgreementIdOrderByPeriodStartAsc(agreement.id)){
     entityManager.createNativeQuery("select id from rent_invoices where id = :id for update").setParameter("id",inv.id).getSingleResult();
     entityManager.refresh(inv);
     BigDecimal balance=money(inv.amount.subtract(inv.amountPaid));
    if(inv.status==RentInvoice.Status.VOID||balance.signum()<=0)continue;
    if(inv.dueDate.isAfter(LocalDate.now()))continue;
    if(mandate.maxAmount!=null&&balance.compareTo(mandate.maxAmount)>0){
     attempts.add(new AutoDebitAttempt("RENT",inv.id,inv.invoiceNumber,balance,"SKIPPED","Exceeds the mandate limit of ₹"+mandate.maxAmount));
     continue;
    }
    settleInvoice(inv,tenant,new PayRequest(balance,Payment.Method.AUTO_DEBIT,null,null),Payment.Method.AUTO_DEBIT,"Auto-debit via "+mandate.method);
    attempts.add(new AutoDebitAttempt("RENT",inv.id,inv.invoiceNumber,balance,"PAID","Auto-debit successful"));paid++;total=total.add(balance);
   }
    for(UtilityBill bill:bills.findByAgreementIdOrderByDueDateDesc(agreement.id)){
     lockBill(bill);
     if(bill.status!=UtilityBill.Status.UNPAID||bill.dueDate.isAfter(LocalDate.now()))continue;
    if(mandate.maxAmount!=null&&bill.amount.compareTo(mandate.maxAmount)>0){
     attempts.add(new AutoDebitAttempt("BILL",bill.id,bill.billType+" bill",bill.amount,"SKIPPED","Exceeds the mandate limit of ₹"+mandate.maxAmount));
     continue;
    }
    settleBill(bill,tenant,new PayRequest(bill.amount,Payment.Method.AUTO_DEBIT,null,null),Payment.Method.AUTO_DEBIT,"Auto-debit via "+mandate.method);
    attempts.add(new AutoDebitAttempt("BILL",bill.id,bill.billType+" bill",bill.amount,"PAID","Auto-debit successful"));paid++;total=total.add(bill.amount);
   }
  }
  return new AutoDebitResult(paid,money(total),attempts);
 }

 @Transactional public void settleCommission(Agreement agreement,AppUser owner){
  entityManager.createNativeQuery("select id from agreements where id = :id for update").setParameter("id",agreement.id).getSingleResult();
  entityManager.refresh(agreement);
  if(!agreement.owner.id.equals(owner.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This agreement belongs to another owner");
  if(agreement.status!=Agreement.Status.ACTIVE)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Commission is due only on active agreements");
  if(agreement.commissionStatus!=Agreement.CommissionStatus.PENDING)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Commission is not pending");
  Payment p=new Payment();p.paymentType=Payment.Type.COMMISSION;p.agreement=agreement;p.payer=owner;
  p.amount=agreement.commissionAmount;p.method=Payment.Method.MOCK;p.reference=reference(null,"COMM-"+agreement.id);
  p.status=Payment.Status.SUCCESS;p.paidAt=Instant.now();p.recordedBy=owner;
  p.note="Platform commission ("+agreement.commissionPercent+"%) for agreement #"+agreement.id+" (mock payment)";
  if(!insertPayment(p,"comm:"+agreement.id))return;
  agreement.commissionStatus=Agreement.CommissionStatus.PAID;agreements.save(agreement);
 }

 public InvoiceView invoiceView(RentInvoice inv){
  BigDecimal balance=money(inv.amount.subtract(inv.amountPaid));
  boolean overdue=balance.signum()>0&&inv.dueDate.isBefore(LocalDate.now());
  String state=inv.status==RentInvoice.Status.VOID?"VOID":balance.signum()<=0?"PAID":overdue?"OVERDUE":inv.amountPaid.signum()>0?"PARTIALLY_PAID":"ISSUED";
  return new InvoiceView(inv.id,inv.invoiceNumber,inv.agreement.id,inv.agreement.property.id,inv.agreement.property.title,
    inv.tenant.name,inv.tenant.email,inv.owner.name,inv.periodStart,inv.periodEnd,inv.dueDate,inv.amount,inv.amountPaid,
    balance,state,overdue,inv.paidAt,inv.createdAt,inv.lastReminderAt,inv.agreement.rentRemindersEnabled,
    inv.lateFee,inv.lateFeeAppliedOn);
 }

 private BillView billView(UtilityBill bill){
  boolean overdue=bill.status==UtilityBill.Status.UNPAID&&bill.dueDate.isBefore(LocalDate.now());
  return new BillView(bill.id,bill.agreement.id,bill.property.id,bill.property.title,bill.billType.name(),bill.provider,
    bill.billNumber,bill.periodStart,bill.periodEnd,bill.dueDate,bill.amount,bill.status.name(),overdue,bill.tenant.name,
    bill.tenant.email,bill.owner.name,bill.note,bill.paidAt,bill.createdAt);
 }

 private PaymentView paymentView(Payment p,AppUser user){
  RentInvoice inv=p.invoice;UtilityBill bill=p.bill;Agreement agreement=p.agreement;
  String property=inv!=null?inv.agreement.property.title:bill!=null?bill.property.title:agreement!=null?agreement.property.title:p.subscription!=null?"Premium subscription":"RentMove platform";
  String direction=p.payer.id.equals(user.id)?"OUT":"IN";
  return new PaymentView(p.id,p.paymentType.name(),inv==null?null:inv.id,inv==null?null:inv.invoiceNumber,
    bill==null?null:bill.id,bill==null?null:bill.billType.name(),agreement==null?null:agreement.id,property,
    p.subscription==null?null:p.subscription.id,p.payer.name,p.payee==null?null:p.payee.name,p.amount,
    p.method.name(),p.reference,p.status.name(),p.paidAt,p.note,direction);
 }

 private void lockBill(UtilityBill bill){
  entityManager.createNativeQuery("select id from utility_bills where id = :id for update").setParameter("id",bill.id).getSingleResult();
  entityManager.refresh(bill);
 }
 /** Durable idempotency: a duplicate concurrent settlement inserts no second ledger row. */
 private boolean insertPayment(Payment p,String key){
  p.idempotencyKey=key;
  Long id=jdbc.queryForObject("insert into payments(payment_type,invoice_id,bill_id,agreement_id,subscription_id,payer_id,payee_id,amount,method,reference,status,paid_at,recorded_by,note,provider_order_id,provider_payment_id,intent_id,idempotency_key) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) on conflict (idempotency_key) do nothing returning id",Long.class,
   p.paymentType.name(),p.invoice==null?null:p.invoice.id,p.bill==null?null:p.bill.id,p.agreement==null?null:p.agreement.id,
   p.subscription==null?null:p.subscription.id,p.payer.id,p.payee==null?null:p.payee.id,p.amount,p.method.name(),
   p.reference,p.status.name(),java.sql.Timestamp.from(p.paidAt),p.recordedBy==null?null:p.recordedBy.id,p.note,
   p.providerOrderId,p.providerPaymentId,p.intentId,key);
  return id!=null;
 }
 private String reference(String provided,String prefix){return provided==null||provided.isBlank()?prefix+"-"+UUID.randomUUID().toString().substring(0,6).toUpperCase():provided.trim();}
 private static BigDecimal money(BigDecimal value){return value.setScale(2,RoundingMode.HALF_UP);}
}
