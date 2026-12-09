package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.AgreementRenewalService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@RestController @RequestMapping("/api/agreements/renewals")
public class AgreementRenewalController {
 private final AgreementRenewalService renewals; private final UserRepository users;
 public AgreementRenewalController(AgreementRenewalService renewals,UserRepository users){this.renewals=renewals;this.users=users;}
 private AppUser current(Authentication auth){return users.findByEmail(auth.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
 @GetMapping public List<AgreementRenewalService.View> mine(Authentication auth){return renewals.mine(current(auth));}
 @GetMapping("/agreement/{agreementId}") public List<AgreementRenewalService.View> forAgreement(@PathVariable Long agreementId,Authentication auth){return renewals.forAgreement(agreementId,current(auth));}
 @PostMapping("/request") @ResponseStatus(HttpStatus.CREATED) public AgreementRenewalService.View request(@Valid @RequestBody AgreementRenewalService.Request r,Authentication auth){return renewals.request(r,current(auth));}
 @PostMapping("/{id}/approve") public AgreementRenewalService.View approve(@PathVariable Long id,Authentication auth){return renewals.decide(id,current(auth),true);}
 @PostMapping("/{id}/decline") public AgreementRenewalService.View decline(@PathVariable Long id,Authentication auth){return renewals.decide(id,current(auth),false);}
 @PostMapping("/{id}/cancel") public AgreementRenewalService.View cancel(@PathVariable Long id,Authentication auth){return renewals.cancel(id,current(auth));}
}
