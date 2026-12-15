package in.rentmove.api.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

import static in.rentmove.api.security.SessionTokens.Decision.*;
import static org.junit.jupiter.api.Assertions.*;

class SessionTokensTest {
 private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z"), LATER = NOW.plusSeconds(86_400);

 @Test void aRefreshTokenWorksOnceThenCountsAsReuse() {
  assertEquals(ROTATE, SessionTokens.decide(NOW, LATER, null, null));
  assertEquals(GRACE, SessionTokens.decide(NOW, LATER, NOW.minusSeconds(5), null), "another tab refreshing at the same moment");
  assertEquals(REUSED, SessionTokens.decide(NOW, LATER, NOW.minusSeconds(60), null));
  assertEquals(DEAD, SessionTokens.decide(NOW, LATER, null, NOW.minusSeconds(1)), "revoked");
  assertEquals(DEAD, SessionTokens.decide(NOW, NOW, null, null), "expired");
 }

 @Test void onlyTheHashIsStored() {
  String h = SessionTokens.hash("abc");
  assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", h);
  assertEquals(64, h.length());
 }

 @Test void metricsNeedTheTokenOrALocalRequest() {
  MetricsAccess open = new MetricsAccess(""), locked = new MetricsAccess("s3cret");
  MockHttpServletRequest local = new MockHttpServletRequest(); local.setRemoteAddr("127.0.0.1");
  MockHttpServletRequest remote = new MockHttpServletRequest(); remote.setRemoteAddr("203.0.113.9");
  assertTrue(open.allowed(local));
  assertFalse(open.allowed(remote));
  assertFalse(locked.allowed(local), "with a token set, even local requests must send it");
  remote.addHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString("prometheus:s3cret".getBytes(StandardCharsets.UTF_8)));
  assertTrue(locked.allowed(remote));
  MockHttpServletRequest wrong = new MockHttpServletRequest();
  wrong.addHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString("prometheus:guess".getBytes(StandardCharsets.UTF_8)));
  assertFalse(locked.allowed(wrong));
 }
}
