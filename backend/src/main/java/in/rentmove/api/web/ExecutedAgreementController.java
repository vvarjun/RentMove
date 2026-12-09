package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.ExecutedAgreementService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.io.IOException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/agreements/{id}/executed-document")
public class ExecutedAgreementController {
 private final ExecutedAgreementService documents;private final UserRepository users;
 public ExecutedAgreementController(ExecutedAgreementService documents,UserRepository users){this.documents=documents;this.users=users;}
 private AppUser user(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
 public record Confirmation(@NotNull Long documentId,@NotBlank @Pattern(regexp="[0-9a-f]{64}") String sha256){}
 @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
 public ExecutedAgreementService.Document upload(@PathVariable Long id,@RequestParam("file") MultipartFile file,Authentication a) throws IOException{return documents.upload(id,user(a),file);}
 @GetMapping public ExecutedAgreementService.Document status(@PathVariable Long id,Authentication a){return documents.status(id,user(a));}
 @GetMapping(value="/file",produces=MediaType.APPLICATION_PDF_VALUE)
 public ResponseEntity<byte[]> download(@PathVariable Long id,Authentication a){return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore().cachePrivate()).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"executed-agreement-"+id+".pdf\"").body(documents.download(id,user(a)));}
 @PostMapping("/confirm") public ExecutedAgreementService.Document confirm(@PathVariable Long id,@Valid @RequestBody Confirmation body,Authentication a){return documents.confirm(id,body.documentId(),body.sha256(),user(a));}
}
