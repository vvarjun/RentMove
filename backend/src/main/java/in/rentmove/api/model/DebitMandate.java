package in.rentmove.api.model;
import jakarta.persistence.*;
import java.math.BigDecimal; import java.time.Instant;
@Entity @Table(name="debit_mandates") public class DebitMandate {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="agreement_id",nullable=false) public Agreement agreement;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="tenant_id",nullable=false) public AppUser tenant;
 @Enumerated(EnumType.STRING) public Method method;
 @Column(name="mandate_reference") public String mandateReference;
 @Column(name="max_amount") public BigDecimal maxAmount;
 @Enumerated(EnumType.STRING) public Status status=Status.ACTIVE;
 @Column(name="created_at",insertable=false,updatable=false) public Instant createdAt;
 @Column(name="revoked_at") public Instant revokedAt;
 public enum Method { UPI_AUTOPAY,ENACH,CARD_MANDATE }
 public enum Status { ACTIVE,REVOKED }
}
