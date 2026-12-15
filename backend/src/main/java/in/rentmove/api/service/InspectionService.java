package in.rentmove.api.service;

import in.rentmove.api.model.*;
import in.rentmove.api.repo.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Move-in and move-out condition reports. Either party creates one from a standard checklist, edits it
 * while it is a draft and submits it; the other party then acknowledges it or disputes it with a comment.
 * Submitted reports are not edited, so both sides keep the same record.
 */
@Service
public class InspectionService {
 public static final int MAX_ITEMS = 80, MAX_PHOTOS = 6;
 private static final Pattern PHOTO = Pattern.compile("^/api/uploads/files/[a-f0-9]{32}\\.(jpg|png|webp|gif)$");

 /** Standard checklist for a Kerala house or flat; parties add, rename or remove rows. */
 public static final List<String[]> CHECKLIST = List.of(
   new String[]{"Entrance", "Main door, locks and keys"},
   new String[]{"Living room", "Walls and paint"}, new String[]{"Living room", "Floor"},
   new String[]{"Living room", "Windows and grills"}, new String[]{"Living room", "Fans and lights"},
   new String[]{"Living room", "Switches and sockets"},
   new String[]{"Kitchen", "Counter and sink"}, new String[]{"Kitchen", "Taps and plumbing"},
   new String[]{"Kitchen", "Cabinets"}, new String[]{"Kitchen", "Chimney / exhaust"},
   new String[]{"Bedroom", "Walls and paint"}, new String[]{"Bedroom", "Floor"}, new String[]{"Bedroom", "Wardrobe"},
   new String[]{"Bedroom", "Fans and lights"}, new String[]{"Bedroom", "Windows"},
   new String[]{"Bathroom", "Taps and shower"}, new String[]{"Bathroom", "Toilet and flush"},
   new String[]{"Bathroom", "Tiles"}, new String[]{"Bathroom", "Water heater"},
   new String[]{"Balcony / sit-out", "Floor and railings"},
   new String[]{"Utilities", "Electricity meter (reading in meter notes)"},
   new String[]{"Utilities", "Water supply and motor"}, new String[]{"Utilities", "Inverter / backup"},
   new String[]{"Furnishings", "Furniture and appliances provided"});

 public record ItemInput(@NotBlank @Size(max = 60) String area, @NotBlank @Size(max = 80) String item,
                         @NotNull InspectionItem.Condition condition, @Size(max = 1000) String notes,
                         @Size(max = MAX_PHOTOS) List<String> photos) {}
 public record Save(LocalDate inspectedOn, @Size(max = 500) String meterReadings, @Size(max = 2000) String generalNotes,
                    @NotNull @Size(min = 1, max = MAX_ITEMS) List<@Valid ItemInput> items) {}
 public record Create(@NotNull Long agreementId, @NotNull Inspection.Kind kind, LocalDate inspectedOn) {}
 public record Respond(boolean accept, @Size(max = 1000) String comment) {}
 public record ItemView(Long id, String area, String item, String condition, String notes, List<String> photos) {}
 public record View(Long id, Long agreementId, String propertyTitle, String kind, LocalDate inspectedOn, String status,
                    String createdByName, boolean mine, boolean canEdit, boolean canRespond, String meterReadings,
                    String generalNotes, Instant submittedAt, String responseComment, String respondedByName,
                    Instant respondedAt, List<ItemView> items) {}

 private final AgreementRepository agreements;
 private final InspectionRepository inspections;
 private final OutboxService outbox;
 private final PrivatePhotos privatePhotos;

 public InspectionService(AgreementRepository agreements, InspectionRepository inspections, OutboxService outbox,
                          PrivatePhotos privatePhotos) {
  this.privatePhotos = privatePhotos;
  this.agreements = agreements; this.inspections = inspections; this.outbox = outbox;
 }

 @Transactional public List<View> list(Long agreementId, AppUser user) {
  party(agreementId, user);
  return inspections.findByAgreementIdOrderByKindAsc(agreementId).stream().map(i -> view(i, user)).toList();
 }

 @Transactional public View create(AppUser user, Create r) {
  Agreement a = party(r.agreementId(), user);
  if (a.status != Agreement.Status.ACTIVE && a.status != Agreement.Status.TERMINATED)
   throw bad("Inspections are for active or ended tenancies");
  if (inspections.findByAgreementIdAndKind(a.id, r.kind()).isPresent())
   throw new ResponseStatusException(HttpStatus.CONFLICT, "This tenancy already has a " + label(r.kind()) + " inspection");
  LocalDate on = r.inspectedOn() == null ? DepositService.today() : r.inspectedOn();
  if (on.isAfter(DepositService.today().plusDays(7))) throw bad("The inspection date is too far ahead");
  Inspection i = new Inspection();
  i.agreement = a; i.kind = r.kind(); i.inspectedOn = on; i.createdBy = user;
  int n = 0;
  for (String[] row : CHECKLIST) {
   InspectionItem it = new InspectionItem();
   it.inspection = i; it.sortOrder = n++; it.area = row[0]; it.item = row[1]; it.condition = InspectionItem.Condition.GOOD;
   i.items.add(it);
  }
  return view(inspections.save(i), user);
 }

