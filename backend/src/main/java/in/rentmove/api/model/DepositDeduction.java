package in.rentmove.api.model;
import jakarta.persistence.*;
import java.math.BigDecimal; import java.time.Instant;

@Entity @Table(name="deposit_deductions") public class DepositDeduction {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="agreement_id",nullable=false) public DepositAccount account;
 @Enumerated(EnumType.STRING) public Category category;
 public String description;
 public BigDecimal amount;
 @Column(name="inspection_item_id") public Long inspectionItemId;
 @Column(name="source_key") public String sourceKey;
 @Column(name="created_at",insertable=false,updatable=false) public Instant createdAt;
 public enum Category { UNPAID_RENT,UNPAID_BILLS,DAMAGE,CLEANING,OTHER }
}
