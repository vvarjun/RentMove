package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.AgreementDraftPdf;
import in.rentmove.api.service.AgreementService;
import java.io.IOException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/agreements")
public class AgreementDraftController {
 private final AgreementService agreements;
 private final AgreementDraftPdf pdf;
 private final UserRepository users;
 public AgreementDraftController(AgreementService agreements, AgreementDraftPdf pdf, UserRepository users) {
  this.agreements = agreements; this.pdf = pdf; this.users = users;
 }

 @GetMapping(value="/{id}/draft.pdf", produces=MediaType.APPLICATION_PDF_VALUE)
 public ResponseEntity<byte[]> draft(@PathVariable Long id, Authentication auth) throws IOException {
  AppUser user = users.findByEmail(auth.getName()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
  AgreementService.View agreement = agreements.get(id, user);
  if (!"LONG_TERM".equals(agreement.termType()))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Review drafts are available only for long-term rentals");
  try {
   return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore().cachePrivate())
     .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"rentmove-review-draft-" + id + ".pdf\"")
     .body(pdf.generate(agreement));
  } catch (IllegalArgumentException e) {
   throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "This draft currently supports only Latin-1 text; no terms were changed. Contact support for another format.");
  }
 }
}
