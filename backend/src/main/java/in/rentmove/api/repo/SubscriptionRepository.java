package in.rentmove.api.repo;
import in.rentmove.api.model.Subscription; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface SubscriptionRepository extends JpaRepository<Subscription,Long> { Optional<Subscription> findByOwnerId(Long ownerId); }
