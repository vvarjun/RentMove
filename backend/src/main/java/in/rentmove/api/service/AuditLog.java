package in.rentmove.api.service;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Append-only record of sign-ins, token misuse, rate limiting and admin changes (table audit_events, V31). */
@Service
public class AuditLog {
 public record Event(Long id, Instant at, String actorEmail, String action, String targetType, String targetId, String ip, String detail) {}
 /** Filters for the admin view: everything, sign-in events, problems only, or admin changes. */
 public enum Kind { ALL, AUTH, PROBLEMS, ADMIN }
 public static final int MAX_PAGE = 100;

 private final JdbcTemplate jdbc;
 public AuditLog(JdbcTemplate jdbc) { this.jdbc = jdbc; }

 /**
  * Writes in its own transaction, so the entry stays even when the request that caused it fails (a wrong password)
  * and does not depend on the caller's transaction committing.
  */
 @Transactional(propagation = Propagation.REQUIRES_NEW)
 public void record(String action, Long actorId, String actorEmail, String targetType, String targetId, String detail) {
  jdbc.update("""
    INSERT INTO audit_events(actor_id, actor_email, action, target_type, target_id, ip, detail)
    VALUES (COALESCE(?, (SELECT id FROM app_users WHERE email = ?)), COALESCE(?, (SELECT email FROM app_users WHERE id = ?)), ?, ?, ?, ?, ?)""",
    actorId, actorEmail, cut(actorEmail, 255), actorId, action, targetType, cut(targetId, 64), clientIp(), cut(detail, 500));
 }

 public List<Event> list(Kind kind, Long beforeId, int limit) {
  StringBuilder sql = new StringBuilder("SELECT id, at, actor_email, action, target_type, target_id, ip, detail FROM audit_events WHERE true");
  List<Object> args = new ArrayList<>();
  switch (kind) {
   case AUTH -> sql.append(" AND action LIKE 'auth.%'");
   case PROBLEMS -> sql.append(" AND action IN ('auth.login_failed', 'auth.refresh_reuse', 'auth.rate_limited')");
   case ADMIN -> sql.append(" AND action LIKE 'admin.%'");
   case ALL -> { }
  }
  if (beforeId != null) { sql.append(" AND id < ?"); args.add(beforeId); }
  sql.append(" ORDER BY id DESC LIMIT ?"); args.add(Math.max(1, Math.min(MAX_PAGE, limit)));
  return jdbc.query(sql.toString(), (rs, i) -> new Event(rs.getLong(1), rs.getTimestamp(2).toInstant(), rs.getString(3), rs.getString(4),
    rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8)), args.toArray());
 }

 /** Counts recent failed sign-ins, shown on the admin page. */
 public int failedSince(Instant since) {
  Integer n = jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE action = 'auth.login_failed' AND at >= ?", Integer.class, Timestamp.from(since));
  return n == null ? 0 : n;
 }

 private static String clientIp() {
  if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a)) return null;
  HttpServletRequest r = a.getRequest();
  return cut(r.getRemoteAddr(), 45);
 }
 private static String cut(String s, int n) { return s == null || s.length() <= n ? s : s.substring(0, n); }
}
