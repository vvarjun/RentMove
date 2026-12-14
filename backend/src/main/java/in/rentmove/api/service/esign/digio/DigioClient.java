package in.rentmove.api.service.esign.digio;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Minimal Digio eSign client (JSON create request with a base64 PDF, document details, signed-PDF download).
 *
 * <p>Facts taken from Digio's public documentation: Basic authentication with the account's client id and secret;
 * sandbox base URL https://ext.digio.in:444 and production https://api.digio.in; the create-request body fields
 * (file_name, file_data, signers, expire_in_days, send_sign_link, notify_signers, display_on_page, callback,
 * signature_type); the document id looks like "DID...". The three endpoint paths are constructor arguments because the
 * documentation pages that list them could not be read when this was written: confirm them (and the per-signer field
 * names in {@link #createSignRequest}) against your own Digio dashboard before the first live call.</p>
 */
public final class DigioClient {
  public record Paths(String create, String details, String download) {
    public static Paths defaults() {
      return new Paths("/v2/client/document/uploadpdf", "/v2/client/document/{id}",
          "/v2/client/document/download?document_id={id}");
    }
  }

  public record Signer(String identifier, String name, String reason) {}

  public record Created(String documentId) {}

  public record PartyStatus(String identifier, String name, String status) {}

  public record Details(String documentId, String agreementStatus, List<PartyStatus> parties) {
    public boolean completed() {
      return "completed".equalsIgnoreCase(agreementStatus);
    }
  }

  public static final class DigioException extends RuntimeException {
    public DigioException(String message) { super(message); }
    public DigioException(String message, Throwable cause) { super(message, cause); }
  }

  private final HttpClient http;
  private final String baseUrl;
  private final String authHeader;
  private final Paths paths;
  private final ObjectMapper json = new ObjectMapper();

  public DigioClient(HttpClient http, String baseUrl, String clientId, String clientSecret, Paths paths) {
    if (baseUrl == null || baseUrl.isBlank() || clientId == null || clientId.isBlank()
        || clientSecret == null || clientSecret.isBlank()) {
      throw new IllegalArgumentException("Digio base URL, client id and client secret are required");
    }
    this.http = http;
    this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    this.authHeader = "Basic " + Base64.getEncoder()
        .encodeToString((clientId + ":" + clientSecret).getBytes(StandardCharsets.UTF_8));
    this.paths = paths;
  }

  public static HttpClient defaultHttpClient() {
    return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  }

  /**
   * Creates a sign request. Digio emails (or SMS-es, for mobile identifiers) each signer a link to its hosted Aadhaar
   * eSign page. {@code callbackId} must be unique per document: Digio treats a repeat as a duplicate request.
   */
  public Created createSignRequest(byte[] pdf, String fileName, String callbackId, List<Signer> signers, int expireInDays) {
    if (pdf == null || pdf.length == 0 || signers == null || signers.isEmpty()) {
      throw new IllegalArgumentException("A PDF and at least one signer are required");
    }
    ObjectNode body = json.createObjectNode();
    body.put("file_name", fileName);
    body.put("file_data", Base64.getEncoder().encodeToString(pdf));
    body.put("callback", callbackId);
    body.put("expire_in_days", expireInDays);
    body.put("send_sign_link", true);
    body.put("notify_signers", true);
    body.put("display_on_page", "all");
    body.put("signature_type", "aadhaar");
    body.put("sequential", false);
    ArrayNode list = body.putArray("signers");
    for (Signer s : signers) {
      ObjectNode n = list.addObject();
      n.put("identifier", s.identifier());
      n.put("name", s.name());
      n.put("reason", s.reason());
      n.put("sign_type", "aadhaar");
    }
    JsonNode out = send(HttpRequest.newBuilder(uri(paths.create(), null))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body.toString())), true);
    String id = out.path("id").asText("");
    if (id.isBlank()) {
      throw new DigioException("Digio did not return a document id");
    }
    return new Created(id);
  }

  public Details details(String documentId) {
    JsonNode out = send(HttpRequest.newBuilder(uri(paths.details(), documentId)).GET(), true);
    List<PartyStatus> parties = new ArrayList<>();
    for (JsonNode p : out.path("signing_parties")) {
      parties.add(new PartyStatus(p.path("identifier").asText(""), p.path("name").asText(""), p.path("status").asText("")));
    }
    return new Details(out.path("id").asText(documentId), out.path("agreement_status").asText(""), parties);
  }

  public byte[] download(String documentId) {
    HttpRequest.Builder b = HttpRequest.newBuilder(uri(paths.download(), documentId)).GET();
    HttpResponse<byte[]> r = execute(b, HttpResponse.BodyHandlers.ofByteArray());
    byte[] data = r.body();
    if (r.statusCode() / 100 != 2) {
      throw new DigioException("Digio download failed with HTTP " + r.statusCode());
    }
    if (data == null || data.length < 5 || data[0] != '%' || data[1] != 'P' || data[2] != 'D' || data[3] != 'F') {
      throw new DigioException("Digio download was not a PDF");
    }
    return data;
  }

  private URI uri(String path, String id) {
    String p = id == null ? path : path.replace("{id}", URLEncoder.encode(id, StandardCharsets.UTF_8));
    return URI.create(baseUrl + p);
  }

  private JsonNode send(HttpRequest.Builder b, boolean expectJson) {
    HttpResponse<String> r = execute(b, HttpResponse.BodyHandlers.ofString());
    if (r.statusCode() / 100 != 2) {
      // Never echo Digio's body back to callers: it can contain signer details.
      throw new DigioException("Digio request failed with HTTP " + r.statusCode());
    }
    try {
      return json.readTree(r.body());
    } catch (IOException e) {
      throw new DigioException("Digio returned an unreadable response", e);
    }
  }

  private <T> HttpResponse<T> execute(HttpRequest.Builder b, HttpResponse.BodyHandler<T> handler) {
    try {
      return http.send(b.header("Authorization", authHeader).timeout(Duration.ofSeconds(30)).build(), handler);
    } catch (IOException e) {
      throw new DigioException("Could not reach Digio", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new DigioException("Interrupted while calling Digio", e);
    }
  }
}
