package in.rentmove.api.repo;
import in.rentmove.api.model.MaintenanceRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
public interface MaintenanceRequestRepository extends JpaRepository<MaintenanceRequest,Long> {
 @Query("select m from MaintenanceRequest m where m.agreement.owner.id = :uid or m.agreement.tenant.id = :uid order by m.id desc")
 List<MaintenanceRequest> findForUser(@Param("uid") Long userId);
 List<MaintenanceRequest> findByStatus(MaintenanceRequest.Status status);
}
