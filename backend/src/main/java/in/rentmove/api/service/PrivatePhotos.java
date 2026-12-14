package in.rentmove.api.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Signed, expiring links for inspection and repair photos.
 *
 * <p>The database keeps the plain form {@code /api/uploads/files/<name>}. Views hand out
 * {@code /api/uploads/private/<name>?exp=<epoch>&sig=<hmac>} instead, because an {@code <img>} tag cannot send
 * the bearer token. A photo uploaded as private is never served from the public path.
 */
@Service
public class PrivatePhotos {
 /** Links last at least this long; expiry is rounded up to the hour so the same page gives the same link. */
 static final long TTL_SECONDS = 6 * 3600;
 private static final Pattern PLAIN = Pattern.compile("^/api/uploads/files/([a-f0-9]{32}\\.(?:jpg|png|webp|gif))$");
 private static final Pattern SIGNED = Pattern.compile("^/api/uploads/private/([a-f0-9]{32}\\.(?:jpg|png|webp|gif))\\?exp=(\\d{1,12})&sig=([a-f0-9]{64})$");

 private final JdbcTemplate jdbc;
 private final byte[] key;
 private final Clock clock;

 @org.springframework.beans.factory.annotation.Autowired
 public PrivatePhotos(JdbcTemplate jdbc, @Value("${app.jwt-secret}") String secret) {
  this(jdbc, secret, Clock.systemUTC());
 }
 PrivatePhotos(JdbcTemplate jdbc, String secret, Clock clock) {
  this.jdbc = jdbc; this.clock = clock;
  this.key = ("private-photos:" + secret).getBytes(StandardCharsets.UTF_8);
 }

 public void markPrivate(String name, Long userId) {
  jdbc.update("INSERT INTO private_uploads(name, uploaded_by) VALUES (?, ?) ON CONFLICT (name) DO NOTHING", name, userId);
 }

 public boolean isPrivate(String name) {
  Integer n = jdbc.queryForObject("SELECT count(*) FROM private_uploads WHERE name = ?", Integer.class, name);
  return n != null && n > 0;
 }

 /** The stored form of a plain or signed photo link, or null when it is neither. */
 public static String canonical(String url) {
  if (url == null) return null;
  if (PLAIN.matcher(url).matches()) return url;
  Matcher m = SIGNED.matcher(url);
  return m.matches() ? "/api/uploads/files/" + m.group(1) : null;
 }

 /** Signed links for stored photo URLs; anything else is passed through unchanged. */
 public List<String> sign(List<String> urls) { return urls.stream().map(this::sign).toList(); }

 public String sign(String url) {
  Matcher m = url == null ? null : PLAIN.matcher(url);
  if (m == null || !m.matches()) return url;
  long now = clock.instant().getEpochSecond();
  long exp = ((now + TTL_SECONDS) / 3600 + 1) * 3600;
  return "/api/uploads/private/" + m.group(1) + "?exp=" + exp + "&sig=" + mac(m.group(1), exp);
 }

 /** True when the signature matches and the link has not expired. */
 public boolean verify(String name, long exp, String sig) {
  if (sig == null || exp < clock.instant().getEpochSecond()) return false;
  return MessageDigest.isEqual(mac(name, exp).getBytes(StandardCharsets.US_ASCII), sig.getBytes(StandardCharsets.US_ASCII));
 }

 private String mac(String name, long exp) {
  try {
   Mac mac = Mac.getInstance("HmacSHA256");
   mac.init(new SecretKeySpec(key, "HmacSHA256"));
   return HexFormat.of().formatHex(mac.doFinal((name + ":" + exp).getBytes(StandardCharsets.UTF_8)));
  } catch (Exception e) {
   throw new IllegalStateException("HMAC unavailable", e);
  }
 }
}
