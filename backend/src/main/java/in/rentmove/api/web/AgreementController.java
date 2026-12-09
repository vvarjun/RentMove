package in.rentmove.api.web;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.AgreementService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@RestController @RequestMapping("/api/agreements") public class AgreementController {
 private final AgreementService agreements;private final UserRepository users;
 public AgreementController(AgreementService agreements,UserRepository users){this.agreements=agreements;this.users=users;}

 @GetMapping public List<AgreementService.View> mine(Authentication a){return agreements.mine(current(a));}
 @GetMapping("/{id}") public AgreementService.View get(@PathVariable Long id,Authentication a){return agreements.get(id,current(a));}
 @PostMapping @ResponseStatus(HttpStatus.CREATED) public AgreementService.View create(@Valid @RequestBody AgreementService.CreateRequest r,Authentication a){return agreements.create(current(a),r);}
 @PostMapping("/requests") @ResponseStatus(HttpStatus.CREATED) public AgreementService.View request(@Valid @RequestBody AgreementService.StayRequest r,Authentication a){return agreements.requestStay(current(a),r);}
 @PostMapping("/{id}/approve") public AgreementService.View approve(@PathVariable Long id,Authentication a){return agreements.approveRequest(id,current(a));}
 @PostMapping("/{id}/owner-decline") public AgreementService.View ownerDecline(@PathVariable Long id,Authentication a){return agreements.declineRequest(id,current(a));}
 @PostMapping("/{id}/send") public AgreementService.View send(@PathVariable Long id,Authentication a){return agreements.send(id,current(a));}
 @PostMapping("/{id}/accept") public AgreementService.View accept(@PathVariable Long id,Authentication a){return agreements.accept(id,current(a));}
 @PostMapping("/{id}/decline") public AgreementService.View decline(@PathVariable Long id,Authentication a){return agreements.decline(id,current(a));}
 @PostMapping("/{id}/terminate") public AgreementService.View terminate(@PathVariable Long id,Authentication a){return agreements.terminate(id,current(a));}
 @PostMapping("/{id}/commission/settle") public AgreementService.View settleCommission(@PathVariable Long id,Authentication a){return agreements.settleCommission(id,current(a));}
 @PostMapping("/{id}/mandate") public AgreementService.View enableMandate(@PathVariable Long id,@Valid @RequestBody AgreementService.MandateRequest r,Authentication a){return agreements.enableMandate(id,current(a),r);}
 @PostMapping("/{id}/mandate/revoke") public AgreementService.View revokeMandate(@PathVariable Long id,Authentication a){return agreements.revokeMandate(id,current(a));}

 private AppUser current(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
}
