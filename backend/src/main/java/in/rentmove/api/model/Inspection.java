package in.rentmove.api.model;
import jakarta.persistence.*;
import java.time.Instant; import java.time.LocalDate;
import java.util.ArrayList; import java.util.List;

/** A move-in or move-out condition report for one agreement (at most one of each). */
@Entity @Table(name="inspections") public class Inspection {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="agreement_id",nullable=false) public Agreement agreement;
 @Enumerated(EnumType.STRING) public Kind kind;
 @Column(name="inspected_on") public LocalDate inspectedOn;
 @Enumerated(EnumType.STRING) public Status status=Status.DRAFT;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="created_by",nullable=false) public AppUser createdBy;
 @Column(name="meter_readings") public String meterReadings;
 @Column(name="general_notes") public String generalNotes;
 @Column(name="submitted_at") public Instant submittedAt;
 @Column(name="response_comment") public String responseComment;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="responded_by") public AppUser respondedBy;
 @Column(name="responded_at") public Instant respondedAt;
 @Column(name="created_at",insertable=false,updatable=false) public Instant createdAt;
 @OneToMany(mappedBy="inspection",fetch=FetchType.EAGER,cascade=CascadeType.ALL,orphanRemoval=true) @OrderBy("sortOrder")
 public List<InspectionItem> items=new ArrayList<>();
 public enum Kind { MOVE_IN,MOVE_OUT }
 public enum Status { DRAFT,SUBMITTED,ACKNOWLEDGED,DISPUTED }
}
