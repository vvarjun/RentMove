package in.rentmove.api.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Queues an email in notification_outbox (delivered by the notifier worker), with an in-app copy for the bell. A notification problem
 * must never break the action that caused it, so failures are logged, not thrown.
 */
@Service
public class OutboxService {
 private static final Logger log = LoggerFactory.getLogger(OutboxService.class);
 private final JdbcTemplate jdbc;
 private final NotificationService notifications;
 public OutboxService(JdbcTemplate jdbc, NotificationService notifications) { this.jdbc = jdbc; this.notifications = notifications; }

 /** @return true if queued, false if the key was already used or queuing failed */
 public boolean email(String kind, String to, String subject, String body, String dedupeKey) {
  if (to == null || to.isBlank()) return false;
  try {
   boolean queued = jdbc.update("INSERT INTO notification_outbox(kind,recipient_email,subject,body,dedupe_key) VALUES (?,?,?,?,?) "
     + "ON CONFLICT (dedupe_key) DO NOTHING", cut(kind, 40), cut(to, 200), cut(subject, 200), body, cut(dedupeKey, 120)) == 1;
   if (queued) notifications.fromEmail(kind, to, subject, body, dedupeKey);
   return queued;
  } catch (RuntimeException e) {
   log.warn("Could not queue {} email {}: {}", kind, dedupeKey, e.toString());
   return false;
  }
 }

 private static String cut(String s, int max) { return s.length() <= max ? s : s.substring(0, max); }
}
