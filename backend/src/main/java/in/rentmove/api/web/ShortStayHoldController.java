package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.ShortStayHoldService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/short-stays/holds")
public class ShortStayHoldController {
 private final ShortStayHoldService holds;private final UserRepository users;
 public ShortStayHoldController(ShortStayHoldService holds,UserRepository users){this.holds=holds;this.users=users;}
 private AppUser current(Authentication auth){return users.findByEmail(auth.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
 @PostMapping public ShortStayHoldService.Hold create(@Valid @RequestBody ShortStayHoldService.HoldRequest request,Authentication auth){return holds.create(current(auth),request);}
 @DeleteMapping("/{id}") public ShortStayHoldService.Hold release(@PathVariable Long id,Authentication auth){return holds.release(current(auth),id);}
}
