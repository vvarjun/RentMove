package in.rentmove.api.config;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class WebConfigTest {
 @Test void onlyLongTermWritesAreBlocked() {
  assertTrue(WebConfig.longTermWrite("POST", "/api/agreements"));
  assertTrue(WebConfig.longTermWrite("POST", "/api/agreements/requests"));
  assertTrue(WebConfig.longTermWrite("POST", "/api/agreements/12/esign/start"));
  assertTrue(WebConfig.longTermWrite("DELETE", "/api/agreements/renewals/3"));
  assertFalse(WebConfig.longTermWrite("GET", "/api/agreements"));
  assertFalse(WebConfig.longTermWrite("GET", "/api/agreements/12/esign"));
  assertFalse(WebConfig.longTermWrite("POST", "/api/enquiries"));
  assertFalse(WebConfig.longTermWrite("POST", "/api/payments/checkout/orders"));
 }
}
