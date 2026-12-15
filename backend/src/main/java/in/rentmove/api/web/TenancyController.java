package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.AgreementService;
import in.rentmove.api.service.TenancyService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Notice to end an active tenancy early, by either party. */
@RestController @RequestMapping("/api/agreements/{id}/notice")
public class TenancyController {
 private final TenancyService tenancies; private final UserRepository users;
 public TenancyController(TenancyService tenancies, UserRepository users) { this.tenancies = tenancies; this.users = users; }

 @PostMapping public AgreementService.View give(@PathVariable Long id, @Valid @RequestBody TenancyService.Notice n, Authentication a) {
  return tenancies.giveNotice(id, current(a), n);
 }
 @DeleteMapping public AgreementService.View withdraw(@PathVariable Long id, Authentication a) { return tenancies.withdrawNotice(id, current(a)); }

 private AppUser current(Authentication a) { return users.findByEmail(a.getName()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)); }
}