 /** Replaces the whole draft (date, notes and rows). Creator only. */
 @Transactional public View save(Long id, AppUser user, Save r) {
  Inspection i = editable(id, user);
  if (r.items() == null || r.items().isEmpty()) throw bad("Add at least one row");
  if (r.items().size() > MAX_ITEMS) throw bad("At most " + MAX_ITEMS + " rows");
  if (r.inspectedOn() != null) {
   if (r.inspectedOn().isAfter(DepositService.today().plusDays(7))) throw bad("The inspection date is too far ahead");
   i.inspectedOn = r.inspectedOn();
  }
  i.meterReadings = trim(r.meterReadings()); i.generalNotes = trim(r.generalNotes());
  i.items.clear();
  int n = 0;
  for (ItemInput in : r.items()) {
   List<String> photos = in.photos() == null ? List.of() : in.photos();
   if (photos.size() > MAX_PHOTOS) throw bad("At most " + MAX_PHOTOS + " photos per row");
   for (String p : photos) if (!validPhoto(p)) throw bad("Photos must be uploaded through RentMove");
   photos = photos.stream().map(PrivatePhotos::canonical).toList();
   InspectionItem it = new InspectionItem();
   it.inspection = i; it.sortOrder = n++; it.area = in.area().trim(); it.item = in.item().trim(); it.condition = in.condition();
   it.notes = trim(in.notes()); it.photos = photos.isEmpty() ? null : String.join("\n", photos);
   i.items.add(it);
  }
  return view(inspections.save(i), user);
 }

 @Transactional public View submit(Long id, AppUser user) {
  Inspection i = editable(id, user);
  if (i.items.isEmpty()) throw bad("Add at least one row");
  i.status = Inspection.Status.SUBMITTED; i.submittedAt = Instant.now();
  AppUser other = other(i.agreement, user);
  long problems = i.items.stream().filter(it -> it.condition == InspectionItem.Condition.DAMAGED || it.condition == InspectionItem.Condition.MISSING).count();
  outbox.email("INSPECTION_SUBMITTED", other.email, capital(label(i.kind)) + " inspection to review: " + i.agreement.property.title,
    hello(other.name) + user.name + " submitted the " + label(i.kind) + " inspection for \"" + i.agreement.property.title
      + "\" (dated " + i.inspectedOn + ", " + i.items.size() + " items, " + problems + " marked damaged or missing).\n\n"
      + "Check it on the Deposits page in RentMove and acknowledge it, or dispute it with your comments.",
    "INSP:" + i.id + ":SUBMITTED");
  return view(inspections.save(i), user);
 }

