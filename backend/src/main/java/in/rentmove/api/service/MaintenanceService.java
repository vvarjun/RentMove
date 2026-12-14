package in.rentmove.api.service;

import in.rentmove.api.model.*;
import in.rentmove.api.model.MaintenanceRequest.Status;
import in.rentmove.api.repo.*;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * Maintenance requests on an active tenancy. Either party raises one; the owner starts and resolves
 * the work; the tenant confirms the fix or reopens it. Both can post updates. The other party is
 * emailed at each step.
 */
@Service
public class MaintenanceService {
 public static final int MAX_PHOTOS = 6;
 private static final java.time.format.DateTimeFormatter DAY =
   java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(DepositRules.INDIA);

 public record NewRequest(@NotNull Long agreementId, @NotBlank @Size(max = 120) String title,
                          @NotBlank @Size(max = 2000) String description, @NotNull MaintenanceRequest.Category category,
                          @NotNull MaintenanceRequest.Priority priority, @Size(max = MAX_PHOTOS) List<String> photos) {}
 public record Change(@NotNull Status status, @Size(max = 1000) String comment, @Size(max = 120) String vendorName,
                      @Size(max = 20) String vendorPhone, LocalDate visitOn, @DecimalMin("0") BigDecimal cost,
                      MaintenanceRequest.Payer costBorneBy) {}
 public record Comment(@NotBlank @Size(max = 1000) String body) {}
 public record UpdateView(Long id, String authorName, boolean mine, String body, String fromStatus, String toStatus, Instant at) {}
 public record View(Long id, Long agreementId, String propertyTitle, String ownerName, String tenantName, String myRole,
                    String raisedByName, boolean raisedByMe, String title, String description, String category,
                    String priority, String status, List<String> photos, String vendorName, String vendorPhone,
                    LocalDate visitOn, BigDecimal cost, String costBorneBy, Instant createdAt, Instant respondBy,
                    boolean overdue, Instant startedAt, Instant resolvedAt, Instant closedAt, List<String> allowedStatuses,
                    List<UpdateView> updates) {}

 private final AgreementRepository agreements;
 private final MaintenanceRequestRepository requests;
 private final OutboxService outbox;
 private final PrivatePhotos privatePhotos;
 private final org.springframework.jdbc.core.JdbcTemplate jdbc;

 public MaintenanceService(AgreementRepository agreements, MaintenanceRequestRepository requests, OutboxService outbox,
                           PrivatePhotos privatePhotos, org.springframework.jdbc.core.JdbcTemplate jdbc) {
  this.agreements = agreements; this.requests = requests; this.outbox = outbox; this.privatePhotos = privatePhotos; this.jdbc = jdbc;
 }

 /**
  * Reminds the owner about requests still open past the response target (once when it passes, then again at each
  * further target period, at most three times) and tells the tenant the owner was reminded the first time.
  */
 @Transactional public int remindOverdue(Instant now) {
  int sent = 0;
  // Raise times come from the database: an entity created in this transaction has no created_at loaded yet.
  Map<Long, Instant> raised = new HashMap<>();
  jdbc.query("SELECT id, created_at FROM maintenance_requests WHERE status = 'OPEN'", rs -> { raised.put(rs.getLong(1), rs.getTimestamp(2).toInstant()); });
  for (MaintenanceRequest m : requests.findByStatus(MaintenanceRequest.Status.OPEN)) {
   Instant raisedAt = raised.get(m.id);
   int stage = MaintenanceRules.overdueStage(m.status, raisedAt, m.priority, now);
   if (stage == 0) continue;
   Agreement a = m.agreement;
   String target = switch (m.priority) { case URGENT -> "1 day"; case HIGH -> "3 days"; case NORMAL -> "7 days"; case LOW -> "14 days"; };
   if (outbox.email("MAINTENANCE_OVERDUE", a.owner.email, (stage > 1 ? "Still waiting: " : "Response overdue: ") + m.title,
     hello(a.owner.name) + "\"" + m.title + "\" at " + a.property.title + " was raised by " + m.raisedBy.name + " on "
       + DAY.format(raisedAt) + " and has not been started. RentMove's response target for a "
       + m.priority.name().toLowerCase(Locale.ROOT) + " priority request is " + target + ".\n\nOpen the Repairs page in RentMove to "
       + "assign someone, set a visit date and mark it in progress, or reply to explain the delay.",
     "MNT:" + m.id + ":OVERDUE:" + stage)) sent++;
   AppUser tenant = a.owner.id.equals(m.raisedBy.id) ? a.tenant : m.raisedBy;
   if (stage == 1 && outbox.email("MAINTENANCE_OVERDUE", tenant.email, "We have reminded the owner: " + m.title,
     hello(tenant.name) + "Your request \"" + m.title + "\" has passed RentMove's " + target + " response target, so we have "
       + "reminded " + a.owner.name + ". If the problem is a safety risk, contact the owner by phone as well.",
     "MNT:" + m.id + ":OVERDUE:1:TENANT")) sent++;
  }
  return sent;
 }

