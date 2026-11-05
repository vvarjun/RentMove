package in.rentmove.api.model;
import jakarta.persistence.*;
import java.math.BigDecimal; import java.time.Instant; import java.time.LocalDate;
@Entity @Table(name="utility_bills") public class UtilityBill {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="agreement_id",nullable=false) public Agreement agreement;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="property_id",nullable=false) public Property property;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="owner_id",nullable=false) public AppUser owner;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="tenant_id",nullable=false) public AppUser tenant;
 @Enumerated(EnumType.STRING) @Column(name="bill_type") public BillType billType;
 public String provider;
 @Column(name="bill_number") public String billNumber;
 @Column(name="period_start") public LocalDate periodStart;
 @Column(name="period_end") public LocalDate periodEnd;
 @Column(name="due_date") public LocalDate dueDate;
 public BigDecimal amount;
 @Enumerated(EnumType.STRING) public Status status=Status.UNPAID;
 @Column(name="paid_at") public Instant paidAt;
 public String note;
 @Column(name="created_at",insertable=false,updatable=false) public Instant createdAt;
 public enum BillType { WATER,ELECTRICITY,INTERNET,MAINTENANCE,OTHER }
 public enum Status { UNPAID,PAID,VOID }
}
