package in.rentmove.api.model;
import jakarta.persistence.*;
import java.math.BigDecimal; import java.time.Instant;
@Entity @Table(name="subscriptions") public class Subscription {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="owner_id",nullable=false,unique=true) public AppUser owner;
 @Enumerated(EnumType.STRING) public Plan plan=Plan.FREE;
 @Enumerated(EnumType.STRING) public Status status=Status.ACTIVE;
 public BigDecimal price=BigDecimal.ZERO;
 @Column(name="started_at") public Instant startedAt=Instant.now();
 @Column(name="expires_at") public Instant expiresAt;
 @Column(name="updated_at") public Instant updatedAt=Instant.now();
 public enum Plan { FREE,PREMIUM }
 public enum Status { ACTIVE,CANCELLED }
}
