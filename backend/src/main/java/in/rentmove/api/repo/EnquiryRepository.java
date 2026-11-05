package in.rentmove.api.repo;
import in.rentmove.api.model.Enquiry; import org.springframework.data.jpa.repository.JpaRepository; import java.util.List;
public interface EnquiryRepository extends JpaRepository<Enquiry,Long> { List<Enquiry> findByPropertyOwnerIdOrderByIdDesc(Long ownerId); List<Enquiry> findBySenderIdOrderByIdDesc(Long senderId); }
