package in.rentmove.api.repo;
import in.rentmove.api.model.RentInvoice; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List; import java.util.Optional;
public interface RentInvoiceRepository extends JpaRepository<RentInvoice,Long> {
 @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
 @org.springframework.data.jpa.repository.Query("select i from RentInvoice i where i.id = :id")
 Optional<RentInvoice> findLockedById(@org.springframework.data.repository.query.Param("id") Long id);
 List<RentInvoice> findByOwnerIdOrderByDueDateDesc(Long ownerId);
 List<RentInvoice> findByTenantIdOrderByDueDateDesc(Long tenantId);
 List<RentInvoice> findByAgreementIdOrderByPeriodStartAsc(Long agreementId);
 Optional<RentInvoice> findFirstByAgreementIdOrderByPeriodStartDesc(Long agreementId);
 /** Unpaid, non-void invoices on active tenancies with automatic reminders on, due on or before {@code through}. */
 @org.springframework.data.jpa.repository.Query("select i from RentInvoice i where i.status <> in.rentmove.api.model.RentInvoice.Status.VOID and i.amountPaid < i.amount and i.dueDate <= :through and i.agreement.status = in.rentmove.api.model.Agreement.Status.ACTIVE and i.agreement.rentRemindersEnabled = true order by i.id")
 List<RentInvoice> findOpenForReminders(@org.springframework.data.repository.query.Param("through") java.time.LocalDate through);
 boolean existsByAgreementIdAndPeriodStart(Long agreementId,java.time.LocalDate periodStart);
}
