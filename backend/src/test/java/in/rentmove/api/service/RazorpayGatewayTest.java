package in.rentmove.api.service;

import java.nio.charset.StandardCharsets;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class RazorpayGatewayTest {
 private static String hmac(String data, String secret) throws Exception {
  Mac mac = Mac.getInstance("HmacSHA256");
  mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
  return java.util.HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
 }
 private RazorpayGateway gateway(String key, String secret, String webhookSecret, String profile) {
  MockEnvironment env = new MockEnvironment().withProperty("spring.profiles.active", profile);
  env.setActiveProfiles(profile);
  return new RazorpayGateway(key, secret, webhookSecret, "https://api.razorpay.com/v1", env);
 }

 @Test void prodRequiresLiveKeyAndWebhookSecret() {
  assertDoesNotThrow(() -> gateway("rzp_live_abc", "secret", "a-long-webhook-secret", "prod").validate());
  assertThrows(IllegalStateException.class, () -> gateway("rzp_test_abc", "secret", "a-long-webhook-secret", "prod").validate());
  assertThrows(IllegalStateException.class, () -> gateway("rzp_live_abc", "secret", "short", "prod").validate());
 }

 @Test void liveKeyIsRejectedOutsideProd() {
  assertThrows(IllegalStateException.class, () -> gateway("rzp_live_abc", "secret", "a-long-webhook-secret", "local").validate());
  RazorpayGateway test = gateway("rzp_test_abc", "secret", "a-long-webhook-secret", "local");
  assertDoesNotThrow(test::validate);
  assertEquals(RazorpayGateway.Mode.TEST, test.mode());
 }

 @Test void signaturesAreVerified() throws Exception {
  RazorpayGateway test = gateway("rzp_test_abc", "checkout-secret", "webhook-secret-123", "local");
  assertTrue(test.validCheckoutSignature("order_1", "pay_1", hmac("order_1|pay_1", "checkout-secret")));
  assertFalse(test.validCheckoutSignature("order_2", "pay_1", hmac("order_1|pay_1", "checkout-secret")));
  assertDoesNotThrow(() -> test.verifyWebhookSignature("{\"event\":\"payment.captured\"}", hmac("{\"event\":\"payment.captured\"}", "webhook-secret-123")));
  assertThrows(ResponseStatusException.class, () -> test.verifyWebhookSignature("{}", "bad"));
 }

 @Test void unavailableModeFailsClosed() {
  RazorpayGateway none = gateway("", "", "", "local");
  assertFalse(none.available());
  assertThrows(ResponseStatusException.class, none::mode);
 }
}
