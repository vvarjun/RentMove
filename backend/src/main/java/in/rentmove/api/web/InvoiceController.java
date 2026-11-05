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

@RestController @RequestMapping("/api/invoices") public class InvoiceController {
 private final BillingService billing;private final UserRepository users;
 public InvoiceController(BillingService billing,UserRepository users){this.billing=billing;this.users=users;}

 @GetMapping public List<BillingService.InvoiceView> list(Authentication a){return billing.listInvoices(current(a));}
 @PostMapping("/{id}/pay") public BillingService.InvoiceView pay(@PathVariable Long id,@RequestBody BillingService.PayRequest r,Authentication a){return billing.payInvoice(id,current(a),r);}
 @PostMapping("/{id}/record-payment") public BillingService.InvoiceView recordPayment(@PathVariable Long id,@Valid @RequestBody BillingService.PayRequest r,Authentication a){return billing.payInvoice(id,current(a),r);}

 private AppUser current(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
}
