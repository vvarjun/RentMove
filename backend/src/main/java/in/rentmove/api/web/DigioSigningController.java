package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.esign.digio.DigioSigningService;
import in.rentmove.api.service.esign.digio.DigioWebhook;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;

/** Live Aadhaar eSign through Digio. Present only when app.esign.digio.enabled=true. */
@RestController
@ConditionalOnProperty(name = "app.esign.digio.enabled", havingValue = "true")
public class DigioSigningController {
  private static final Logger LOG = LoggerFactory.getLogger(DigioSigningController.class);
  private final DigioSigningService service;
  private final UserRepository users;

  public DigioSigningController(DigioSigningService service, UserRepository users) {
    this.service = service;
    this.users = users;
  }

  private AppUser current(Authentication a) {
    return users.findByEmail(a.getName()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
  }

  @GetMapping("/api/agreements/{id}/esign/digio")
  public DigioSigningService.Status status(@PathVariable Long id, Authentication auth) {
    return service.status(id, current(auth));
  }

  @PostMapping("/api/agreements/{id}/esign/digio")
  @ResponseStatus(HttpStatus.CREATED)
  public DigioSigningService.Status start(@PathVariable Long id, @RequestBody DigioSigningService.StartRequest body,
      Authentication auth, HttpServletRequest request) {
    return service.start(id, current(auth), body, request.getRemoteAddr(), request.getHeader("User-Agent"));
  }

  @PostMapping("/api/agreements/{id}/esign/digio/refresh")
  public DigioSigningService.Status refresh(@PathVariable Long id, Authentication auth) {
    return service.refresh(id, current(auth));
  }

  /**
   * Public endpoint called by Digio. Authenticity comes only from the X-Digio-Checksum HMAC over the raw body.
   * Business errors are logged and answered with 200 so Digio does not disable the webhook queue (per Digio's guidance);
   * a bad or missing checksum is answered 401.
   */
  @PostMapping("/api/webhooks/digio")
  public ResponseEntity<Void> webhook(@RequestBody byte[] raw,
      @RequestHeader(value = "X-Digio-Checksum", required = false) String checksum) {
    if (!DigioWebhook.verify(raw, checksum, service.webhookSecret())) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    try {
      service.handle(DigioWebhook.parse(raw));
    } catch (IOException e) {
      LOG.warn("Ignoring malformed Digio webhook");
    } catch (RuntimeException e) {
      LOG.error("Digio webhook handling failed: {}", e.getMessage(), e);
    }
    return ResponseEntity.ok().build();
  }
}
