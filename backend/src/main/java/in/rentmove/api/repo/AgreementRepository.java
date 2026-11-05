package in.rentmove.api.repo;
import in.rentmove.api.model.Agreement; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List; import java.util.Optional;
public interface AgreementRepository extends JpaRepository<Agreement,Long> {
 List<Agreement> findByOwnerIdOrderByIdDesc(Long ownerId);
 List<Agreement> findByTenantIdOrderByIdDesc(Long tenantId);
 List<Agreement> findByStatus(Agreement.Status status);
 List<Agreement> findByStatusAndOwnerId(Agreement.Status status,Long ownerId);
 List<Agreement> findByStatusAndTenantId(Agreement.Status status,Long tenantId);
 Optional<Agreement> findFirstByPropertyIdAndStatus(Long propertyId,Agreement.Status status);
 @org.springframework.data.jpa.repository.Query("select distinct a.property.id from Agreement a where a.status in :statuses")
 List<Long> findPropertyIdsWithStatusIn(@org.springframework.data.repository.query.Param("statuses") java.util.Collection<Agreement.Status> statuses);
 List<Agreement> findByPropertyIdAndStatusOrderByStartDateAsc(Long propertyId,Agreement.Status status);
}
