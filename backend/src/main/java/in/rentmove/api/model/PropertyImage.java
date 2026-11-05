package in.rentmove.api.model;
import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name="property_images") public class PropertyImage {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="property_id",nullable=false) public Property property;
 @Column(nullable=false,length=1000) public String url;
 @Column(name="sort_order",nullable=false) public int sortOrder;
 @Column(name="created_at",insertable=false,updatable=false) public Instant createdAt;
}
