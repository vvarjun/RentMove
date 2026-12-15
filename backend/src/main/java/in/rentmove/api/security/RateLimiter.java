package in.rentmove.api.security;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Token buckets kept in memory, one per rule and key (an IP address, account or user). A bucket holds up to
 * {@code capacity} requests and refills evenly over {@code window}, so bursts are allowed but the long-run rate is
 * capped. Limits are per instance: with several API instances, each enforces them separately.
 */
public final class RateLimiter {
 public record Rule(String name, int capacity, Duration window) {
  double perMilli() { return capacity / (double) window.toMillis(); }
 }

 private static final class Bucket { double tokens; long updated; Bucket(double t, long now) { tokens = t; updated = now; } }

 private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
 private final AtomicInteger calls = new AtomicInteger();

 /** Takes one request from the bucket. Returns 0 when allowed, otherwise the seconds until one is available. */
 public long tryAcquire(Rule rule, String key, long nowMillis) {
  if (calls.incrementAndGet() % 1000 == 0) prune(nowMillis);
  Bucket b = buckets.computeIfAbsent(rule.name() + '|' + key, k -> new Bucket(rule.capacity(), nowMillis));
  synchronized (b) {
   b.tokens = Math.min(rule.capacity(), b.tokens + Math.max(0, nowMillis - b.updated) * rule.perMilli());
   b.updated = nowMillis;
   if (b.tokens >= 1) { b.tokens -= 1; return 0; }
   return Math.max(1, (long) Math.ceil((1 - b.tokens) / rule.perMilli() / 1000));
  }
 }

 /** Seconds until a request would be allowed, without taking one. 0 when allowed now. */
 public long peek(Rule rule, String key, long nowMillis) {
  Bucket b = buckets.get(rule.name() + '|' + key);
  if (b == null) return 0;
  synchronized (b) {
   double tokens = Math.min(rule.capacity(), b.tokens + Math.max(0, nowMillis - b.updated) * rule.perMilli());
   return tokens >= 1 ? 0 : Math.max(1, (long) Math.ceil((1 - tokens) / rule.perMilli() / 1000));
  }
 }

 int size() { return buckets.size(); }

 /** Forgets buckets idle long enough to have refilled; they would start full anyway. */
 void prune(long nowMillis) {
  buckets.entrySet().removeIf(e -> nowMillis - e.getValue().updated > Duration.ofHours(6).toMillis());
 }
}
