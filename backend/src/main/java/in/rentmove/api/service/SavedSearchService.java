package in.rentmove.api.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.rentmove.api.model.AppUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Saved searches, and the daily email of new listings that match one. */
@Service
public class SavedSearchService {
 public static final int MAX_PER_USER = 10, MAX_PER_EMAIL = 10;
 public record Save(@Size(max = 120) String name, @NotNull @Valid ListingFilters.Criteria criteria, Boolean alerts) {}
 public record Saved(Long id, String name, ListingFilters.Criteria criteria, boolean alerts, Instant createdAt) {}
 private record Match(Long id, String title, String city, String locality, BigDecimal price, String category) {}

 private static final ObjectMapper JSON = new ObjectMapper();
 private final JdbcTemplate jdbc; private final ListingFilters filters; private final OutboxService outbox; private final String publicUrl;

 public SavedSearchService(JdbcTemplate jdbc, ListingFilters filters, OutboxService outbox, @Value("${app.public-url:http://localhost:4200}") String publicUrl) {
  this.jdbc = jdbc; this.filters = filters; this.outbox = outbox; this.publicUrl = publicUrl.replaceAll("/+$", "");
 }

 public List<Saved> list(AppUser user) {
  return jdbc.query("SELECT id, name, criteria::text, alerts, created_at FROM saved_searches WHERE user_id = ? ORDER BY id DESC",
    (rs, i) -> new Saved(rs.getLong(1), rs.getString(2), read(rs.getString(3)), rs.getBoolean(4), rs.getTimestamp(5).toInstant()), user.id);
 }

 public Saved save(AppUser user, Save s) {
  ListingFilters.Criteria c = s.criteria();
  if (c.empty()) throw bad("Choose at least one filter before saving the search");
  filters.point(c.near(), null, null, c.radiusKm()); // checks the place name and radius
  Integer count = jdbc.queryForObject("SELECT count(*) FROM saved_searches WHERE user_id = ?", Integer.class, user.id);
  if (count != null && count >= MAX_PER_USER) throw new ResponseStatusException(HttpStatus.CONFLICT, "You can keep up to " + MAX_PER_USER + " saved searches. Delete one first.");
  String name = s.name() == null || s.name().isBlank() ? ListingFilters.describe(c) : s.name().trim();
  Long id = jdbc.queryForObject("INSERT INTO saved_searches(user_id, name, criteria, alerts) VALUES (?,?,?::jsonb,?) RETURNING id", Long.class,
    user.id, name.length() > 120 ? name.substring(0, 120) : name, write(c), s.alerts() == null || s.alerts());
  return list(user).stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
 }

 public void setAlerts(AppUser user, Long id, boolean on) {
  if (jdbc.update("UPDATE saved_searches SET alerts = ?, last_alerted_at = CASE WHEN ? THEN now() ELSE last_alerted_at END WHERE id = ? AND user_id = ?",
    on, on, id, user.id) == 0) throw notFound();
 }

 public void delete(AppUser user, Long id) {
  if (jdbc.update("DELETE FROM saved_searches WHERE id = ? AND user_id = ?", id, user.id) == 0) throw notFound();
 }

 /** Emails each user with alerts on about listings approved since their last alert. Returns emails queued. */
 public int sendAlerts(LocalDate today) {
  record Row(Long id, Long userId, String email, String userName, String name, String criteria, Instant since) {}
  List<Row> rows = jdbc.query("""
    SELECT s.id, s.user_id, u.email, u.name, s.name, s.criteria::text, s.last_alerted_at
      FROM saved_searches s JOIN app_users u ON u.id = s.user_id WHERE s.alerts ORDER BY s.id""",
    (rs, i) -> new Row(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getTimestamp(7).toInstant()));
  int sent = 0;
  for (Row r : rows) {
   ListingFilters.Criteria c = read(r.criteria());
   ListingFilters.Point point;
   try { point = filters.point(c.near(), null, null, c.radiusKm()); } catch (ResponseStatusException e) { continue; } // place removed
   StringBuilder sql = new StringBuilder("SELECT p.id, p.title, p.city, p.locality, p.price, p.category FROM properties p "
     + "WHERE p.status = 'ACTIVE' AND p.moderation_status = 'APPROVED' AND p.created_at > ? AND p.owner_id <> ?");
   List<Object> args = new ArrayList<>(List.of(java.sql.Timestamp.from(r.since()), r.userId()));
   ListingFilters.apply(sql, args, c, point);
   sql.append(" ORDER BY p.created_at DESC LIMIT ").append(MAX_PER_EMAIL + 1);
   List<Match> found = jdbc.query(sql.toString(), (rs, i) -> new Match(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
     rs.getBigDecimal(5), rs.getString(6)), args.toArray());
   if (found.isEmpty()) continue;
   StringBuilder body = new StringBuilder("Hello " + r.userName() + ",\n\nNew on RentMove for your saved search \"" + r.name() + "\":\n");
   for (Match m : found.subList(0, Math.min(found.size(), MAX_PER_EMAIL)))
    body.append("\n- ").append(m.title()).append(", ").append(m.locality() == null ? "" : m.locality() + ", ").append(m.city())
      .append(" - Rs ").append(String.format(Locale.ENGLISH, "%,d", m.price().longValue())).append("RENT".equals(m.category()) ? " a month" : "")
      .append("\n  ").append(publicUrl).append("/property/").append(m.id());
   if (found.size() > MAX_PER_EMAIL) body.append("\n\nThere are more; open the search on RentMove to see them all.");
   body.append("\n\nTurn these emails off from your saved searches on the Explore page.");
   String subject = (found.size() > MAX_PER_EMAIL ? MAX_PER_EMAIL + "+" : String.valueOf(found.size())) + " new "
     + (found.size() == 1 ? "listing matches" : "listings match") + " \"" + r.name() + "\"";
   if (outbox.email("SAVED_SEARCH_ALERT", r.email(), subject, body.toString(), "SS:" + r.id() + ":" + today)) sent++;
   jdbc.update("UPDATE saved_searches SET last_alerted_at = now() WHERE id = ?", r.id());
  }
  return sent;
 }

 private static String write(ListingFilters.Criteria c) {
  try { return JSON.writeValueAsString(c); } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
 }
 private static ListingFilters.Criteria read(String s) {
  try { return JSON.readValue(s, ListingFilters.Criteria.class); } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
 }
 private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
 private static ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Saved search not found"); }
}
