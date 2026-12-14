package in.rentmove.api.model;
import jakarta.persistence.*;
import java.math.BigDecimal; import java.time.Instant; import java.time.LocalDate;
import java.util.ArrayList; import java.util.List;

/** The security deposit for one agreement (primary key = agreement id). */
@Entity @Table(name="deposit_accounts") public class DepositAccount {
 @Id @Column(name="agreement_id") public Long agreementId;
 @OneToOne(fetch=FetchType.EAGER) @MapsId @JoinColumn(name="agreement_id") public Agreement agreement;
 @Column(name="agreed_amount") public BigDecimal agreedAmount=BigDecimal.ZERO;
 @Column(name="received_amount") public BigDecimal receivedAmount=BigDecimal.ZERO;
 @Column(name="received_on") public LocalDate receivedOn;
 @Enumerated(EnumType.STRING) public Status status=Status.AWAITING;
 @Column(name="proposed_at") public Instant proposedAt;
 @Column(name="proposed_refund") public BigDecimal proposedRefund;
 @Column(name="tenant_note") public String tenantNote;
 @Column(name="tenant_responded_at") public Instant tenantRespondedAt;
 @Column(name="refunded_amount") public BigDecimal refundedAmount;
 @Column(name="refunded_on") public LocalDate refundedOn;
 @Column(name="refund_method") public String refundMethod;
 @Column(name="refund_reference") public String refundReference;
 @Column(name="created_at",insertable=false,updatable=false) public Instant createdAt;
 @Column(name="updated_at") public Instant updatedAt=Instant.now();
 @OneToMany(mappedBy="account",fetch=FetchType.EAGER,cascade=CascadeType.ALL,orphanRemoval=true) @OrderBy("id")
 public List<DepositDeduction> deductions=new ArrayList<>();
 public enum Status { AWAITING,HELD,SETTLEMENT_PROPOSED,ACCEPTED,DISPUTED,SETTLED }
}