 @Transactional public View respond(Long id, AppUser user, Respond r) {
  Inspection i = find(id);
  party(i.agreement.id, user);
  if (i.createdBy.id.equals(user.id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The other party responds to this inspection");
  if (i.status != Inspection.Status.SUBMITTED) throw bad("This inspection is not waiting for a response");
  String comment = trim(r.comment());
  if (!r.accept() && (comment == null || comment.length() < 5)) throw bad("Say what you disagree with (at least 5 characters)");
  i.status = r.accept() ? Inspection.Status.ACKNOWLEDGED : Inspection.Status.DISPUTED;
  i.responseComment = comment; i.respondedBy = user; i.respondedAt = Instant.now();
  outbox.email(r.accept() ? "INSPECTION_ACKNOWLEDGED" : "INSPECTION_DISPUTED", i.createdBy.email,
    capital(label(i.kind)) + " inspection " + (r.accept() ? "acknowledged" : "disputed") + ": " + i.agreement.property.title,
    hello(i.createdBy.name) + user.name + (r.accept() ? " acknowledged" : " disputed") + " the " + label(i.kind)
      + " inspection for \"" + i.agreement.property.title + "\"." + (comment == null ? "" : "\n\nComment: " + comment),
    "INSP:" + i.id + ":RESPONSE");
  return view(inspections.save(i), user);
 }

 @Transactional public void delete(Long id, AppUser user) { inspections.delete(editable(id, user)); }

 /** The report as a PDF, for either party to keep with the agreement. */
 @Transactional public byte[] pdf(Long id, AppUser user) {
  Inspection i = find(id);
  Agreement a = party(i.agreement.id, user);
  SimplePdf pdf = new SimplePdf("RentMove " + label(i.kind) + " inspection #" + i.id + " - agreement #" + a.id);
  pdf.title(capital(label(i.kind)) + " inspection" + (i.status == Inspection.Status.DRAFT ? " (draft)" : ""));
  pdf.fields("Property", a.property.title + ", " + a.property.city,
    "Owner", a.owner.name, "Tenant", a.tenant.name,
    "Inspection date", String.valueOf(i.inspectedOn),
    "Prepared by", i.createdBy.name + (i.submittedAt == null ? "" : ", submitted " + DATE_TIME.format(i.submittedAt)),
    "Status", switch (i.status) {
     case DRAFT -> "Draft, not yet submitted";
     case SUBMITTED -> "Submitted, waiting for the other party";
     case ACKNOWLEDGED -> "Acknowledged by " + name(i.respondedBy) + " on " + DATE_TIME.format(i.respondedAt);
     case DISPUTED -> "Disputed by " + name(i.respondedBy) + " on " + DATE_TIME.format(i.respondedAt);
    });
  if (i.meterReadings != null) pdf.heading("Meter readings").paragraph(i.meterReadings);
  pdf.heading("Condition by item");
  pdf.table(new String[]{"Area", "Item", "Condition", "Notes", "Photos"}, new float[]{80, 125, 60, 190, 40},
    i.items.stream().map(it -> new String[]{it.area, it.item, conditionLabel(it.condition), it.notes == null ? "" : it.notes,
      it.photos == null ? "" : String.valueOf(it.photos.split("\n").length)}).toList(), false, false, false, false, true);
  if (i.generalNotes != null) pdf.heading("General notes").paragraph(i.generalNotes);
  if (i.responseComment != null) pdf.heading("Response from " + name(i.respondedBy)).paragraph(i.responseComment);
  pdf.gap(12).small("Photos are kept in RentMove and can be viewed on the Deposits page. This report records the condition "
    + "both parties saw on the date above; it is evidence for the deposit settlement, not a legal valuation.");
  return pdf.bytes();
 }

 private static final java.time.format.DateTimeFormatter DATE_TIME =
   java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a").withZone(DepositRules.INDIA);
 private static String name(AppUser u) { return u == null ? "the other party" : u.name; }
 private static String conditionLabel(InspectionItem.Condition c) {
  return switch (c) { case GOOD -> "Good"; case FAIR -> "Fair"; case DAMAGED -> "Damaged"; case MISSING -> "Missing"; case NOT_APPLICABLE -> "N/A"; };
 }

 // ------------------------------------------------------------------ helpers
 /** A photo uploaded through RentMove, in its stored form or as a signed private link. */
 public static boolean validPhoto(String url) { String c = PrivatePhotos.canonical(url); return c != null && PHOTO.matcher(c).matches(); }

 private Inspection find(Long id) {
  return inspections.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Inspection not found"));
 }
 private Inspection editable(Long id, AppUser user) {
  Inspection i = find(id);
  party(i.agreement.id, user);
  if (!i.createdBy.id.equals(user.id)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the person who started this inspection can edit it");
  if (i.status != Inspection.Status.DRAFT) throw bad("A submitted inspection cannot be changed");
  return i;
 }
 private Agreement party(Long agreementId, AppUser user) {
  Agreement a = agreements.findById(agreementId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agreement not found"));
  if (!a.owner.id.equals(user.id) && !a.tenant.id.equals(user.id))
   throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not part of this agreement");
  return a;
 }
 private static AppUser other(Agreement a, AppUser me) { return a.owner.id.equals(me.id) ? a.tenant : a.owner; }

 private View view(Inspection i, AppUser user) {
  boolean mine = i.createdBy.id.equals(user.id);
  return new View(i.id, i.agreement.id, i.agreement.property.title, i.kind.name(), i.inspectedOn, i.status.name(),
    i.createdBy.name, mine, mine && i.status == Inspection.Status.DRAFT, !mine && i.status == Inspection.Status.SUBMITTED,
    i.meterReadings, i.generalNotes, i.submittedAt, i.responseComment, i.respondedBy == null ? null : i.respondedBy.name,
    i.respondedAt, i.items.stream().map(it -> new ItemView(it.id, it.area, it.item, it.condition.name(), it.notes,
      it.photos == null ? List.of() : privatePhotos.sign(List.of(it.photos.split("\n"))))).toList());
 }

 static String label(Inspection.Kind k) { return k == Inspection.Kind.MOVE_IN ? "move-in" : "move-out"; }
 private static String capital(String s) { return Character.toUpperCase(s.charAt(0)) + s.substring(1); }
 private static String trim(String s) { return s == null || s.isBlank() ? null : s.trim(); }
 private static String hello(String name) { return "Hello" + (name == null || name.isBlank() ? "" : " " + name.trim()) + ",\n\n"; }
 private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
}
