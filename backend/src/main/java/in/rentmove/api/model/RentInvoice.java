package in.rentmove.api.model;
import jakarta.persistence.*;
import java.math.BigDecimal; import java.time.Instant; import java.time.LocalDate;
@Entity @Table(name="rent_invoices") public class RentInvoice {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="agreement_id",nullable=false) public Agreement agreement;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="owner_id",nullable=false) public AppUser owner;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="tenant_id",nullable=false) public AppUser tenant;
 @Column(name="invoice_number") public String invoiceNumber;
 @Column(name="period_start") public LocalDate periodStart;
 @Column(name="period_end") public LocalDate periodEnd;
 @Column(name="due_date") public LocalDate dueDate;
 public BigDecimal amount;
 @Column(name="amount_paid") public BigDecimal amountPaid=BigDecimal.ZERO;
 @Enumerated(EnumType.STRING) public Status status=Status.ISSUED;
 @Column(name="paid_at") public Instant paidAt;
 /** Included in {@link #amount}; recorded separately so it can be shown and reversed. */
 @Column(name="late_fee") public BigDecimal lateFee=BigDecimal.ZERO;
 @Column(name="late_fee_applied_on") public LocalDate lateFeeAppliedOn;
 @Column(name="last_reminder_at") public Instant lastReminderAt;
 @Column(name="created_at",insertable=false,updatable=false) public Instant createdAt;
 public enum Status { ISSUED,PARTIALLY_PAID,PAID,OVERDUE,VOID }
}