 @Transactional public List<View> list(AppUser user) {
  return requests.findForUser(user.id).stream().map(m -> view(m, user)).toList();
 }

 @Transactional public View get(Long id, AppUser user) { return view(find(id, user), user); }

 @Transactional public View create(AppUser user, NewRequest r) {
  Agreement a = agreements.findById(r.agreementId()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agreement not found"));
  if (!a.owner.id.equals(user.id) && !a.tenant.id.equals(user.id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not part of this agreement");
  if (a.status != Agreement.Status.ACTIVE) throw bad("Maintenance requests are for active tenancies");
  List<String> photos = photos(r.photos());
  MaintenanceRequest m = new MaintenanceRequest();
  m.agreement = a; m.raisedBy = user; m.title = r.title().trim(); m.description = r.description().trim();
  m.category = r.category(); m.priority = r.priority(); m.photos = photos.isEmpty() ? null : String.join("\n", photos);
  m = requests.save(m);
  AppUser other = other(a, user);
  outbox.email("MAINTENANCE_RAISED", other.email,
    (m.priority == MaintenanceRequest.Priority.URGENT ? "URGENT maintenance: " : "Maintenance request: ") + m.title,
    hello(other.name) + user.name + " raised a " + m.priority.name().toLowerCase(Locale.ROOT) + " priority "
      + label(m.category) + " request for \"" + a.property.title + "\":\n\n" + m.title + "\n" + m.description
      + (a.owner.id.equals(other.id)
          ? "\n\nRentMove's suggested response time for this priority is " + days(m.priority) + ". Open the Maintenance page to start the work."
          : "\n\nYou can follow it on the Maintenance page."),
    "MNT:" + m.id + ":RAISED");
  return view(m, user);
 }

 @Transactional public View change(Long id, AppUser user, Change c) {
  MaintenanceRequest m = find(id, user);
  MaintenanceRules.Actor actor = actor(m, user);
  Status from = m.status, to = c.status();
  Instant now = Instant.now();
  if (!MaintenanceRules.allowed(from, to, actor, m.raisedBy.id.equals(user.id), m.resolvedAt, now))
   throw bad(refusal(from, to, actor, m));
  String comment = trim(c.comment());
  boolean reopen = from == Status.RESOLVED && to == Status.IN_PROGRESS;
  if (reopen && (comment == null || comment.length() < 5)) throw bad("Say what is still wrong (at least 5 characters)");
  if (actor == MaintenanceRules.Actor.OWNER && (to == Status.IN_PROGRESS || to == Status.RESOLVED)) {
   if (c.vendorName() != null) m.vendorName = trim(c.vendorName());
   if (c.vendorPhone() != null) {
    String p = trim(c.vendorPhone());
    if (p != null && !p.matches("^[+0-9 ()-]{6,20}$")) throw bad("Enter a valid phone number for the vendor");
    m.vendorPhone = p;
   }
   if (c.visitOn() != null) {
    if (c.visitOn().isBefore(DepositService.today().minusDays(30))) throw bad("The visit date is too far in the past");
    m.visitOn = c.visitOn();
   }
   if (to == Status.RESOLVED) {
    if (c.costBorneBy() != null && c.cost() == null) throw bad("Enter the cost to say who bears it");
    if (c.cost() != null) { m.cost = DepositRules.money(c.cost()); m.costBorneBy = c.costBorneBy() == null ? MaintenanceRequest.Payer.OWNER : c.costBorneBy(); }
   }
  }
  m.status = to; m.updatedAt = now;
  if (to == Status.IN_PROGRESS && m.startedAt == null) m.startedAt = now;
  if (to == Status.RESOLVED) m.resolvedAt = now;
  if (reopen) m.resolvedAt = null;
  if (to == Status.CLOSED || to == Status.CANCELLED) m.closedAt = now;
  MaintenanceUpdate u = update(m, user, comment);
  u.fromStatus = from; u.toStatus = to;
  m = requests.saveAndFlush(m);
  notifyChange(m, user, from, to, comment);
  return view(m, user);
 }

 @Transactional public View comment(Long id, AppUser user, Comment c) {
  MaintenanceRequest m = find(id, user);
  if (m.status == Status.CLOSED || m.status == Status.CANCELLED) throw bad("This request is closed");
  update(m, user, c.body().trim());
  m.updatedAt = Instant.now();
  m = requests.saveAndFlush(m);
  MaintenanceUpdate last = m.updates.get(m.updates.size() - 1);
  AppUser other = other(m.agreement, user);
  outbox.email("MAINTENANCE_COMMENT", other.email, "Update on maintenance: " + m.title,
    hello(other.name) + user.name + " wrote about \"" + m.title + "\" (" + m.agreement.property.title + "):\n\n" + last.body
      + "\n\nReply on the Maintenance page in RentMove.",
    "MNT:" + m.id + ":C:" + last.id);
  return view(m, user);
 }

 // ------------------------------------------------------------------ helpers
 private void notifyChange(MaintenanceRequest m, AppUser by, Status from, Status to, String comment) {
  AppUser other = other(m.agreement, by);
  String what = switch (to) {
   case IN_PROGRESS -> from == Status.RESOLVED ? "reopened" : "started work on";
   case RESOLVED -> "marked as fixed";
   case CLOSED -> "closed";
   case CANCELLED -> "cancelled";
   case OPEN -> "updated";
  };
  StringBuilder b = new StringBuilder(hello(other.name)).append(by.name).append(' ').append(what)
    .append(" the maintenance request \"").append(m.title).append("\" for \"").append(m.agreement.property.title).append("\".");
  if (to == Status.IN_PROGRESS && from == Status.OPEN) {
   if (m.vendorName != null) b.append("\nVendor: ").append(m.vendorName).append(m.vendorPhone == null ? "" : " (" + m.vendorPhone + ")");
   if (m.visitOn != null) b.append("\nVisit planned: ").append(m.visitOn);
  }
  if (to == Status.RESOLVED) {
   if (m.cost != null) b.append("\nCost: Rs. ").append(m.cost.toPlainString()).append(", borne by ").append(m.costBorneBy.name().toLowerCase(Locale.ROOT));
   b.append("\n\nIf it is fixed, confirm it on the Maintenance page. If not, reopen it and say what is still wrong. ")
    .append("If you do neither within 7 days, the owner can close it.");
  }
  if (comment != null) b.append("\n\nComment: ").append(comment);
  outbox.email("MAINTENANCE_" + to.name(), other.email, "Maintenance " + what + ": " + m.title, b.toString(),
    "MNT:" + m.id + ":" + to.name() + ":" + m.updatedAt.toEpochMilli());
 }

 private MaintenanceUpdate update(MaintenanceRequest m, AppUser user, String body) {
  MaintenanceUpdate u = new MaintenanceUpdate();
  u.request = m; u.author = user; u.body = body;
  m.updates.add(u);
  return u;
 }

 private MaintenanceRequest find(Long id, AppUser user) {
  MaintenanceRequest m = requests.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Request not found"));
  if (!m.agreement.owner.id.equals(user.id) && !m.agreement.tenant.id.equals(user.id))
   throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Request not found");
  return m;
 }

 private static MaintenanceRules.Actor actor(MaintenanceRequest m, AppUser user) {
  return m.agreement.owner.id.equals(user.id) ? MaintenanceRules.Actor.OWNER : MaintenanceRules.Actor.TENANT;
 }

 private static String refusal(Status from, Status to, MaintenanceRules.Actor actor, MaintenanceRequest m) {
  if (to == Status.CLOSED && from == Status.RESOLVED && actor == MaintenanceRules.Actor.OWNER)
   return "The tenant has 7 days to confirm the fix; you can close it after " + m.resolvedAt.plus(MaintenanceRules.CONFIRM_WINDOW).atZone(DepositRules.INDIA).toLocalDate();
  if (to == Status.CANCELLED) return "Only the person who raised it can cancel it, and only before work starts";
  return "A request that is " + from.name().replace('_', ' ').toLowerCase(Locale.ROOT) + " cannot be moved to "
    + to.name().replace('_', ' ').toLowerCase(Locale.ROOT) + " by the " + actor.name().toLowerCase(Locale.ROOT);
 }

 private static List<String> photos(List<String> in) {
  List<String> out = in == null ? List.of() : in;
  if (out.size() > MAX_PHOTOS) throw bad("At most " + MAX_PHOTOS + " photos");
  for (String p : out) if (!InspectionService.validPhoto(p)) throw bad("Photos must be uploaded through RentMove");
  return out.stream().map(PrivatePhotos::canonical).toList();
 }

 private View view(MaintenanceRequest m, AppUser user) {
  Agreement a = m.agreement;
  MaintenanceRules.Actor actor = actor(m, user);
  boolean raisedByMe = m.raisedBy.id.equals(user.id);
  Instant now = Instant.now();
  List<String> allowed = Arrays.stream(Status.values())
    .filter(s -> s != m.status && MaintenanceRules.allowed(m.status, s, actor, raisedByMe, m.resolvedAt, now)).map(Enum::name).toList();
  Instant created = m.createdAt == null ? now : m.createdAt;
  return new View(m.id, a.id, a.property.title, a.owner.name, a.tenant.name, actor.name(), m.raisedBy.name, raisedByMe,
    m.title, m.description, m.category.name(), m.priority.name(), m.status.name(),
    m.photos == null ? List.of() : privatePhotos.sign(List.of(m.photos.split("\n"))), m.vendorName, m.vendorPhone, m.visitOn, m.cost,
    m.costBorneBy == null ? null : m.costBorneBy.name(), created, MaintenanceRules.respondBy(created, m.priority),
    MaintenanceRules.overdue(m.status, created, m.priority, now), m.startedAt, m.resolvedAt, m.closedAt, allowed,
    m.updates.stream().map(u -> new UpdateView(u.id, u.author.name, u.author.id.equals(user.id), u.body,
      u.fromStatus == null ? null : u.fromStatus.name(), u.toStatus == null ? null : u.toStatus.name(),
      u.createdAt == null ? now : u.createdAt)).toList());
 }

 private static AppUser other(Agreement a, AppUser me) { return a.owner.id.equals(me.id) ? a.tenant : a.owner; }
 private static String label(MaintenanceRequest.Category c) {
  return c == MaintenanceRequest.Category.LEAK_DAMP ? "leak or damp" : c.name().replace('_', ' ').toLowerCase(Locale.ROOT);
 }
 private static String days(MaintenanceRequest.Priority p) {
  long d = MaintenanceRules.responseTarget(p).toDays();
  return d == 1 ? "1 day" : d + " days";
 }
 private static String trim(String s) { return s == null || s.isBlank() ? null : s.trim(); }
 private static String hello(String name) { return "Hello" + (name == null || name.isBlank() ? "" : " " + name.trim()) + ",\n\n"; }
 private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
}
