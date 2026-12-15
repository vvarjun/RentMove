package in.rentmove.api.service;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class PrivatePhotosTest {
 private static final String NAME = "0123456789abcdef0123456789abcdef.jpg", PLAIN = "/api/uploads/files/" + NAME;
 private static final Pattern SIGNED = Pattern.compile("^/api/uploads/private/" + Pattern.quote(NAME) + "\\?exp=(\\d+)&sig=([a-f0-9]{64})$");
 private static final Instant NOW = Instant.parse("2027-01-10T08:20:00Z");

 private static PrivatePhotos at(Instant now, String secret) {
  return new PrivatePhotos(null, secret, Clock.fixed(now, ZoneOffset.UTC));
 }

 @Test void signedLinksVerifyUntilTheyExpire() {
  Matcher m = SIGNED.matcher(at(NOW, "s").sign(PLAIN));
  assertTrue(m.matches());
  long exp = Long.parseLong(m.group(1));
  assertTrue(exp - NOW.getEpochSecond() >= PrivatePhotos.TTL_SECONDS);
  assertEquals(0, exp % 3600, "rounded to the hour so a page reload reuses the cached image");
  assertTrue(at(NOW, "s").verify(NAME, exp, m.group(2)));
  assertFalse(at(Instant.ofEpochSecond(exp + 1), "s").verify(NAME, exp, m.group(2)), "expired");
  assertFalse(at(NOW, "other").verify(NAME, exp, m.group(2)), "different secret");
  assertFalse(at(NOW, "s").verify(NAME, exp + 3600, m.group(2)), "expiry cannot be extended");
  assertFalse(at(NOW, "s").verify("ffffffffffffffffffffffffffffffff.jpg", exp, m.group(2)), "signature is per photo");
 }

 @Test void canonicalFormIsWhatIsStored() {
  String signed = at(NOW, "s").sign(PLAIN);
  assertEquals(PLAIN, PrivatePhotos.canonical(PLAIN));
  assertEquals(PLAIN, PrivatePhotos.canonical(signed));
  assertNull(PrivatePhotos.canonical("https://example.com/x.jpg"));
  assertNull(PrivatePhotos.canonical("/api/uploads/private/" + NAME + "?exp=1&sig=zz"));
  assertEquals("https://example.com/x.jpg", at(NOW, "s").sign("https://example.com/x.jpg"), "non-RentMove links are left alone");
 }
}
