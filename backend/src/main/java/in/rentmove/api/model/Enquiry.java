package in.rentmove.api.model;
import jakarta.persistence.*; import java.time.Instant;
@Entity @Table(name="enquiries") public class Enquiry {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="property_id") public Property property;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="sender_id") public AppUser sender;
 public String message;
 @Column(name="created_at",insertable=false,updatable=false) public Instant createdAt;
}
