package in.rentmove.api.repo;
import in.rentmove.api.model.Payment; import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param; import java.util.List;
public interface PaymentRepository extends JpaRepository<Payment,Long> {
 List<Payment> findByInvoiceIdOrderByPaidAtAsc(Long invoiceId);
 List<Payment> findByBillIdOrderByPaidAtAsc(Long billId);
 List<Payment> findByPayeeIdOrderByPaidAtDesc(Long payeeId);
 @Query("select p from Payment p where p.payer.id = :userId or p.payee.id = :userId order by p.paidAt desc")
 List<Payment> findForUser(@Param("userId") Long userId);
}
