package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.ListingFilters;
import in.rentmove.api.service.SavedSearchService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Place names for "near" search, saved searches, and admin verification of owners. */
@RestController @RequestMapping("/api")
public class MarketplaceController {
 public record OwnerRow(Long id, String name, String email, int listings, Instant verifiedAt, String verifiedBy, String note) {}
 public record Verify(@Size(max = 300) String note) {}

 private final ListingFilters filters; private final SavedSearchService saved; private final JdbcTemplate jdbc; private final UserRepository users;
 public MarketplaceController(ListingFilters filters, SavedSearchService saved, JdbcTemplate jdbc, UserRepository users) {
  this.filters = filters; this.saved = saved; this.jdbc = jdbc; this.users = users;
 }

 @GetMapping("/places") public List<ListingFilters.Place> places() { return filters.places(); }

 @GetMapping("/saved-searches") public List<SavedSearchService.Saved> mine(Authentication a) { return saved.list(current(a)); }
 @PostMapping("/saved-searches") @ResponseStatus(HttpStatus.CREATED)
 public SavedSearchService.Saved save(@Valid @RequestBody SavedSearchService.Save s, Authentication a) { return saved.save(current(a), s); }
 @PatchMapping("/saved-searches/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
 public void alerts(@PathVariable Long id, @RequestBody Map<String, Boolean> body, Authentication a) {
  if (body.get("alerts") == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Send alerts: true or false");
  saved.setAlerts(current(a), id, body.get("alerts"));
 }
 @DeleteMapping("/saved-searches/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void delete(@PathVariable Long id, Authentication a) { saved.delete(current(a), id); }

 // ---- admin: verified owners (SecurityConfig limits /api/admin/** to admins)
 @GetMapping("/admin/owners") public List<OwnerRow> owners() {
  return jdbc.query("""
    SELECT u.id, u.name, u.email, (SELECT count(*) FROM properties p WHERE p.owner_id = u.id AND p.status = 'ACTIVE'),
           u.verified_at, v.name, u.verification_note
      FROM app_users u LEFT JOIN app_users v ON v.id = u.verified_by WHERE u.role = 'OWNER' ORDER BY u.verified_at NULLS FIRST, u.id""",
    (rs, i) -> new OwnerRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4),
      rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toInstant(), rs.getString(6), rs.getString(7)));
 }
 @PostMapping("/admin/owners/{id}/verify") @ResponseStatus(HttpStatus.NO_CONTENT)
 public void verify(@PathVariable Long id, @Valid @RequestBody Verify v, Authentication a) {
  AppUser admin = current(a);
  if (jdbc.update("UPDATE app_users SET verified_at = now(), verified_by = ?, verification_note = ? WHERE id = ? AND role = 'OWNER'",
    admin.id, v.note() == null || v.note().isBlank() ? null : v.note().trim(), id) == 0)
   throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Owner not found");
 }
 @DeleteMapping("/admin/owners/{id}/verify") @ResponseStatus(HttpStatus.NO_CONTENT) public void unverify(@PathVariable Long id) {
  jdbc.update("UPDATE app_users SET verified_at = NULL, verified_by = NULL, verification_note = NULL WHERE id = ? AND role = 'OWNER'", id);
 }

 private AppUser current(Authentication a) { return users.findByEmail(a.getName()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)); }
}
