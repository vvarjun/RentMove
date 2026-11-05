package in.rentmove.api.web;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.BillingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@RestController @RequestMapping("/api/bills") public class BillController {
 private final BillingService billing;private final UserRepository users;
 public BillController(BillingService billing,UserRepository users){this.billing=billing;this.users=users;}

 @GetMapping public List<BillingService.BillView> list(Authentication a){return billing.listBills(current(a));}
 @PostMapping @ResponseStatus(HttpStatus.CREATED) public BillingService.BillView create(@Valid @RequestBody BillingService.NewBill r,Authentication a){return billing.createBill(current(a),r);}
 @PostMapping("/{id}/pay") public BillingService.BillView pay(@PathVariable Long id,@RequestBody BillingService.PayRequest r,Authentication a){return billing.payBill(id,current(a),r);}
 @PostMapping("/{id}/record-payment") public BillingService.BillView recordPayment(@PathVariable Long id,@RequestBody BillingService.PayRequest r,Authentication a){return billing.payBill(id,current(a),r);}
 @PostMapping("/{id}/void") public BillingService.BillView voidBill(@PathVariable Long id,Authentication a){return billing.voidBill(id,current(a));}

 private AppUser current(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
}
