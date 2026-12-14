package in.rentmove.api.service;

import in.rentmove.api.model.Property;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

/**
 * The listing filters shared by search and saved-search alerts, so an alert matches exactly what the search showed.
 * Appends to a query over {@code properties p}.
 */
@Component
public class ListingFilters {
 public static final int DEFAULT_RADIUS_KM = 10, MAX_RADIUS_KM = 100;

 /** What a search asks for. {@code near} is a place name from {@code kerala_places}. */
 public record Criteria(@Size(max = 80) String city, Property.Category category, Property.PropertyType type,
                        @DecimalMin("0") BigDecimal maxPrice, Property.StayType stayType, @Size(max = 80) String near,
                        @Min(1) @Max(MAX_RADIUS_KM) Integer radiusKm) {
  public boolean empty() { return blank(city) && category == null && type == null && maxPrice == null && stayType == null && blank(near); }
 }
 public record Point(double latitude, double longitude, int radiusKm, String label) {}
 public record Place(String name, String district) {}

 private final JdbcTemplate jdbc;
 public ListingFilters(JdbcTemplate jdbc) { this.jdbc = jdbc; }

 public List<Place> places() {
  return jdbc.query("SELECT name, district FROM kerala_places ORDER BY name", (rs, i) -> new Place(rs.getString(1), rs.getString(2)));
 }

 /** The centre and radius for a "near" search: a known place name, or coordinates (from "near me"). Null when neither. */
 public Point point(String near, Double lat, Double lng, Integer radiusKm) {
  int r = radiusKm == null ? DEFAULT_RADIUS_KM : radiusKm;
  if (r < 1 || r > MAX_RADIUS_KM) throw bad("Choose a distance from 1 to " + MAX_RADIUS_KM + " km");
  if (lat != null || lng != null) {
   if (lat == null || lng == null || lat < 6 || lat > 37 || lng < 68 || lng > 98) throw bad("That location is outside India");
   return new Point(lat, lng, r, "your location");
  }
  if (blank(near)) return null;
  return jdbc.query("SELECT name, latitude, longitude FROM kerala_places WHERE lower(name) = lower(?)",
    (rs, i) -> new Point(rs.getDouble(2), rs.getDouble(3), r, rs.getString(1)), near.trim()).stream().findFirst()
    .orElseThrow(() -> bad("Choose a place from the list, such as Kakkanad or Thrissur"));
 }

 /** Adds the filters (and the radius, when {@code point} is set) as AND clauses. */
 public static void apply(StringBuilder sql, List<Object> args, Criteria c, Point point) {
  if (!blank(c.city())) {
   sql.append(" and lower(p.city) like ? escape '!'");
   args.add("%" + c.city().trim().toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
  }
  if (c.category() != null) { sql.append(" and p.category=?"); args.add(c.category().name()); }
  if (c.type() != null) { sql.append(" and p.property_type=?"); args.add(c.type().name()); }
  if (c.maxPrice() != null) { sql.append(" and p.price<=?"); args.add(c.maxPrice()); }
  if (c.stayType() != null) { sql.append(" and p.category='RENT' and p.property_type <> 'PLOT' and p.stay_type in (?, 'BOTH')"); args.add(c.stayType().name()); }
  if (point != null) {
   sql.append(" and p.location is not null and ST_DWithin(p.location, ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography, ?)");
   args.add(point.longitude()); args.add(point.latitude()); args.add(point.radiusKm() * 1000.0);
  }
 }

 /** Distance in metres from the point, for ORDER BY or SELECT. Adds its two arguments. */
 public static String distance(List<Object> args, Point point) {
  args.add(point.longitude()); args.add(point.latitude());
  return "ST_Distance(p.location, ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography)";
 }

 /** A short description of the search, used as a saved search's default name and in alert emails. */
 public static String describe(Criteria c) {
  StringBuilder s = new StringBuilder();
  s.append(c.type() == null ? "Homes" : switch (c.type()) { case APARTMENT -> "Apartments"; case HOUSE -> "Houses"; case ROOM -> "Rooms"; case PLOT -> "Plots"; });
  s.append(c.category() == Property.Category.SALE ? " for sale" : c.category() == Property.Category.RENT ? " for rent" : "");
  if (c.stayType() == Property.StayType.SHORT_TERM) s.append(" (short stays)");
  if (c.stayType() == Property.StayType.LONG_TERM) s.append(" (long-term)");
  if (!blank(c.near())) s.append(" within ").append(c.radiusKm() == null ? DEFAULT_RADIUS_KM : c.radiusKm()).append(" km of ").append(c.near().trim());
  else if (!blank(c.city())) s.append(" in ").append(c.city().trim());
  if (c.maxPrice() != null) s.append(" up to Rs ").append(String.format(Locale.ENGLISH, "%,d", c.maxPrice().longValue()));
  return s.toString();
 }

 static boolean blank(String s) { return s == null || s.isBlank(); }
 private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
}
