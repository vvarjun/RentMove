package in.rentmove.api.repo;
import in.rentmove.api.model.EnquiryMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface EnquiryMessageRepository extends JpaRepository<EnquiryMessage,Long> {
 List<EnquiryMessage> findByEnquiryIdOrderByCreatedAtAscIdAsc(Long enquiryId);
}
