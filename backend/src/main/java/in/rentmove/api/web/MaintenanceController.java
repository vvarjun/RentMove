package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.MaintenanceService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

/** Maintenance requests: GET list, POST raise, GET one, POST /{id}/status, POST /{id}/comments. */
@RestController @RequestMapping("/api/maintenance")
public class MaintenanceController {
 private final MaintenanceService maintenance; private final UserRepository users;
 public MaintenanceController(MaintenanceService maintenance, UserRepository users) { this.maintenance = maintenance; this.users = users; }

 @GetMapping public List<MaintenanceService.View> list(Authentication a) { return maintenance.list(current(a)); }
 @GetMapping("/{id}") public MaintenanceService.View get(@PathVariable Long id, Authentication a) { return maintenance.get(id, current(a)); }
 @PostMapping @ResponseStatus(HttpStatus.CREATED) public MaintenanceService.View create(@Valid @RequestBody MaintenanceService.NewRequest r, Authentication a) { return maintenance.create(current(a), r); }
 @PostMapping("/{id}/status") public MaintenanceService.View change(@PathVariable Long id, @Valid @RequestBody MaintenanceService.Change c, Authentication a) { return maintenance.change(id, current(a), c); }
 @PostMapping("/{id}/comments") public MaintenanceService.View comment(@PathVariable Long id, @Valid @RequestBody MaintenanceService.Comment c, Authentication a) { return maintenance.comment(id, current(a), c); }

 private AppUser current(Authentication a) { return users.findByEmail(a.getName()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)); }
}
