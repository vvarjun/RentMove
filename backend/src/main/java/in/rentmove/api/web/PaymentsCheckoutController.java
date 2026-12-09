package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.PaymentIntentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Provider checkout for rent invoices and short stays. Mode is decided by the server. */
@RestController @RequestMapping("/api/payments/checkout")
public class PaymentsCheckoutController {
 private final PaymentIntentService payments; private final UserRepository users;
 public PaymentsCheckoutController(PaymentIntentService payments,UserRepository users){this.payments=payments;this.users=users;}
 private AppUser user(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}

 public record OrderRequest(@NotBlank String kind,@NotNull Long referenceId,@NotNull UUID requestKey){}
 public record VerifyRequest(@NotNull Long intentId,@NotBlank @Pattern(regexp="order_[A-Za-z0-9]+") @Size(max=120) String orderId,
   @NotBlank @Pattern(regexp="pay_[A-Za-z0-9]+") @Size(max=120) String paymentId,
   @NotBlank @Pattern(regexp="[0-9a-fA-F]{64}") String signature){}

 @GetMapping("/config") public PaymentIntentService.CheckoutConfig config(){return payments.config();}
 @PostMapping("/orders") public PaymentIntentService.Order order(@Valid @RequestBody OrderRequest r,Authentication a){
  if(!PaymentIntentService.RENT_INVOICE.equals(r.kind())&&!PaymentIntentService.SHORT_STAY.equals(r.kind()))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unknown payment kind");
  return payments.createOrder(r.kind(),r.referenceId(),r.requestKey(),user(a));
 }
 @PostMapping("/verify") public PaymentIntentService.VerifyResult verify(@Valid @RequestBody VerifyRequest r,Authentication a){
  return payments.verify(r.intentId(),r.orderId(),r.paymentId(),r.signature(),user(a));
 }
}
