package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.security.RateLimits;
import in.rentmove.api.security.SessionTokens;
import in.rentmove.api.service.AuditLog;
import in.rentmove.api.service.DemoDataSeeder;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.Optional;

/**
 * Password sign-in and sessions. Each response carries a 15-minute access token in the body and sets the refresh
 * token as an HttpOnly cookie scoped to /api/auth; the browser calls /refresh when the access token expires.
 */
@RestController @RequestMapping("/api/auth") public class AuthController {
 public record Register(@NotBlank @Size(max = 120) String name, @Email @NotBlank String email, @NotBlank @Size(min = 8, max = 72) String password, @NotNull AppUser.Role role) {}
 public record Login(@Email @NotBlank String email, @NotBlank @Size(max = 72) String password) {}
 public record Token(String token, String name, String role, String email, String provider) {}

 private final UserRepository users; private final PasswordEncoder passwords; private final SessionTokens sessions;
 private final RateLimits limits; private final AuditLog audit; private final MeterRegistry meters; private final boolean demoData;
 /** Compared against when the email is unknown, so a wrong email takes as long as a wrong password. */
 private final String dummyHash;

 public AuthController(UserRepository users, PasswordEncoder passwords, SessionTokens sessions, RateLimits limits, AuditLog audit, MeterRegistry meters,
                       @org.springframework.beans.factory.annotation.Value("${app.demo-data:false}") boolean demoData) {
  this.users = users; this.passwords = passwords; this.sessions = sessions; this.limits = limits; this.audit = audit; this.meters = meters;
  this.demoData = demoData;
  this.dummyHash = passwords.encode("not-a-real-password-" + System.nanoTime());
 }

 @PostMapping("/register") public ResponseEntity<Token> register(@Valid @RequestBody Register r) {
  if (r.role() == AppUser.Role.ADMIN) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Admin signup disabled");
  String email = r.email().toLowerCase(Locale.ROOT);
  if (users.existsByEmail(email)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
  AppUser u = new AppUser(); u.name = r.name().trim(); u.email = email; u.passwordHash = passwords.encode(r.password()); u.role = r.role();
  u = users.save(u);
  audit.record("auth.register", u.id, u.email, "user", String.valueOf(u.id), "Signed up as " + u.role);
  return signedIn(u, "PASSWORD");
 }

 @PostMapping("/login") public ResponseEntity<Token> login(@Valid @RequestBody Login r) {
  String email = r.email().toLowerCase(Locale.ROOT);
  // Wrong passwords for one account are limited however many addresses they come from. The shared demo
  // accounts are exempt while demo data is on, so one visitor cannot lock the others out.
  boolean limited = !(demoData && DemoDataSeeder.isDemoAccount(email));
  long wait = limited ? limits.peek(RateLimits.LOGIN_ACCOUNT, email) : 0;
  if (wait > 0) {
   audit.record("auth.rate_limited", null, email, "rule", RateLimits.LOGIN_ACCOUNT.name(), "Too many sign-in attempts for this account");
   throw new RateLimits.Limited(wait);
  }
  Optional<AppUser> found = users.findByEmail(email);
  boolean ok = passwords.matches(r.password(), found.map(u -> u.passwordHash).orElse(dummyHash)) && found.isPresent();
  meters.counter("rentmove.auth.logins", "outcome", ok ? "success" : "failure").increment();
  if (!ok) {
   if (limited) limits.check(RateLimits.LOGIN_ACCOUNT, email);
   audit.record("auth.login_failed", null, email, found.isPresent() ? "user" : null, found.map(u -> String.valueOf(u.id)).orElse(null),
     found.isPresent() ? "Wrong password" : "No account with this email");
   throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
  }
  AppUser u = found.get();
  audit.record("auth.login", u.id, u.email, "user", String.valueOf(u.id), null);
  return signedIn(u, "PASSWORD");
 }

 public record DemoAccount(String email, String name, String role, String shows) {}
 public record DemoInfo(boolean enabled, String password, java.util.List<DemoAccount> accounts) {}

 /** The shared demo accounts, offered on the login page while demo data is on (never in prod; see ProductionSecurityChecks). */
 @GetMapping("/demo") public DemoInfo demo() {
  if (!demoData) return new DemoInfo(false, null, java.util.List.of());
  return new DemoInfo(true, DemoDataSeeder.PASSWORD, java.util.List.of(
    new DemoAccount(DemoDataSeeder.OWNER_EMAIL, "Meera Nair", "Owner", "Listings, rent roll, reports, tax and repairs"),
    new DemoAccount(DemoDataSeeder.TENANT_EMAIL, "Arun Menon", "Tenant", "Rent with late fees, deposit, repairs and saved searches"),
    new DemoAccount(DemoDataSeeder.ADMIN_EMAIL, "Rahul Varma", "Admin", "Moderation, owner verification and the audit log")));
 }

 /** Rotates the refresh cookie and returns a new access token. */
 @PostMapping("/refresh") public ResponseEntity<Token> refresh(@CookieValue(name = SessionTokens.COOKIE, required = false) String cookie) {
  return sessions.refresh(cookie).map(r -> ResponseEntity.ok()
     .header(HttpHeaders.SET_COOKIE, sessions.cookie(r.issued().refreshToken()).toString())
     .body(new Token(r.issued().accessToken(), r.user().name, r.user().role.name(), r.user().email, r.provider())))
   .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).header(HttpHeaders.SET_COOKIE, sessions.clearCookie().toString()).build());
 }

 @PostMapping("/logout") public ResponseEntity<Void> logout(@CookieValue(name = SessionTokens.COOKIE, required = false) String cookie) {
  sessions.revoke(cookie).ifPresent(id -> audit.record("auth.logout", id, null, "user", String.valueOf(id), null));
  return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, sessions.clearCookie().toString()).build();
 }

 /** Used by Google sign-in too, so both kinds of session behave the same. */
 ResponseEntity<Token> signedIn(AppUser u, String provider) {
  SessionTokens.Issued t = sessions.start(u, provider);
  return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, sessions.cookie(t.refreshToken()).toString())
    .body(new Token(t.accessToken(), u.name, u.role.name(), u.email, provider));
 }
}
