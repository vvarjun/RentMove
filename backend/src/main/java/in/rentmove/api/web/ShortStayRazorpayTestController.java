package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.ShortStayRazorpayTestService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController @RequestMapping("/api/sandbox/razorpay/short-stays")
public class ShortStayRazorpayTestController {
 private final ShortStayRazorpayTestService checkout;private final UserRepository users;
 public ShortStayRazorpayTestController(ShortStayRazorpayTestService checkout,UserRepository users){this.checkout=checkout;this.users=users;}
 private AppUser user(Authentication auth){return users.findByEmail(auth.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
 public record OrderRequest(@NotNull Long holdId){}
 public record VerifyRequest(@NotNull Long holdId,@NotBlank @Pattern(regexp="order_[A-Za-z0-9]+") @Size(max=100) String orderId,
  @NotBlank @Pattern(regexp="pay_[A-Za-z0-9]+") @Size(max=100) String paymentId,@NotBlank @Pattern(regexp="[0-9a-fA-F]{64}") String signature){}
 @PostMapping("/orders") public ShortStayRazorpayTestService.Order order(@Valid @RequestBody OrderRequest request,Authentication auth){return checkout.order(request.holdId(),user(auth));}
 @PostMapping("/verify") public ShortStayRazorpayTestService.Result verify(@Valid @RequestBody VerifyRequest request,Authentication auth){return checkout.verify(request.holdId(),request.orderId(),request.paymentId(),request.signature(),user(auth));}
 @GetMapping("/bookings") public List<ShortStayRazorpayTestService.Booking> bookings(Authentication auth){return checkout.bookings(user(auth));}
}
