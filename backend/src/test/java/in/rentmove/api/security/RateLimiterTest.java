package in.rentmove.api.security;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class RateLimiterTest {
 private static final RateLimiter.Rule FIVE_PER_MINUTE = new RateLimiter.Rule("t", 5, Duration.ofMinutes(1));

 @Test void allowsABurstThenMakesYouWait() {
  RateLimiter l = new RateLimiter();
  for (int i = 0; i < 5; i++) assertEquals(0, l.tryAcquire(FIVE_PER_MINUTE, "a", 1_000));
  assertEquals(12, l.tryAcquire(FIVE_PER_MINUTE, "a", 1_000), "one request refills every 12 seconds");
  assertEquals(0, l.tryAcquire(FIVE_PER_MINUTE, "b", 1_000), "keys are independent");
 }

 @Test void refillsOverTimeButNotPastCapacity() {
  RateLimiter l = new RateLimiter();
  for (int i = 0; i < 5; i++) l.tryAcquire(FIVE_PER_MINUTE, "a", 0);
  assertEquals(0, l.tryAcquire(FIVE_PER_MINUTE, "a", 12_000));
  assertTrue(l.tryAcquire(FIVE_PER_MINUTE, "a", 12_000) > 0);
  // A day later the bucket is full again, but holds no more than five.
  long later = Duration.ofDays(1).toMillis();
  for (int i = 0; i < 5; i++) assertEquals(0, l.tryAcquire(FIVE_PER_MINUTE, "a", later));
  assertTrue(l.tryAcquire(FIVE_PER_MINUTE, "a", later) > 0);
 }

 @Test void peekingDoesNotUseTheAllowance() {
  RateLimiter l = new RateLimiter();
  for (int i = 0; i < 10; i++) assertEquals(0, l.peek(FIVE_PER_MINUTE, "a", 0));
  for (int i = 0; i < 5; i++) l.tryAcquire(FIVE_PER_MINUTE, "a", 0);
  assertEquals(12, l.peek(FIVE_PER_MINUTE, "a", 0));
  assertEquals(0, l.peek(FIVE_PER_MINUTE, "a", 12_000));
 }

 @Test void forgetsIdleBuckets() {
  RateLimiter l = new RateLimiter();
  l.tryAcquire(FIVE_PER_MINUTE, "a", 0);
  l.prune(Duration.ofHours(7).toMillis());
  assertEquals(0, l.size());
 }

 @Test void routesAndWaitsReadNaturally() {
  assertEquals(RateLimits.LOGIN_IP, RateLimitFilter.rule("/api/auth/login"));
  assertEquals(RateLimits.UPLOAD_USER, RateLimitFilter.rule("/api/uploads/images"));
  assertNull(RateLimitFilter.rule("/api/auth/logout"));
  assertEquals("1 second", RateLimits.humanWait(1));
  assertEquals("2 minutes", RateLimits.humanWait(61));
 }
}
