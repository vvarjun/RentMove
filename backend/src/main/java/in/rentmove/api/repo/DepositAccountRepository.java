package in.rentmove.api.repo;
import in.rentmove.api.model.DepositAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.Optional;
public interface DepositAccountRepository extends JpaRepository<DepositAccount,Long> {
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select d from DepositAccount d where d.agreementId = :id")
 Optional<DepositAccount> findLocked(@Param("id") Long agreementId);
 java.util.List<DepositAccount> findByStatusNot(DepositAccount.Status status);
}
