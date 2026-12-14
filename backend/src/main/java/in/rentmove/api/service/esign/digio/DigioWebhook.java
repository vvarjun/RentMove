package in.rentmove.api.service.esign.digio;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Verifies and parses Digio webhooks. Per Digio's webhook FAQ, authenticity is checked with the
 * {@code X-Digio-Checksum} header: the hex HMAC-SHA256 of the payload computed with the account's webhook secret.
 * Webhooks are delivered at least once, so callers must de-duplicate on {@link Event#webhookId()}.
 */
public final class DigioWebhook {
  public record Event(String webhookId, String event, String documentId, boolean allSigned) {
    public boolean signed() { return "doc.signed".equalsIgnoreCase(event); }
    public boolean failed() { return "doc.sign.failed".equalsIgnoreCase(event); }
    public boolean rejected() { return "doc.sign.rejected".equalsIgnoreCase(event); }
  }

  private static final ObjectMapper JSON = new ObjectMapper();

  private DigioWebhook() {}

  /** Constant-time check of the checksum header against the raw request bytes. */
  public static boolean verify(byte[] rawBody, String checksumHeader, String secret) {
    if (rawBody == null || checksumHeader == null || checksumHeader.isBlank() || secret == null || secret.isBlank()) {
      return false;
    }
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      byte[] expected = HexFormat.of().formatHex(mac.doFinal(rawBody)).getBytes(StandardCharsets.US_ASCII);
      byte[] given = checksumHeader.trim().toLowerCase().getBytes(StandardCharsets.US_ASCII);
      return MessageDigest.isEqual(expected, given);
    } catch (Exception e) {
      return false;
    }
  }

  /** Parses only the fields RentMove needs; unknown fields are ignored because Digio adds new ones over time. */
  public static Event parse(byte[] rawBody) throws IOException {
    JsonNode root = JSON.readTree(rawBody);
    String id = root.path("id").asText("");
    String event = root.path("event").asText("");
    JsonNode doc = root.path("payload").path("document");
    String documentId = doc.path("id").asText("");
    if (id.isBlank() || event.isBlank()) {
      throw new IOException("Not a Digio webhook payload");
    }
    return new Event(id, event, documentId.isBlank() ? null : documentId, doc.path("others").path("has_all_signed").asBoolean(false));
  }
}
