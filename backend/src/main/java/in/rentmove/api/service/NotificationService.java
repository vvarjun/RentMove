package in.rentmove.api.service;

import in.rentmove.api.model.AppUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * The bell: every email RentMove queues for a registered user is also listed in the app, so nothing depends on
 * the email arriving. Recording one must never break the action behind it, so failures are logged, not thrown.
 */
@Service
public class NotificationService {
 private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
 public record Item(Long id, String kind, String title, String body, String link, Instant createdAt, boolean read) {}
 public record Inbox(int unread, List<Item> items) {}

 private final JdbcTemplate jdbc;
 public NotificationService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

 /** Adds the in-app copy of an email, if the address belongs to a user. Idempotent on the email's dedupe key. */
 public void fromEmail(String kind, String email, String subject, String body, String dedupeKey) {
  try {
   jdbc.update("""
     INSERT INTO notifications(user_id, kind, title, body, link, dedupe_key)
     SELECT id, ?, ?, ?, ?, ? FROM app_users WHERE lower(email) = lower(?)
     ON CONFLICT (dedupe_key) DO NOTHING""",
     cut(kind, 40), cut(subject, 200), cut(NotificationRules.summary(body), 400), NotificationRules.link(kind), cut(dedupeKey, 120), email);
  } catch (RuntimeException e) {
   log.warn("Could not record notification {}: {}", dedupeKey, e.toString());
  }
 }

 public Inbox inbox(AppUser user, int limit) {
  Integer unread = jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? AND read_at IS NULL", Integer.class, user.id);
  List<Item> items = jdbc.query("SELECT id, kind, title, body, link, created_at, read_at IS NOT NULL FROM notifications "
    + "WHERE user_id = ? ORDER BY id DESC LIMIT ?", (rs, i) -> new Item(rs.getLong(1), rs.getString(2), rs.getString(3),
    rs.getString(4), rs.getString(5), rs.getTimestamp(6).toInstant(), rs.getBoolean(7)), user.id, limit);
  return new Inbox(unread == null ? 0 : unread, items);
 }

 public int unread(AppUser user) {
  Integer n = jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? AND read_at IS NULL", Integer.class, user.id);
  return n == null ? 0 : n;
 }

 public void markRead(AppUser user, Long id) {
  jdbc.update("UPDATE notifications SET read_at = now() WHERE id = ? AND user_id = ? AND read_at IS NULL", id, user.id);
 }

 public void markAllRead(AppUser user) {
  jdbc.update("UPDATE notifications SET read_at = now() WHERE user_id = ? AND read_at IS NULL", user.id);
 }

 private static String cut(String s, int max) { return s == null || s.length() <= max ? s : s.substring(0, max); }
}
