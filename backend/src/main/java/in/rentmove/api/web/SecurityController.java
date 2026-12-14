package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.security.SessionTokens;
import in.rentmove.api.service.AuditLog;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** Signing out everywhere, and the admin view of the audit log. */
@RestController @RequestMapping("/api")
public class SecurityController {
 public record AuditPage(List<AuditLog.Event> events, Long nextBefore, int failedSignInsLast24h) {}

 private final SessionTokens sessions; private final AuditLog audit; private final UserRepository users;
 public SecurityController(SessionTokens sessions, AuditLog audit, UserRepository users) { this.sessions = sessions; this.audit = audit; this.users = users; }

 /** Ends every session of the signed-in user. Access tokens already issued still work until they expire (15 minutes). */
 @PostMapping("/account/sign-out-everywhere") public ResponseEntity<Void> signOutEverywhere(Authentication a) {
  AppUser u = users.findByEmail(a.getName()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
  int n = sessions.revokeAll(u.id);
  audit.record("auth.sign_out_everywhere", u.id, u.email, "user", String.valueOf(u.id), n + " session token(s) revoked");
  return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, sessions.clearCookie().toString()).build();
 }

 @GetMapping("/admin/audit") public AuditPage audit(@RequestParam(defaultValue = "ALL") AuditLog.Kind kind,
                                                    @RequestParam(required = false) Long before, @RequestParam(defaultValue = "50") int limit) {
  int size = Math.max(1, Math.min(AuditLog.MAX_PAGE, limit));
  List<AuditLog.Event> events = audit.list(kind, before, size);
  return new AuditPage(events, events.size() == size ? events.get(events.size() - 1).id() : null,
    audit.failedSince(Instant.now().minus(Duration.ofHours(24))));
 }
}
