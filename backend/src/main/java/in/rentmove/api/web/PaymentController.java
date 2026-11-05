package in.rentmove.api.web;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.BillingService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@RestController @RequestMapping("/api/payments") public class PaymentController {
 private final BillingService billing;private final UserRepository users;
 public PaymentController(BillingService billing,UserRepository users){this.billing=billing;this.users=users;}

 @GetMapping public List<BillingService.PaymentView> list(Authentication a){return billing.listPayments(current(a));}
 @PostMapping("/auto-debit/run") public BillingService.AutoDebitResult runAutoDebit(Authentication a){return billing.runAutoDebit(current(a));}

 private AppUser current(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
}
