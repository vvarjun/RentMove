package in.rentmove.api.service;

import in.rentmove.api.model.Agreement;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.AgreementRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.*;

/**
 * The document vault: files the two parties to an agreement keep together, such as ID proof, the police
 * verification form, receipts and NOCs. Files sit in the private agreement store and are served only through
 * the API to the owner and tenant. Removing a document hides it; the stored file is kept for the record.
 */
@Service
public class DocumentService {
 public static final int MAX_BYTES = 5 * 1024 * 1024;
 public static final List<String> KINDS = List.of("ID_PROOF", "POLICE_VERIFICATION", "RENT_RECEIPT", "UTILITY_BILL", "NOC", "INSURANCE", "OTHER");

 public record Doc(Long id, Long agreementId, String kind, String title, String contentType, int sizeBytes, String sha256,
                   String uploadedByName, boolean mine, Instant createdAt) {}
 public record Folder(Long agreementId, String propertyTitle, String otherParty, String myRole, String agreementStatus, List<Doc> documents) {}
 public record File(byte[] bytes, String contentType, String filename) {}

 private final JdbcTemplate jdbc;
 private final AgreementRepository agreements;
 private final PrivateAgreementStore store;
 private final OutboxService outbox;

 public DocumentService(JdbcTemplate jdbc, AgreementRepository agreements, PrivateAgreementStore store, OutboxService outbox) {
  this.jdbc = jdbc; this.agreements = agreements; this.store = store; this.outbox = outbox;
 }

