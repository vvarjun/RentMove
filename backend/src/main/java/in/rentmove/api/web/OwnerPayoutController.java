package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.OwnerPayoutService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@RestController
public class OwnerPayoutController {
 private final OwnerPayoutService payouts; private final UserRepository users;
 public OwnerPayoutController(OwnerPayoutService payouts,UserRepository users){this.payouts=payouts;this.users=users;}
 private AppUser user(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
 private AppUser admin(Authentication a){AppUser u=user(a);if(u.role!=AppUser.Role.ADMIN)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Operator access required");return u;}

 @GetMapping("/api/payouts") public List<OwnerPayoutService.Paid> history(Authentication a){return payouts.history(user(a));}
 @GetMapping("/api/payouts/pending") public List<OwnerPayoutService.Pending> pendingMine(Authentication a){return payouts.pending(user(a));}
 @GetMapping("/api/payments/admin/payouts") public List<OwnerPayoutService.Pending> pending(Authentication a){admin(a);return payouts.pendingAll();}
 @PostMapping("/api/payments/admin/payouts/{bookingId}/mark-paid") public OwnerPayoutService.MarkPaid markPaid(
   @PathVariable Long bookingId,@RequestBody(required=false) ReferenceRequest r,Authentication a){
  return payouts.markPaid(bookingId,r==null?null:r.reference(),admin(a));
 }
 public record ReferenceRequest(String reference){}
}
