package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.PaymentIntentService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Cancellation with a real provider refund for live short-stay bookings. */
@RestController @RequestMapping("/api/short-stays")
public class LiveShortStayController {
 private final PaymentIntentService payments; private final UserRepository users;
 public LiveShortStayController(PaymentIntentService payments,UserRepository users){this.payments=payments;this.users=users;}
 private AppUser user(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
 @PostMapping("/{id}/cancel") public PaymentIntentService.RefundView cancel(@PathVariable Long id,
   @RequestBody(required=false) ReasonRequest r,Authentication a){
  return payments.refundBooking(id,user(a),r==null?null:r.reason());
 }
 public record ReasonRequest(String reason){}
}
