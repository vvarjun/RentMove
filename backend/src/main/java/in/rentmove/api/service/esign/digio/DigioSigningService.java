package in.rentmove.api.service.esign.digio;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.AgreementDraftPdf;
import in.rentmove.api.service.AgreementService;
import in.rentmove.api.service.PrivateAgreementStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Live Aadhaar eSign through Digio. RentMove generates the agreement PDF, Digio emails each party a hosted signing
 * link and collects the Aadhaar eSign, then calls our webhook. We never see an Aadhaar number or OTP.
 *
 * <p>Enabled only when {@code app.esign.digio.enabled=true}. Rows are written with mode SANDBOX or LIVE according to
 * {@code app.esign.digio.sandbox}. No e-stamp is bought here: stamping stays a separate step handled by the owner.</p>
 */
@Service
@ConditionalOnProperty(name = "app.esign.digio.enabled", havingValue = "true")
public class DigioSigningService {
  private static final Logger LOG = LoggerFactory.getLogger(DigioSigningService.class);

  public record Status(String requestStatus, String digioDocumentId, String mode, Instant requestedAt, Instant signedAt,
                       String notice, boolean canStart) {}

  private final JdbcTemplate jdbc;
  private final AgreementService agreements;
  private final AgreementDraftPdf draftPdf;
  private final PrivateAgreementStore store;
  private final UserRepository users;
  private final DigioClient client;
  private final String webhookSecret, consentVersion, mode;
  private final int expireInDays;
  private final TransactionTemplate tx;

  public DigioSigningService(JdbcTemplate jdbc, AgreementService agreements, AgreementDraftPdf draftPdf,
      PrivateAgreementStore store, UserRepository users, PlatformTransactionManager txManager,
      @Value("${app.esign.digio.base-url}") String baseUrl,
      @Value("${app.esign.digio.client-id}") String clientId,
      @Value("${app.esign.digio.client-secret}") String clientSecret,
      @Value("${app.esign.digio.webhook-secret}") String webhookSecret,
      @Value("${app.esign.digio.sandbox:true}") boolean sandbox,
      @Value("${app.esign.digio.expire-in-days:7}") int expireInDays,
      @Value("${app.esign.digio.path-create:/v2/client/document/uploadpdf}") String pathCreate,
      @Value("${app.esign.digio.path-details:/v2/client/document/{id}}") String pathDetails,
      @Value("${app.esign.digio.path-download:/v2/client/document/download?document_id={id}}") String pathDownload,
      @Value("${app.esign.consent-version:ESIGN-CONSENT-2026-11}") String consentVersion) {
    if (webhookSecret == null || webhookSecret.isBlank()) {
      throw new IllegalStateException("app.esign.digio.webhook-secret must be set when Digio signing is enabled");
    }
    this.jdbc = jdbc;
    this.agreements = agreements;
    this.draftPdf = draftPdf;
    this.store = store;
    this.users = users;
    this.tx = new TransactionTemplate(txManager);
    this.client = new DigioClient(DigioClient.defaultHttpClient(), baseUrl, clientId, clientSecret,
        new DigioClient.Paths(pathCreate, pathDetails, pathDownload));
    this.webhookSecret = webhookSecret;
    this.consentVersion = consentVersion;
    this.mode = sandbox ? "SANDBOX" : "LIVE";
    this.expireInDays = expireInDays;
  }

  public String webhookSecret() { return webhookSecret; }

  public record StartRequest(Boolean consent) {}

