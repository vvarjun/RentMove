package in.rentmove.api.config;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Application gauges on top of Spring's own metrics (HTTP latency, JVM, database pool). The emails waiting in the
 * outbox show at a glance whether the notifier worker is keeping up.
 */
@Configuration
public class MetricsConfig {
 public MetricsConfig(MeterRegistry meters, JdbcTemplate jdbc) {
  Gauge.builder("rentmove.outbox.pending", jdbc, j -> count(j, "SELECT count(*) FROM notification_outbox WHERE sent_at IS NULL"))
    .description("Notifications queued but not yet delivered").register(meters);
  Gauge.builder("rentmove.listings.active", jdbc, j -> count(j, "SELECT count(*) FROM properties WHERE status = 'ACTIVE' AND moderation_status = 'APPROVED'"))
    .description("Listings visible in search").register(meters);
 }
 private static double count(JdbcTemplate jdbc, String sql) {
  try { Long n = jdbc.queryForObject(sql, Long.class); return n == null ? 0 : n; } catch (RuntimeException e) { return Double.NaN; }
 }
}
