package in.rentmove.api.model;
import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name="maintenance_updates") public class MaintenanceUpdate {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="request_id",nullable=false) public MaintenanceRequest request;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="author_id",nullable=false) public AppUser author;
 public String body;
 @Enumerated(EnumType.STRING) @Column(name="from_status") public MaintenanceRequest.Status fromStatus;
 @Enumerated(EnumType.STRING) @Column(name="to_status") public MaintenanceRequest.Status toStatus;
 @Column(name="created_at",insertable=false,updatable=false) public Instant createdAt;
}
