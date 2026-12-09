package in.rentmove.api.model;
import jakarta.persistence.*;
import java.math.BigDecimal; import java.time.Instant;
@Entity @Table(name="payments") public class Payment {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @Enumerated(EnumType.STRING) @Column(name="payment_type") public Type paymentType;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="invoice_id") public RentInvoice invoice;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="bill_id") public UtilityBill bill;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="agreement_id") public Agreement agreement;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="subscription_id") public Subscription subscription;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="payer_id",nullable=false) public AppUser payer;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="payee_id") public AppUser payee;
 public BigDecimal amount;
 @Enumerated(EnumType.STRING) public Method method;
 public String reference;
 @Enumerated(EnumType.STRING) public Status status=Status.SUCCESS;
 @Column(name="paid_at") public Instant paidAt=Instant.now();
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="recorded_by") public AppUser recordedBy;
 public String note;
 @Column(name="provider_order_id") public String providerOrderId;
 @Column(name="provider_payment_id") public String providerPaymentId;
 @Column(name="intent_id") public Long intentId;
 @Column(name="idempotency_key") public String idempotencyKey;
 public enum Type { RENT,BILL,DEPOSIT,COMMISSION,SUBSCRIPTION }
 public enum Method { UPI,CARD,NETBANKING,BANK_TRANSFER,CASH,AUTO_DEBIT,MOCK }
 public enum Status { SUCCESS,PENDING,FAILED }
}
