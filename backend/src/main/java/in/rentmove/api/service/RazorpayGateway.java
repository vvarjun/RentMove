package in.rentmove.api.service;

import jakarta.annotation.PostConstruct;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

/** Razorpay HTTP client and signature verification. Live keys are only accepted in the prod profile. */
@Component
public class RazorpayGateway {
 private static final Logger log = LoggerFactory.getLogger(RazorpayGateway.class);
 public enum Mode { TEST, LIVE }
 private final String keyId, secret, webhookSecret, providerUrl;
 private final Environment env;
 private final RestClient client;

 public RazorpayGateway(@Value("${app.razorpay-key-id:}") String keyId,
   @Value("${app.razorpay-key-secret:}") String secret,
   @Value("${app.razorpay-webhook-secret:}") String webhookSecret,
   @Value("${app.razorpay-api-url:https://api.razorpay.com/v1}") String providerUrl,
   Environment env) {
  this.keyId = keyId == null ? "" : keyId.trim();
  this.secret = secret == null ? "" : secret.trim();
  this.webhookSecret = webhookSecret == null || webhookSecret.isBlank() ? this.secret : webhookSecret.trim();
  this.providerUrl = providerUrl;
  this.env = env;
  boolean defaultUrl = "https://api.razorpay.com/v1".equals(providerUrl);
  if (!defaultUrl) {
   URI uri = URI.create(providerUrl);
   boolean loopbackStub = env.matchesProfiles("test") && uri.getUserInfo() == null && uri.getPort() > 0
     && "http".equals(uri.getScheme()) && ("127.0.0.1".equals(uri.getHost()) || "localhost".equals(uri.getHost()));
   if (!loopbackStub) throw new IllegalStateException("Razorpay API URL override is restricted to a loopback stub in the test profile");
  }
  SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
  factory.setConnectTimeout(10000);
  factory.setReadTimeout(15000);
  this.client = RestClient.builder().baseUrl(providerUrl).requestFactory(factory).build();
 }

 @PostConstruct
 public void validate() {
  if (keyId.isBlank()) return; // payments unavailable; mock/simulation flows still work
  boolean live = keyId.startsWith("rzp_live_"), test = keyId.startsWith("rzp_test_");
  if (!live && !test) throw new IllegalStateException("Razorpay key must be rzp_test_ or rzp_live_");
  if (secret.isBlank()) throw new IllegalStateException("Razorpay key secret is required when a key id is configured");
  if (env.matchesProfiles("prod") && !live)
   throw new IllegalStateException("Production requires a live Razorpay key; test keys are rejected");
  if (!env.matchesProfiles("prod") && !test)
   throw new IllegalStateException("Live Razorpay keys are only accepted in the prod profile");
  if (live && webhookSecret.length() < 16)
   throw new IllegalStateException("A webhook secret of at least 16 characters is required for live payments");
 }

 public boolean available() { return !keyId.isBlank() && !secret.isBlank(); }
 public Mode mode() {
  require();
  return keyId.startsWith("rzp_live_") ? Mode.LIVE : Mode.TEST;
 }
 public String keyId() { return keyId; }
 private void require() {
  if (!available()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
   "Online payments are not configured on this deployment");
 }

 public Map<?, ?> createOrder(long amountPaise, String receipt, Map<String, String> notes) {
  require();
  try {
   Map<?, ?> response = client.post().uri("/orders").headers(h -> h.setBasicAuth(keyId, secret))
     .body(Map.of("amount", amountPaise, "currency", "INR", "receipt", receipt, "payment_capture", 1,
       "notes", notes)).retrieve().body(Map.class);
   if (response == null || !(response.get("id") instanceof String id) || !id.startsWith("order_")
     || !(response.get("amount") instanceof Number n) || n.longValue() != amountPaise
     || !"INR".equals(response.get("currency")))
    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Razorpay order response could not be verified");
   return response;
  } catch (RestClientResponseException e) {
   throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Razorpay rejected the order request (HTTP " + e.getStatusCode().value() + ")");
  } catch (RestClientException e) {
   log.error("Razorpay order request failed", e);
   throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not connect to Razorpay");
  }
 }

 public Map<?, ?> getPayment(String paymentId) {
  require();
  try {
   return client.get().uri("/payments/{id}", paymentId).headers(h -> h.setBasicAuth(keyId, secret))
     .retrieve().body(Map.class);
  } catch (RestClientResponseException e) {
   if (e.getStatusCode().value() == 404) return null;
   throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not verify the payment with Razorpay");
  } catch (RestClientException e) {
   throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not connect to Razorpay");
  }
 }

 public String firstCapturedPayment(String orderId) {
  require();
  try {
   Map<?, ?> response = client.get().uri("/orders/{id}/payments", orderId)
     .headers(h -> h.setBasicAuth(keyId, secret)).retrieve().body(Map.class);
   if (response == null || !(response.get("items") instanceof List<?> items)) return null;
   for (Object item : items) {
    if (item instanceof Map<?, ?> payment && "captured".equals(payment.get("status"))
      && payment.get("id") instanceof String id) return id;
   }
   return null;
  } catch (RestClientException e) {
   throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not reconcile the order with Razorpay");
  }
 }

 public Map<?, ?> createRefund(String paymentId, long amountPaise, String reason, String idempotencyKey) {
  require();
  try {
   Map<?, ?> response = client.post().uri("/payments/{id}/refund", paymentId)
     .headers(h -> { h.setBasicAuth(keyId, secret); h.set("X-Razorpay-Idempotency-Key", idempotencyKey); })
     .body(Map.of("amount", amountPaise, "reason", reason, "notes", Map.of("rentmove_refund_key", idempotencyKey)))
     .retrieve().body(Map.class);
   if (response == null || !(response.get("id") instanceof String id) || !id.startsWith("rfnd_"))
    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Razorpay refund response could not be verified");
   return response;
  } catch (RestClientResponseException e) {
   throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
    "Razorpay rejected the refund (HTTP " + e.getStatusCode().value() + "). Reconcile before retrying");
  } catch (RestClientException e) {
   throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not connect to Razorpay; refund outcome is unknown");
  }
 }

 public boolean validCheckoutSignature(String orderId, String paymentId, String signature) {
  return validHmac(orderId + "|" + paymentId, signature, secret);
 }

 public void verifyWebhookSignature(String rawBody, String signature) {
  if (signature == null || signature.isBlank() || !validHmac(rawBody, signature, webhookSecret))
   throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Razorpay webhook signature");
 }

 private boolean validHmac(String data, String signature, String signingSecret) {
  try {
   if (signature == null || !signature.matches("[0-9a-fA-F]{64}") || signingSecret.isBlank()) return false;
   Mac mac = Mac.getInstance("HmacSHA256");
   mac.init(new SecretKeySpec(signingSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
   byte[] expected = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
   return MessageDigest.isEqual(expected, HexFormat.of().parseHex(signature));
  } catch (Exception e) {
   return false;
  }
 }
}
