package in.rentmove.api.repo;
import in.rentmove.api.model.PropertyImage; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface PropertyImageRepository extends JpaRepository<PropertyImage,Long> {
 List<PropertyImage> findByPropertyIdOrderBySortOrderAsc(Long propertyId);
 long countByPropertyId(Long propertyId);
}
