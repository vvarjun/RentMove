package in.rentmove.api.repo;
import in.rentmove.api.model.Property; import org.springframework.data.jpa.repository.*; import org.springframework.data.repository.query.Param; import java.math.BigDecimal; import java.util.List;
public interface PropertyRepository extends JpaRepository<Property,Long> {
 @Query("select p from Property p where p.status = 'ACTIVE' and (:city is null or lower(p.city) like lower(concat('%',cast(:city as string),'%'))) and (:category is null or p.category = :category) and (:type is null or p.propertyType = :type) and (:maxPrice is null or p.price <= :maxPrice) order by p.createdAt desc")
 List<Property> search(@Param("city") String city,@Param("category") Property.Category category,@Param("type") Property.PropertyType type,@Param("maxPrice") BigDecimal maxPrice);
 List<Property> findByOwnerIdOrderByIdDesc(Long ownerId);
}
