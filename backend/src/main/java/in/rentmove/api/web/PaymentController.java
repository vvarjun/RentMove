package in.rentmove.api.web;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.BillingService;
import in.rentmove.api.service.PaymentIntentService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@RestController @RequestMapping("/api/payments") public class PaymentController {
 private final BillingService billing;private final UserRepository users;private final PaymentIntentService payments;
 public PaymentController(BillingService billing,UserRepository users,PaymentIntentService payments){
  this.billing=billing;this.users=users;this.payments=payments;
 }

 @GetMapping public List<BillingService.PaymentView> list(Authentication a){return billing.listPayments(current(a));}
 @PostMapping("/auto-debit/run") public BillingService.AutoDebitResult runAutoDebit(Authentication a){return billing.runAutoDebit(current(a));}

 @GetMapping("/intents") public List<PaymentIntentService.IntentView> intents(Authentication a){return payments.list(current(a));}
 @GetMapping("/bookings") public List<PaymentIntentService.LiveBooking> bookings(Authentication a){return payments.bookings(current(a));}
 @GetMapping("/intents/{id}") public PaymentIntentService.IntentView intent(@PathVariable Long id,Authentication a){return payments.get(id,current(a));}
 @PostMapping("/intents/{id}/refund") public PaymentIntentService.RefundView refund(@PathVariable Long id,
   @RequestBody(required=false) RefundRequest r,Authentication a){
  return payments.refund(id,current(a),r==null?null:r.reason());
 }
 public record RefundRequest(String reason){}

 @GetMapping("/admin/stuck") public List<PaymentIntentService.IntentView> stuck(Authentication a){requireAdmin(a);return payments.stuck();}
 @PostMapping("/admin/reconcile/{id}") public PaymentIntentService.ReconcileResult reconcile(@PathVariable Long id,Authentication a){
  return payments.reconcile(id,requireAdmin(a));
 }
 private AppUser requireAdmin(Authentication a){AppUser u=current(a);if(u.role!=AppUser.Role.ADMIN)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Operator access required");return u;}
 private AppUser current(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
}
