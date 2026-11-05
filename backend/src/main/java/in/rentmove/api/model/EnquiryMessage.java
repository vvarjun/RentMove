package in.rentmove.api.model;
import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name="enquiry_messages") public class EnquiryMessage {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @ManyToOne(fetch=FetchType.EAGER,optional=false) @JoinColumn(name="enquiry_id",nullable=false) public Enquiry enquiry;
 @ManyToOne(fetch=FetchType.EAGER,optional=false) @JoinColumn(name="sender_id",nullable=false) public AppUser sender;
 @Column(nullable=false,length=2000) public String body;
 @Column(name="created_at",nullable=false) public Instant createdAt=Instant.now();
}
