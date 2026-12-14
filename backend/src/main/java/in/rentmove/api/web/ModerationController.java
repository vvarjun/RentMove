package in.rentmove.api.web;

import in.rentmove.api.repo.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Admin moderation of listings. Listings are published immediately; an administrator can FLAG one to hide it
 * from search and the public detail page, and APPROVE it again later. Access is restricted to ADMIN in SecurityConfig.
 * The owner is emailed by a database trigger (see V19), so no mail code is needed here.
 */
@RestController
@RequestMapping("/api/admin/properties")
public class ModerationController {
  public record Item(Long id, String title, String city, String ownerName, String status,
                     String moderationStatus, String moderationReason, Instant moderatedAt) {}
  public record FlagRequest(String reason) {}

  private static final Set<String> FILTERS = Set.of("ALL", "FLAGGED", "APPROVED");
  private static final String SELECT =
      "select p.id, p.title, p.city, u.name as owner_name, p.status, p.moderation_status, p.moderation_reason, p.moderated_at "
          + "from properties p join app_users u on u.id = p.owner_id ";

  private final JdbcTemplate jdbc;
  private final UserRepository users;

  public ModerationController(JdbcTemplate jdbc, UserRepository users) {
    this.jdbc = jdbc;
    this.users = users;
  }

  private static Item map(java.sql.ResultSet rs) throws java.sql.SQLException {
    java.sql.Timestamp at = rs.getTimestamp("moderated_at");
    return new Item(rs.getLong("id"), rs.getString("title"), rs.getString("city"), rs.getString("owner_name"),
        rs.getString("status"), rs.getString("moderation_status"), rs.getString("moderation_reason"),
        at == null ? null : at.toInstant());
  }

  @GetMapping
  public List<Item> list(@RequestParam(defaultValue = "ALL") String moderation,
                         @RequestParam(defaultValue = "0") int page,
                         @RequestParam(defaultValue = "50") int size) {
    if (!FILTERS.contains(moderation)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "moderation must be ALL, FLAGGED or APPROVED");
    }
    if (page < 0 || page > 10000 || size < 1 || size > 100) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page must be 0-10000 and size must be 1-100");
    }
    return jdbc.query(SELECT + "where (? = 'ALL' or p.moderation_status = ?) "
            + "order by (p.moderation_status = 'FLAGGED') desc, p.created_at desc, p.id desc limit ? offset ?",
        (rs, n) -> map(rs), moderation, moderation, size, (long) page * size);
  }

  @PostMapping("/{id}/flag")
  public Item flag(@PathVariable Long id, @RequestBody FlagRequest body, Authentication auth) {
    String reason = body == null || body.reason() == null ? "" : body.reason().trim();
    if (reason.length() < 3 || reason.length() > 500) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give a reason of 3 to 500 characters");
    }
    return moderate(id, "FLAGGED", reason, auth);
  }

  @PostMapping("/{id}/approve")
  public Item approve(@PathVariable Long id, Authentication auth) {
    return moderate(id, "APPROVED", null, auth);
  }

  private Item moderate(Long id, String status, String reason, Authentication auth) {
    Long adminId = users.findByEmail(auth.getName())
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)).id;
    int changed = jdbc.update(
        "update properties set moderation_status = ?, moderation_reason = ?, moderated_at = now(), moderated_by = ? where id = ?",
        status, reason, adminId, id);
    if (changed == 0) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Property not found");
    }
    return jdbc.queryForObject(SELECT + "where p.id = ?", (rs, n) -> map(rs), id);
  }
}
