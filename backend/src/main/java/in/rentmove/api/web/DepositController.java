package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.DepositService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

/** Security deposits, by agreement id. Owners record money and deductions; tenants respond to the settlement. */
@RestController @RequestMapping("/api/deposits")
public class DepositController {
 private final DepositService deposits; private final UserRepository users;
 public DepositController(DepositService deposits, UserRepository users) { this.deposits = deposits; this.users = users; }

 @GetMapping public List<DepositService.View> list(Authentication a) { return deposits.list(current(a)); }
 @GetMapping("/{agreementId}") public DepositService.View get(@PathVariable Long agreementId, Authentication a) { return deposits.get(agreementId, current(a)); }
 @PostMapping("/{agreementId}/receipt") public DepositService.View receipt(@PathVariable Long agreementId, @Valid @RequestBody DepositService.Receipt r, Authentication a) { return deposits.recordReceipt(agreementId, current(a), r); }
 @PostMapping("/{agreementId}/deductions") public DepositService.View deduct(@PathVariable Long agreementId, @Valid @RequestBody DepositService.NewDeduction r, Authentication a) { return deposits.addDeduction(agreementId, current(a), r); }
 @PostMapping("/{agreementId}/deductions/unpaid") public DepositService.View unpaid(@PathVariable Long agreementId, Authentication a) { return deposits.addUnpaid(agreementId, current(a)); }
 @DeleteMapping("/{agreementId}/deductions/{deductionId}") public DepositService.View undeduct(@PathVariable Long agreementId, @PathVariable Long deductionId, Authentication a) { return deposits.removeDeduction(agreementId, deductionId, current(a)); }
 @PostMapping("/{agreementId}/propose") public DepositService.View propose(@PathVariable Long agreementId, Authentication a) { return deposits.propose(agreementId, current(a)); }
 @PostMapping("/{agreementId}/respond") public DepositService.View respond(@PathVariable Long agreementId, @Valid @RequestBody DepositService.Response r, Authentication a) { return deposits.respond(agreementId, current(a), r); }
 @PostMapping("/{agreementId}/refund") public DepositService.View refund(@PathVariable Long agreementId, @Valid @RequestBody DepositService.Refund r, Authentication a) { return deposits.refund(agreementId, current(a), r); }

 private AppUser current(Authentication a) { return users.findByEmail(a.getName()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)); }
}
