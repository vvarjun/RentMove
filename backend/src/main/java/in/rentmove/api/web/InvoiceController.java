package in.rentmove.api.web;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.BillingService;
import in.rentmove.api.service.RentReminderService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@RestController @RequestMapping("/api/invoices") public class InvoiceController {
 private final BillingService billing;private final UserRepository users;private final RentReminderService reminders;
 public InvoiceController(BillingService billing,UserRepository users,RentReminderService reminders){this.billing=billing;this.users=users;this.reminders=reminders;}
 public record ReminderToggle(boolean enabled){}

 @GetMapping public List<BillingService.InvoiceView> list(Authentication a){return billing.listInvoices(current(a));}
 @PostMapping("/{id}/pay") public BillingService.InvoiceView pay(@PathVariable Long id,@RequestBody BillingService.PayRequest r,Authentication a){return billing.payInvoice(id,current(a),r);}
 @PostMapping("/{id}/record-payment") public BillingService.InvoiceView recordPayment(@PathVariable Long id,@Valid @RequestBody BillingService.PayRequest r,Authentication a){return billing.payInvoice(id,current(a),r);}

 /** Owner: email the tenant a reminder for this invoice now (at most once a day per invoice). */
 @PostMapping("/{id}/remind") public BillingService.InvoiceView remind(@PathVariable Long id,Authentication a){return reminders.remindNow(id,current(a));}
 /** Owner: turn automatic rent reminders on or off for one tenancy. */
 @PutMapping("/reminders/agreements/{agreementId}") public ReminderToggle toggle(@PathVariable Long agreementId,@RequestBody ReminderToggle r,Authentication a){return new ReminderToggle(reminders.setEnabled(agreementId,current(a),r.enabled()));}

 private AppUser current(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
}
