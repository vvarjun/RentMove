package in.rentmove.api.security;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;

/**
 * The application's limits. nginx already caps raw request rates per IP; these cover what it cannot see:
 * guesses against one account from many addresses, and how much one signed-in user may upload.
 */
@Component
public class RateLimits {
 public static final RateLimiter.Rule LOGIN_IP = new RateLimiter.Rule("login-ip", 20, Duration.ofMinutes(10));
 /** Failed sign-ins only: signing in successfully never uses up the allowance. */
 public static final RateLimiter.Rule LOGIN_ACCOUNT = new RateLimiter.Rule("login-account", 8, Duration.ofMinutes(15));
 public static final RateLimiter.Rule SIGNUP_IP = new RateLimiter.Rule("signup-ip", 5, Duration.ofHours(1));
 public static final RateLimiter.Rule REFRESH_IP = new RateLimiter.Rule("refresh-ip", 60, Duration.ofMinutes(10));
 public static final RateLimiter.Rule UPLOAD_USER = new RateLimiter.Rule("upload-user", 60, Duration.ofHours(1));
 public static final RateLimiter.Rule ENQUIRY_USER = new RateLimiter.Rule("enquiry-user", 20, Duration.ofHours(1));

 /** A 429 carrying Retry-After, which the API error handler copies onto the response. */
 public static class Limited extends ResponseStatusException {
  private final long retryAfter;
  public Limited(long retryAfterSeconds) {
   super(HttpStatus.TOO_MANY_REQUESTS, "Too many attempts. Try again in " + humanWait(retryAfterSeconds) + ".");
   this.retryAfter = retryAfterSeconds;
  }
  public long retryAfter() { return retryAfter; }
  @Override public HttpHeaders getHeaders() { HttpHeaders h = new HttpHeaders(); h.set(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfter)); return h; }
 }

 private final RateLimiter limiter = new RateLimiter();
 private final boolean enabled; private final MeterRegistry meters;
 public RateLimits(@Value("${app.rate-limits.enabled:true}") boolean enabled, MeterRegistry meters) { this.enabled = enabled; this.meters = meters; }

 /** Returns 0 when allowed, otherwise seconds to wait (and counts the rejection). */
 public long check(RateLimiter.Rule rule, String key) {
  if (!enabled) return 0;
  long wait = limiter.tryAcquire(rule, key, System.currentTimeMillis());
  if (wait > 0) meters.counter("rentmove.ratelimit.rejected", "rule", rule.name()).increment();
  return wait;
 }

 /** Seconds to wait before the next request under this rule, without counting one. */
 public long peek(RateLimiter.Rule rule, String key) {
  return enabled ? limiter.peek(rule, key, System.currentTimeMillis()) : 0;
 }

 public void enforce(RateLimiter.Rule rule, String key) {
  long wait = check(rule, key);
  if (wait > 0) throw new Limited(wait);
 }

 static String humanWait(long s) {
  if (s < 60) return s + (s == 1 ? " second" : " seconds");
  long m = (s + 59) / 60;
  return m + (m == 1 ? " minute" : " minutes");
 }
}
