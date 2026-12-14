package in.rentmove.api.model;
import jakarta.persistence.*;
import java.math.BigDecimal; import java.time.Instant; import java.time.LocalDate;
import java.util.ArrayList; import java.util.List;

@Entity @Table(name="maintenance_requests") public class MaintenanceRequest {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="agreement_id",nullable=false) public Agreement agreement;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="raised_by",nullable=false) public AppUser raisedBy;
 public String title;
 public String description;
 @Enumerated(EnumType.STRING) public Category category;
 @Enumerated(EnumType.STRING) public Priority priority;
 @Enumerated(EnumType.STRING) public Status status=Status.OPEN;
 /** Photo URLs, one per line. */
 public String photos;
 @Column(name="vendor_name") public String vendorName;
 @Column(name="vendor_phone") public String vendorPhone;
 @Column(name="visit_on") public LocalDate visitOn;
 public BigDecimal cost;
 @Enumerated(EnumType.STRING) @Column(name="cost_borne_by") public Payer costBorneBy;
 @Column(name="started_at") public Instant startedAt;
 @Column(name="resolved_at") public Instant resolvedAt;
 @Column(name="closed_at") public Instant closedAt;
 @Column(name="created_at",insertable=false,updatable=false) public Instant createdAt;
 @Column(name="updated_at") public Instant updatedAt=Instant.now();
 @OneToMany(mappedBy="request",fetch=FetchType.EAGER,cascade=CascadeType.ALL,orphanRemoval=true) @OrderBy("id")
 public List<MaintenanceUpdate> updates=new ArrayList<>();
 public enum Category { PLUMBING,ELECTRICAL,LEAK_DAMP,APPLIANCE,CARPENTRY,PAINTING,PEST_CONTROL,SECURITY,OTHER }
 public enum Priority { URGENT,HIGH,NORMAL,LOW }
 public enum Status { OPEN,IN_PROGRESS,RESOLVED,CLOSED,CANCELLED }
 public enum Payer { OWNER,TENANT,SHARED }
}
