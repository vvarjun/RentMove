package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.DocumentService;
import in.rentmove.api.service.NotificationService;
import in.rentmove.api.service.VendorService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** The notification bell, the owner's vendor directory and the per-agreement document vault. */
@RestController @RequestMapping("/api")
public class CommunicationController {
 private final NotificationService notifications; private final VendorService vendors; private final DocumentService documents;
 private final UserRepository users;
 public CommunicationController(NotificationService notifications, VendorService vendors, DocumentService documents, UserRepository users) {
  this.notifications = notifications; this.vendors = vendors; this.documents = documents; this.users = users;
 }

 // notifications
 @GetMapping("/notifications") public NotificationService.Inbox inbox(@RequestParam(defaultValue = "20") int limit, Authentication a) {
  return notifications.inbox(current(a), Math.max(1, Math.min(limit, 100)));
 }
 @GetMapping("/notifications/unread") public Map<String, Integer> unread(Authentication a) { return Map.of("unread", notifications.unread(current(a))); }
 @PostMapping("/notifications/{id}/read") @ResponseStatus(HttpStatus.NO_CONTENT) public void read(@PathVariable Long id, Authentication a) { notifications.markRead(current(a), id); }
 @PostMapping("/notifications/read-all") @ResponseStatus(HttpStatus.NO_CONTENT) public void readAll(Authentication a) { notifications.markAllRead(current(a)); }

 // vendors
 @GetMapping("/vendors") public List<VendorService.Vendor> vendors(Authentication a) { return vendors.list(current(a)); }
 @PostMapping("/vendors") @ResponseStatus(HttpStatus.CREATED) public VendorService.Vendor addVendor(@Valid @RequestBody VendorService.Request r, Authentication a) { return vendors.create(current(a), r); }
 @PutMapping("/vendors/{id}") public VendorService.Vendor updateVendor(@PathVariable Long id, @Valid @RequestBody VendorService.Request r, Authentication a) { return vendors.update(current(a), id, r); }
 @DeleteMapping("/vendors/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void deleteVendor(@PathVariable Long id, Authentication a) { vendors.delete(current(a), id); }

 // documents
 @GetMapping("/documents") public List<DocumentService.Folder> folders(Authentication a) { return documents.folders(current(a)); }
 @PostMapping(value = "/agreements/{id}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE) @ResponseStatus(HttpStatus.CREATED)
 public DocumentService.Doc upload(@PathVariable Long id, @RequestParam String kind, @RequestParam(required = false) String title,
                                   @RequestParam MultipartFile file, Authentication a) throws IOException {
  if (file.getSize() > DocumentService.MAX_BYTES) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "A document can be at most 5 MB");
  return documents.upload(id, current(a), kind, title, file.getOriginalFilename(), file.getBytes());
 }
 @GetMapping("/documents/{id}/file") public ResponseEntity<byte[]> file(@PathVariable Long id, Authentication a) {
  DocumentService.File f = documents.download(id, current(a));
  return ResponseEntity.ok().contentType(MediaType.parseMediaType(f.contentType()))
    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + f.filename() + "\"")
    .header(HttpHeaders.CACHE_CONTROL, "private, no-store").header("X-Content-Type-Options", "nosniff").body(f.bytes());
 }
 @DeleteMapping("/documents/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void deleteDocument(@PathVariable Long id, Authentication a) { documents.delete(id, current(a)); }

 private AppUser current(Authentication a) { return users.findByEmail(a.getName()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)); }
}