  @Transactional
  public Status start(Long id, AppUser actor, StartRequest request, String ip, String userAgent) {
    AgreementService.View a = agreements.get(id, actor);
    requireSignable(a);
    requireParty(a, actor);
    if (request == null || !Boolean.TRUE.equals(request.consent())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Signing consent is required");
    }
    List<Map<String, Object>> open = jdbc.queryForList(
        "select id from agreement_digio_requests where agreement_id=? and status='REQUESTED'", id);
    if (!open.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,
          "A signing request has already been sent to both parties. Check your email or SMS for the Digio link.");
    }
    byte[] draft;
    try {
      draft = draftPdf.generate(a);
    } catch (IOException e) {
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not generate the agreement");
    }
    Integer attempt = jdbc.queryForObject("select count(*) from agreement_digio_requests where agreement_id=?", Integer.class, id);
    String callbackId = "rentmove-agreement-" + id + "-" + ((attempt == null ? 0 : attempt) + 1);
    DigioClient.Created created;
    try {
      created = client.createSignRequest(draft, "rent-agreement-" + id + ".pdf", callbackId,
          List.of(new DigioClient.Signer(a.ownerEmail(), a.ownerName(), "Rent agreement"),
                  new DigioClient.Signer(a.tenantEmail(), a.tenantName(), "Rent agreement")), expireInDays);
    } catch (DigioClient.DigioException e) {
      LOG.error("Digio create failed for agreement {}: {}", id, e.getMessage());
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The signing provider could not be reached. Try again shortly.");
    }
    jdbc.update("""
        insert into agreement_digio_requests(agreement_id,digio_document_id,callback_id,mode,status,requested_by,
          consent_version,consent_at,draft_sha256) values(?,?,?,?,'REQUESTED',?,?,now(),?)
        """, id, created.documentId(), callbackId, mode, actor.id, consentVersion, sha256(draft));
    audit(id, "DIGIO_REQUESTED", roleOf(a, actor), actor.email,
        "Digio document " + created.documentId() + " sent to owner and tenant", ip, userAgent);
    return status(id, actor);
  }

  @Transactional(readOnly = true)
  public Status status(Long id, AppUser actor) {
    AgreementService.View a = agreements.get(id, actor);
    requireParty(a, actor);
    List<Map<String, Object>> rows = jdbc.queryForList(
        "select * from agreement_digio_requests where agreement_id=? order by id desc limit 1", id);
    boolean signable = "LONG_TERM".equals(a.termType()) && ("PENDING_OWNER".equals(a.status()) || "PENDING_TENANT".equals(a.status()));
    if (rows.isEmpty()) {
      return new Status("NONE", null, mode, null, null, "Not sent for signing yet.", signable);
    }
    Map<String, Object> r = rows.get(0);
    String st = String.valueOf(r.get("status"));
    String notice = switch (st) {
      case "REQUESTED" -> "Digio has emailed both parties a link to sign with Aadhaar eSign. The agreement activates once both have signed.";
      case "SIGNED" -> "Both parties have signed. The signed PDF is stored securely.";
      case "REJECTED" -> "A party declined to sign. You can send a new request.";
      case "FAILED" -> "Signing failed at the provider. You can send a new request.";
      default -> "This request was cancelled.";
    };
    return new Status(st, (String) r.get("digio_document_id"), String.valueOf(r.get("mode")),
        ts(r.get("created_at")), ts(r.get("signed_at")), notice, signable && !"REQUESTED".equals(st));
  }

  /**
   * Handles a verified webhook. The payload is never trusted for the outcome: on a "both signed" event the document is
   * re-read from Digio and sealed only when Digio itself reports it completed. Sealing is idempotent (it acts only on a
   * request still in REQUESTED state), so Digio's at-least-once delivery cannot seal an agreement twice.
   */
  public void handle(DigioWebhook.Event ev) {
    jdbc.update("insert into digio_webhook_events(event_id,event,document_id) values(?,?,?) on conflict do nothing",
        ev.webhookId(), ev.event(), ev.documentId());
    if (ev.documentId() == null) {
      return;
    }
    if (ev.failed() || ev.rejected()) {
      String st = ev.rejected() ? "REJECTED" : "FAILED";
      List<Map<String, Object>> rows = jdbc.queryForList(
          "update agreement_digio_requests set status=?,updated_at=now() where digio_document_id=? and status='REQUESTED' returning agreement_id",
          st, ev.documentId());
      for (Map<String, Object> r : rows) {
        audit(((Number) r.get("agreement_id")).longValue(), "DIGIO_" + st, null, null, "Digio reported " + ev.event(), null, null);
      }
      return;
    }
    if (ev.signed() && ev.allSigned()) {
      sealIfCompleted(ev.documentId());
    }
  }

  /** Lets a party re-check with Digio, which recovers a missed or failed webhook. */
  public Status refresh(Long id, AppUser actor) {
    requireParty(agreements.get(id, actor), actor);
    List<String> open = jdbc.queryForList(
        "select digio_document_id from agreement_digio_requests where agreement_id=? and status='REQUESTED'", String.class, id);
    for (String documentId : open) {
      try {
        sealIfCompleted(documentId);
      } catch (DigioClient.DigioException e) {
        LOG.error("Digio refresh failed for agreement {}: {}", id, e.getMessage());
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The signing provider could not be reached. Try again shortly.");
      }
    }
    return status(id, actor);
  }

  private void sealIfCompleted(String documentId) {
    List<Map<String, Object>> rows = jdbc.queryForList(
        "select agreement_id,status from agreement_digio_requests where digio_document_id=?", documentId);
    if (rows.isEmpty()) {
      LOG.warn("Digio event for unknown document {}", documentId);
      return;
    }
    if (!"REQUESTED".equals(rows.get(0).get("status"))) {
      return;
    }
    long agreementId = ((Number) rows.get(0).get("agreement_id")).longValue();
    DigioClient.Details details = client.details(documentId);
    if (!details.completed()) {
      return;   // not everyone has signed yet
    }
    byte[] signedPdf = client.download(documentId);
    String key = "executed-agreements/digio-" + agreementId + "-" + UUID.randomUUID() + ".pdf";
    String hash = sha256(signedPdf);
    Long ownerId = Boolean.TRUE.equals(tx.execute(status -> {
      // Lock the request row so two deliveries of the same event cannot both seal.
      List<Map<String, Object>> locked = jdbc.queryForList(
          "select id from agreement_digio_requests where digio_document_id=? and status='REQUESTED' for update", documentId);
      if (locked.isEmpty()) {
        return Boolean.FALSE;
      }
      store.put(key, signedPdf);
      Long owner = jdbc.queryForObject("select owner_id from agreements where id=?", Long.class, agreementId);
      jdbc.update("""
          insert into executed_agreement_documents(agreement_id,object_key,sha256,uploaded_by,source,owner_confirmed_at,tenant_confirmed_at)
          values(?,?,?,?,'ESIGN',now(),now())
          """, agreementId, key, hash, owner);
      jdbc.update("update agreement_digio_requests set status='SIGNED',signed_at=now(),signed_object_key=?,signed_sha256=?,updated_at=now() where id=?",
          key, hash, ((Number) locked.get(0).get("id")).longValue());
      String code = jdbc.queryForObject("select verification_code from agreements where id=?", String.class, agreementId);
      if (code == null || code.isBlank()) {
        code = "RM-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        jdbc.update("update agreements set signature_mode=?,verification_code=? where id=?", signatureMode(), code, agreementId);
      } else {
        jdbc.update("update agreements set signature_mode=? where id=?", signatureMode(), agreementId);
      }
      audit(agreementId, "DOCUMENT_SEALED", null, null, "Digio-signed PDF stored with SHA-256 " + hash, null, null);
      return Boolean.TRUE;
    })) ? jdbc.queryForObject("select owner_id from agreements where id=?", Long.class, agreementId) : null;
    if (ownerId == null) {
      return;
    }
    // Outside the sealing transaction: the signature is valid and stored even if activation needs a human
    // (start date passed, listing changed, ...). The activation failure is recorded in the audit trail.
    try {
      AppUser owner = users.findById(ownerId).orElseThrow();
      agreements.activateConfirmed(agreementId, owner);
      audit(agreementId, "AGREEMENT_ACTIVATED", null, null, "Availability rechecked and invoices generated", null, null);
    } catch (RuntimeException e) {
      LOG.error("Agreement {} signed but could not be activated: {}", agreementId, e.getMessage());
      audit(agreementId, "ACTIVATION_FAILED", null, null, "Signed, but activation needs review: " + e.getMessage(), null, null);
    }
  }

  private String signatureMode() { return "SANDBOX".equals(mode) ? "ESIGN_SANDBOX" : "ESIGN_LIVE"; }

  private static String roleOf(AgreementService.View a, AppUser actor) {
    return actor.email.equalsIgnoreCase(a.ownerEmail()) ? "OWNER" : "TENANT";
  }

  private static void requireParty(AgreementService.View a, AppUser actor) {
    if (!actor.email.equalsIgnoreCase(a.ownerEmail()) && !actor.email.equalsIgnoreCase(a.tenantEmail())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not a party to this agreement");
    }
  }

  private static void requireSignable(AgreementService.View a) {
    if (!"LONG_TERM".equals(a.termType())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Online signing is available only for long-term agreements");
    }
    if (!"PENDING_OWNER".equals(a.status()) && !"PENDING_TENANT".equals(a.status())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "This agreement is no longer awaiting signatures");
    }
  }

  private void audit(Long agreementId, String event, String role, String email, String detail, String ip, String userAgent) {
    String d = detail + (ip == null ? "" : " [ip " + ip + "]") + (userAgent == null ? "" : " [ua " + trim(userAgent, 120) + "]");
    jdbc.update("insert into agreement_esign_audit(agreement_id,event,actor_role,actor_email,detail) values(?,?,?,?,?)",
        agreementId, event, role, email, trim(d, 1000));
  }

  private static String trim(String v, int max) { return v == null || v.length() <= max ? v : v.substring(0, max); }

  private static Instant ts(Object o) { return o instanceof java.sql.Timestamp t ? t.toInstant() : null; }

  private static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
