package in.rentmove.api.web;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.SubscriptionService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController @RequestMapping("/api/subscription") public class SubscriptionController {
 private final SubscriptionService subscriptions;private final UserRepository users;
 public SubscriptionController(SubscriptionService subscriptions,UserRepository users){this.subscriptions=subscriptions;this.users=users;}

 @GetMapping public SubscriptionService.PlanView view(Authentication a){return subscriptions.view(current(a));}
 @PostMapping("/subscribe") public SubscriptionService.PlanView subscribe(@RequestBody SubscriptionService.SubscribeRequest r,Authentication a){return subscriptions.subscribe(current(a),r);}
 @PostMapping("/cancel") public SubscriptionService.PlanView cancel(Authentication a){return subscriptions.cancel(current(a));}

 private AppUser current(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
}
