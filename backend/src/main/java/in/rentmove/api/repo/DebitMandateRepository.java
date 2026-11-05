package in.rentmove.api.repo;
import in.rentmove.api.model.DebitMandate; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List; import java.util.Optional;
public interface DebitMandateRepository extends JpaRepository<DebitMandate,Long> {
 Optional<DebitMandate> findByAgreementId(Long agreementId);
 List<DebitMandate> findByTenantIdAndStatus(Long tenantId,DebitMandate.Status status);
}
