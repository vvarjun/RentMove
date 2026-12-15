package in.rentmove.api.model;
import jakarta.persistence.*;
import java.math.BigDecimal; import java.time.Instant; import java.time.LocalDate;
@Entity @Table(name="agreements") public class Agreement {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="property_id",nullable=false) public Property property;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="owner_id",nullable=false) public AppUser owner;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="tenant_id",nullable=false) public AppUser tenant;
 @Enumerated(EnumType.STRING) public Status status=Status.DRAFT;
 @Enumerated(EnumType.STRING) @Column(name="term_type") public TermType termType=TermType.LONG_TERM;
 @Column(name="rent_amount") public BigDecimal rentAmount;
 @Column(name="deposit_amount") public BigDecimal depositAmount=BigDecimal.ZERO;
 @Column(name="billing_day") public int billingDay=1;
 @Column(name="start_date") public LocalDate startDate;
 @Column(name="end_date") public LocalDate endDate;
 @Column(name="commission_percent") public BigDecimal commissionPercent=BigDecimal.ZERO;
 @Column(name="commission_amount") public BigDecimal commissionAmount=BigDecimal.ZERO;
 @Enumerated(EnumType.STRING) @Column(name="commission_status") public CommissionStatus commissionStatus=CommissionStatus.PENDING;
 @Column(name="auto_debit_enabled") public boolean autoDebitEnabled;
 @Column(name="rent_reminders_enabled") public boolean rentRemindersEnabled=true;
 @Column(columnDefinition="text") public String notes;
 @Column(name="owner_terms_snapshot",length=2000) public String ownerTermsSnapshot;
 @Column(name="tenant_requests",length=2000) public String tenantRequests;
 @Column(name="tenant_terms_accepted_at") public Instant tenantTermsAcceptedAt;
 @Column(name="created_at",insertable=false,updatable=false) public Instant createdAt;
 @Column(name="signed_at") public Instant signedAt;
 @Column(name="terminated_at") public Instant terminatedAt;
 @Column(name="signature_mode") public String signatureMode="MANUAL_UPLOAD";
 @Column(name="verification_code") public String verificationCode;
 @Enumerated(EnumType.STRING) @Column(name="late_fee_type") public LateFeeType lateFeeType=LateFeeType.NONE;
 @Column(name="late_fee_value") public BigDecimal lateFeeValue=BigDecimal.ZERO;
 @Column(name="late_fee_grace_days") public int lateFeeGraceDays=5;
 @Column(name="notice_days") public int noticeDays=30;
 @Column(name="notice_given_at") public Instant noticeGivenAt;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="notice_given_by") public AppUser noticeGivenBy;
 @Column(name="notice_reason") public String noticeReason;
 @Column(name="move_out_date") public LocalDate moveOutDate;
 @Column(name="original_end_date") public LocalDate originalEndDate;
 public enum LateFeeType { NONE,FLAT,PERCENT }
 public enum Status { DRAFT,PENDING_TENANT,PENDING_OWNER,ACTIVE,TERMINATED,CANCELLED }
 public enum TermType { SHORT_TERM,LONG_TERM }
 public enum CommissionStatus { PENDING,PAID,WAIVED }
}
