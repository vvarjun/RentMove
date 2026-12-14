package in.rentmove.api.model;
import jakarta.persistence.*;

@Entity @Table(name="inspection_items") public class InspectionItem {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="inspection_id",nullable=false) public Inspection inspection;
 @Column(name="sort_order") public int sortOrder;
 public String area;
 public String item;
 @Enumerated(EnumType.STRING) public Condition condition=Condition.GOOD;
 public String notes;
 /** Photo URLs, one per line. */
 public String photos;
 public enum Condition { GOOD,FAIR,DAMAGED,MISSING,NOT_APPLICABLE }
}
