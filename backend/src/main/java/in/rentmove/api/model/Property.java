package in.rentmove.api.model;
import jakarta.persistence.*; import java.math.BigDecimal; import java.time.Instant; import java.time.LocalDate; import java.util.ArrayList; import java.util.List;
@Entity @Table(name="properties") public class Property {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="owner_id",nullable=false) public AppUser owner;
 public String title;
 @Column(columnDefinition="text") public String description;
 public String city; public String locality; public String state="Kerala";
 @Enumerated(EnumType.STRING) public Category category;
 @Enumerated(EnumType.STRING) @Column(name="property_type") public PropertyType propertyType;
 public BigDecimal price;
 @Column(name="nightly_rate") public BigDecimal nightlyRate;
 @Column(name="area_sqft") public BigDecimal areaSqft;
 @Column(name="image_url") public String imageUrl;
 @Enumerated(EnumType.STRING) @Column(name="stay_type",nullable=false) public StayType stayType=StayType.UNSPECIFIED;
 @Column(name="available_from") public LocalDate availableFrom;
 @Column(name="available_until") public LocalDate availableUntil;
 @Column(name="security_deposit") public BigDecimal securityDeposit;
 @Column(name="rental_conditions",length=2000) public String rentalConditions;
 @OneToMany(mappedBy="property",cascade=CascadeType.ALL,orphanRemoval=true,fetch=FetchType.EAGER)
 @OrderBy("sortOrder asc") public List<PropertyImage> images=new ArrayList<>();
 @Enumerated(EnumType.STRING) public Status status=Status.ACTIVE;
 /** Set by the owner when pinned; otherwise filled from the locality or city by the database (see V30). */
 public Double latitude; public Double longitude;
 @Column(name="location_pinned") public boolean locationPinned;
 @Column(name="created_at",insertable=false,updatable=false) public Instant createdAt;
 public enum Category { RENT,SALE }
 public enum PropertyType { APARTMENT,HOUSE,ROOM,PLOT }
 public enum Status { ACTIVE,CLOSED }
 public enum StayType { UNSPECIFIED,SHORT_TERM,LONG_TERM,BOTH }
}
