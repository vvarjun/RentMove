package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.SimulatedShortStayService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController @RequestMapping("/api/short-stays/simulated")
public class SimulatedShortStayController {
 private final SimulatedShortStayService service;private final UserRepository users;
 public SimulatedShortStayController(SimulatedShortStayService service,UserRepository users){this.service=service;this.users=users;}
 private AppUser user(Authentication auth){return users.findByEmail(auth.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
 @GetMapping("/bookings") public List<SimulatedShortStayService.Booking> list(Authentication auth){return service.list(user(auth));}
 @PostMapping("/holds/{id}/confirm") public SimulatedShortStayService.Booking confirm(@PathVariable Long id,Authentication auth){return service.confirm(id,user(auth));}
 @PostMapping("/bookings/{id}/cancel") public SimulatedShortStayService.Booking cancel(@PathVariable Long id,Authentication auth){return service.cancel(id,user(auth));}
}
