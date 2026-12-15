package in.rentmove.api.service;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.model.MaintenanceRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** An owner's directory of tradespeople, with the repairs each has done for them (matched on phone number). */
@Service
public class VendorService {
 public record Request(@NotBlank @Size(max = 120) String name, @NotNull MaintenanceRequest.Category trade,
                       @NotBlank @Size(max = 20) String phone, @Size(max = 120) String area, @Size(max = 500) String notes) {}
 public record Vendor(Long id, String name, String trade, String phone, String area, String notes, int jobs,
                      BigDecimal totalCost, Instant lastJobAt) {}

 private static final String SELECT = """
   SELECT v.id, v.name, v.trade, v.phone, v.area, v.notes, count(m.id), coalesce(sum(m.cost), 0), max(m.created_at)
     FROM vendors v
     LEFT JOIN maintenance_requests m ON right(regexp_replace(m.vendor_phone, '\\D', '', 'g'), 10) = right(regexp_replace(v.phone, '\\D', '', 'g'), 10)
          AND m.agreement_id IN (SELECT id FROM agreements WHERE owner_id = v.owner_id)
    WHERE v.owner_id = ? %s
    GROUP BY v.id ORDER BY v.trade, lower(v.name)""";

 private final JdbcTemplate jdbc;
 public VendorService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

 public List<Vendor> list(AppUser owner) {
  requireOwner(owner);
  return jdbc.query(SELECT.formatted(""), (rs, i) -> new Vendor(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
    rs.getString(5), rs.getString(6), rs.getInt(7), rs.getBigDecimal(8), rs.getTimestamp(9) == null ? null : rs.getTimestamp(9).toInstant()),
    owner.id);
 }

 public Vendor create(AppUser owner, Request r) {
  requireOwner(owner);
  try {
   Long id = jdbc.queryForObject("INSERT INTO vendors(owner_id, name, trade, phone, area, notes) VALUES (?,?,?,?,?,?) RETURNING id",
     Long.class, owner.id, r.name().trim(), r.trade().name(), phone(r.phone()), blank(r.area()), blank(r.notes()));
   return get(owner, id);
  } catch (DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have a vendor with this phone number"); }
 }

 public Vendor update(AppUser owner, Long id, Request r) {
  requireOwner(owner);
  try {
   int n = jdbc.update("UPDATE vendors SET name = ?, trade = ?, phone = ?, area = ?, notes = ? WHERE id = ? AND owner_id = ?",
     r.name().trim(), r.trade().name(), phone(r.phone()), blank(r.area()), blank(r.notes()), id, owner.id);
   if (n == 0) throw notFound();
   return get(owner, id);
  } catch (DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have a vendor with this phone number"); }
 }

 public void delete(AppUser owner, Long id) {
  requireOwner(owner);
  if (jdbc.update("DELETE FROM vendors WHERE id = ? AND owner_id = ?", id, owner.id) == 0) throw notFound();
 }

 private Vendor get(AppUser owner, Long id) {
  return jdbc.query(SELECT.formatted("AND v.id = ?"), (rs, i) -> new Vendor(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
    rs.getString(5), rs.getString(6), rs.getInt(7), rs.getBigDecimal(8), rs.getTimestamp(9) == null ? null : rs.getTimestamp(9).toInstant()),
    owner.id, id).stream().findFirst().orElseThrow(VendorService::notFound);
 }

 /** Mobile numbers are stored in one format so the same person is not added twice; landlines are kept as typed. */
 static String phone(String input) {
  String p = input.trim();
  var mobile = IndianMobile.normalise(p);
  if (mobile.isPresent()) return IndianMobile.pretty(mobile.get());
  if (!p.matches("^[+0-9 ()-]{6,20}$")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a valid phone number");
  return p;
 }
 private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }
 private static void requireOwner(AppUser u) { if (u.role != AppUser.Role.OWNER) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Owner account required"); }
 private static ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Vendor not found"); }
}