 /** One folder per agreement the user is party to (cancelled ones left out), newest first. */
 public List<Folder> folders(AppUser user) {
  Map<Long, List<Doc>> docs = new HashMap<>();
  jdbc.query(SELECT + " WHERE d.deleted_at IS NULL AND (a.owner_id = ? OR a.tenant_id = ?) ORDER BY d.id DESC", rs -> {
   Doc d = doc(rs, user); docs.computeIfAbsent(d.agreementId(), k -> new ArrayList<>()).add(d);
  }, user.id, user.id, user.id);
  return jdbc.query("""
    SELECT a.id, p.title, CASE WHEN a.owner_id = ? THEN t.name ELSE o.name END, CASE WHEN a.owner_id = ? THEN 'OWNER' ELSE 'TENANT' END, a.status
      FROM agreements a JOIN properties p ON p.id = a.property_id JOIN app_users o ON o.id = a.owner_id JOIN app_users t ON t.id = a.tenant_id
     WHERE (a.owner_id = ? OR a.tenant_id = ?) AND a.status <> 'CANCELLED' ORDER BY a.id DESC""",
    (rs, i) -> new Folder(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), docs.getOrDefault(rs.getLong(1), List.of())),
    user.id, user.id, user.id, user.id);
 }

 public Doc upload(Long agreementId, AppUser user, String kind, String title, String originalName, byte[] bytes) {
  Agreement a = party(agreementId, user);
  if (a.status == Agreement.Status.CANCELLED) throw bad("This agreement was cancelled");
  if (kind == null || !KINDS.contains(kind)) throw bad("Choose what kind of document this is");
  if (bytes == null || bytes.length == 0) throw bad("Choose a file to upload");
  if (bytes.length > MAX_BYTES) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "A document can be at most 5 MB");
  String type = sniff(bytes);
  if (type == null) throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Upload a PDF, JPEG or PNG file");
  if (!store.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Document storage is not configured on this server");
  String name = title == null || title.isBlank() ? baseName(originalName) : title.trim();
  if (name.isBlank()) name = label(kind);
  if (name.length() > 120) name = name.substring(0, 120);
  String key = "documents/agreement-" + a.id + "/" + UUID.randomUUID() + extension(type);
  store.put(key, bytes, type);
  Long id = jdbc.queryForObject("INSERT INTO agreement_documents(agreement_id, uploaded_by, kind, title, storage_key, content_type, size_bytes, sha256) "
    + "VALUES (?,?,?,?,?,?,?,?) RETURNING id", Long.class, a.id, user.id, kind, name, key, type, bytes.length, sha256(bytes));
  AppUser other = a.owner.id.equals(user.id) ? a.tenant : a.owner;
  outbox.email("DOCUMENT_ADDED", other.email, "New document: " + name, "Hello " + other.name + ",\n\n" + user.name + " added \"" + name
    + "\" (" + label(kind).toLowerCase(Locale.ROOT) + ") to the documents for " + a.property.title + ". Open Documents in RentMove to view it.",
    "DOC:" + id + ":ADDED");
  return find(id, user);
 }

 public File download(Long id, AppUser user) {
  var row = jdbc.query("SELECT d.storage_key, d.content_type, d.title, a.owner_id, a.tenant_id FROM agreement_documents d "
    + "JOIN agreements a ON a.id = d.agreement_id WHERE d.id = ? AND d.deleted_at IS NULL", (rs, i) -> new Object[]{
    rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getLong(5)}, id).stream().findFirst().orElseThrow(DocumentService::notFound);
  if (!user.id.equals(row[3]) && !user.id.equals(row[4])) throw notFound(); // same answer as missing
  String type = (String) row[1];
  String safe = ((String) row[2]).replaceAll("[^A-Za-z0-9 ._-]", "").trim().replace(' ', '-');
  return new File(store.get((String) row[0]), type, (safe.isEmpty() ? "document-" + id : safe) + extension(type));
 }

 public void delete(Long id, AppUser user) {
  if (jdbc.update("UPDATE agreement_documents SET deleted_at = now() WHERE id = ? AND uploaded_by = ? AND deleted_at IS NULL", id, user.id) == 0)
   throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Only the person who added a document can remove it");
 }

 /** The real type from the file's first bytes; the browser's claimed type and the file name are not trusted. */
 static String sniff(byte[] b) {
  if (b.length >= 5 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F' && b[4] == '-') return "application/pdf";
  if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "image/jpeg";
  if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G' && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) return "image/png";
  return null;
 }
 static String label(String kind) {
  return switch (kind) {
   case "ID_PROOF" -> "ID proof"; case "POLICE_VERIFICATION" -> "Police verification"; case "RENT_RECEIPT" -> "Rent receipt";
   case "UTILITY_BILL" -> "Utility bill"; case "NOC" -> "NOC"; case "INSURANCE" -> "Insurance"; default -> "Document";
  };
 }

 private static final String SELECT = "SELECT d.id, d.agreement_id, d.kind, d.title, d.content_type, d.size_bytes, d.sha256, u.name, d.uploaded_by = ?, d.created_at "
   + "FROM agreement_documents d JOIN agreements a ON a.id = d.agreement_id JOIN app_users u ON u.id = d.uploaded_by";
 private Doc find(Long id, AppUser user) {
  return jdbc.query(SELECT + " WHERE d.id = ?", (rs, i) -> doc(rs, user), user.id, id).stream().findFirst().orElseThrow(DocumentService::notFound);
 }
 private static Doc doc(java.sql.ResultSet rs, AppUser user) throws java.sql.SQLException {
  return new Doc(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getInt(6), rs.getString(7),
    rs.getString(8), rs.getBoolean(9), rs.getTimestamp(10).toInstant());
 }
 private Agreement party(Long id, AppUser user) {
  Agreement a = agreements.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agreement not found"));
  if (!a.owner.id.equals(user.id) && !a.tenant.id.equals(user.id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Agreement not found");
  return a;
 }
 private static String baseName(String n) {
  if (n == null) return "";
  n = n.replace('\\', '/'); n = n.substring(n.lastIndexOf('/') + 1);
  int dot = n.lastIndexOf('.');
  return (dot > 0 ? n.substring(0, dot) : n).replaceAll("[\\p{Cntrl}]", "").trim();
 }
 private static String extension(String type) { return switch (type) { case "application/pdf" -> ".pdf"; case "image/png" -> ".png"; default -> ".jpg"; }; }
 private static String sha256(byte[] b) {
  try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)); }
  catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
 }
 private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
 private static ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found"); }
}
