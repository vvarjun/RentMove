package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.InspectionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

/** Move-in and move-out inspections. */
@RestController @RequestMapping("/api/inspections")
public class InspectionController {
 private final InspectionService inspections; private final UserRepository users;
 public InspectionController(InspectionService inspections, UserRepository users) { this.inspections = inspections; this.users = users; }

 @GetMapping public List<InspectionService.View> list(@RequestParam Long agreementId, Authentication a) { return inspections.list(agreementId, current(a)); }
 @PostMapping @ResponseStatus(HttpStatus.CREATED) public InspectionService.View create(@Valid @RequestBody InspectionService.Create r, Authentication a) { return inspections.create(current(a), r); }
 @PutMapping("/{id}") public InspectionService.View save(@PathVariable Long id, @Valid @RequestBody InspectionService.Save r, Authentication a) { return inspections.save(id, current(a), r); }
 @PostMapping("/{id}/submit") public InspectionService.View submit(@PathVariable Long id, Authentication a) { return inspections.submit(id, current(a)); }
 @PostMapping("/{id}/respond") public InspectionService.View respond(@PathVariable Long id, @Valid @RequestBody InspectionService.Respond r, Authentication a) { return inspections.respond(id, current(a), r); }
 @GetMapping("/{id}/pdf") public org.springframework.http.ResponseEntity<byte[]> pdf(@PathVariable Long id, Authentication a) {
  return org.springframework.http.ResponseEntity.ok().contentType(org.springframework.http.MediaType.APPLICATION_PDF)
    .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"inspection-" + id + ".pdf\"")
    .header(org.springframework.http.HttpHeaders.CACHE_CONTROL, "no-store").body(inspections.pdf(id, current(a)));
 }
 @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void delete(@PathVariable Long id, Authentication a) { inspections.delete(id, current(a)); }

 private AppUser current(Authentication a) { return users.findByEmail(a.getName()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)); }
}
