package in.rentmove.api.security;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.AuditLog;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Sign-in sessions: a short-lived JWT the browser sends as a bearer token, and a long-lived refresh token kept in an
 * HttpOnly, SameSite=Strict cookie that script on the page cannot read. Refresh tokens rotate on every use; see V31.
 */
@Service
public class SessionTokens {
 public static final String COOKIE = "rentmove_refresh";
 /** Two tabs refreshing at the same moment both present the same token; that is not theft. */
 static final Duration REUSE_GRACE = Duration.ofSeconds(30);

 public record Issued(String accessToken, String refreshToken) {}
 public record Refreshed(AppUser user, String provider, Issued issued) {}
 enum Decision { ROTATE, GRACE, REUSED, DEAD }

 private static final SecureRandom RANDOM = new SecureRandom();
 private final JwtEncoder jwt; private final JdbcTemplate jdbc; private final UserRepository users; private final AuditLog audit;
 private final MeterRegistry meters; private final Duration accessTtl, refreshTtl; private final boolean secureCookie;

 public SessionTokens(JwtEncoder jwt, JdbcTemplate jdbc, UserRepository users, AuditLog audit, MeterRegistry meters,
                      @Value("${app.auth.access-minutes:15}") long accessMinutes, @Value("${app.auth.refresh-days:30}") long refreshDays,
                      @Value("${app.auth.secure-cookie:false}") boolean secureCookie) {
  this.jwt = jwt; this.jdbc = jdbc; this.users = users; this.audit = audit; this.meters = meters;
  this.accessTtl = Duration.ofMinutes(accessMinutes); this.refreshTtl = Duration.ofDays(refreshDays); this.secureCookie = secureCookie;
 }

 /** Starts a new session (a new refresh-token family) after a successful sign-in. */
 public Issued start(AppUser user, String provider) { return issue(user, provider, UUID.randomUUID()); }

 public String accessToken(AppUser user) {
  Instant now = Instant.now();
  JwtClaimsSet claims = JwtClaimsSet.builder().issuer("rentmove").issuedAt(now).expiresAt(now.plus(accessTtl))
    .subject(user.email).claim("roles", List.of(user.role.name())).build();
  return jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
 }

 /** Exchanges a refresh token for a new pair. Empty when the token is unknown, expired, revoked or replayed. */
 @Transactional
 public Optional<Refreshed> refresh(String raw) {
  if (raw == null || raw.isBlank() || raw.length() > 100) return Optional.empty();
  record Row(long id, long userId, UUID family, String provider, Instant expires, Instant used, Instant revoked) {}
  List<Row> rows = jdbc.query("SELECT id, user_id, family, provider, expires_at, used_at, revoked_at FROM refresh_tokens WHERE token_hash = ? FOR UPDATE",
    (rs, i) -> new Row(rs.getLong(1), rs.getLong(2), rs.getObject(3, UUID.class), rs.getString(4), rs.getTimestamp(5).toInstant(),
      instant(rs.getTimestamp(6)), instant(rs.getTimestamp(7))), hash(raw));
  if (rows.isEmpty()) return Optional.empty();
  Row r = rows.get(0);
  Optional<AppUser> user = users.findById(r.userId());
  switch (decide(Instant.now(), r.expires(), r.used(), r.revoked())) {
   case DEAD -> { return Optional.empty(); }
   case REUSED -> {
    // A token that was already exchanged has come back: someone else may hold a copy. End the whole session.
    jdbc.update("UPDATE refresh_tokens SET revoked_at = now() WHERE family = ? AND revoked_at IS NULL", r.family());
    meters.counter("rentmove.auth.refresh_reuse").increment();
    audit.record("auth.refresh_reuse", r.userId(), user.map(u -> u.email).orElse(null), "session", r.family().toString(),
      "A used refresh token was presented again; every token in this session was revoked");
    return Optional.empty();
   }
   case ROTATE -> jdbc.update("UPDATE refresh_tokens SET used_at = now() WHERE id = ?", r.id());
   case GRACE -> { }
  }
  return user.map(u -> new Refreshed(u, r.provider(), issue(u, r.provider(), r.family())));
 }

 /** Signs out: revokes every refresh token in the session the given token belongs to. Returns the user, if known. */
 @Transactional
 public Optional<Long> revoke(String raw) {
  if (raw == null || raw.isBlank() || raw.length() > 100) return Optional.empty();
  List<Long> user = jdbc.queryForList("""
    UPDATE refresh_tokens SET revoked_at = now() WHERE family = (SELECT family FROM refresh_tokens WHERE token_hash = ?)
       AND revoked_at IS NULL RETURNING user_id""", Long.class, hash(raw));
  return user.stream().findFirst();
 }

 /** Signs a user out on every device. */
 public int revokeAll(long userId) {
  return jdbc.update("UPDATE refresh_tokens SET revoked_at = now() WHERE user_id = ? AND revoked_at IS NULL", userId);
 }

 /** Removes tokens that expired over a week ago (kept briefly so a late replay is still recognised). */
 public int prune() { return jdbc.update("DELETE FROM refresh_tokens WHERE expires_at < now() - interval '7 days'"); }

 public ResponseCookie cookie(String refreshToken) {
  return ResponseCookie.from(COOKIE, refreshToken).httpOnly(true).secure(secureCookie).sameSite("Strict").path("/api/auth")
    .maxAge(refreshTtl).build();
 }
 public ResponseCookie clearCookie() {
  return ResponseCookie.from(COOKIE, "").httpOnly(true).secure(secureCookie).sameSite("Strict").path("/api/auth").maxAge(0).build();
 }

 static Decision decide(Instant now, Instant expires, Instant used, Instant revoked) {
  if (revoked != null || !now.isBefore(expires)) return Decision.DEAD;
  if (used == null) return Decision.ROTATE;
  return now.isBefore(used.plus(REUSE_GRACE)) ? Decision.GRACE : Decision.REUSED;
 }

 static String hash(String raw) {
  try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8))); }
  catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
 }

 private Issued issue(AppUser user, String provider, UUID family) {
  byte[] bytes = new byte[32]; RANDOM.nextBytes(bytes);
  String refresh = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  jdbc.update("INSERT INTO refresh_tokens(user_id, token_hash, family, provider, expires_at) VALUES (?,?,?,?,?)",
    user.id, hash(refresh), family, provider, Timestamp.from(Instant.now().plus(refreshTtl)));
  return new Issued(accessToken(user), refresh);
 }
 private static Instant instant(Timestamp t) { return t == null ? null : t.toInstant(); }
}
