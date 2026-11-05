package in.rentmove.api.repo;
import in.rentmove.api.model.UtilityBill; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface UtilityBillRepository extends JpaRepository<UtilityBill,Long> {
 List<UtilityBill> findByOwnerIdOrderByDueDateDesc(Long ownerId);
 List<UtilityBill> findByTenantIdOrderByDueDateDesc(Long tenantId);
 List<UtilityBill> findByAgreementIdOrderByDueDateDesc(Long agreementId);
}
