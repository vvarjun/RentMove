package in.rentmove.api.repo;
import in.rentmove.api.model.Inspection;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List; import java.util.Optional;
public interface InspectionRepository extends JpaRepository<Inspection,Long> {
 List<Inspection> findByAgreementIdOrderByKindAsc(Long agreementId);
 Optional<Inspection> findByAgreementIdAndKind(Long agreementId,Inspection.Kind kind);
}
