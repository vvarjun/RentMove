package in.rentmove.api.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

/** Validation runs before any user lookup, so these need no database. */
class AccountControllerTest {
 private static void bad(AccountController c, AccountController.MessagingUpdate u, String msg) {
  ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> c.update(u, null));
  assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
  assertTrue(e.getReason().contains(msg), e.getReason());
 }

 @Test void rulesForPhoneAndChannels() {
  AccountController both = new AccountController(null, true, true);
  bad(both, new AccountController.MessagingUpdate("12345", false, false), "10-digit Indian mobile");
  bad(both, new AccountController.MessagingUpdate("", true, false), "Add a mobile number");
  bad(both, new AccountController.MessagingUpdate(null, false, true), "Add a mobile number");
  bad(both, null, "Missing");
  AccountController none = new AccountController(null, false, false);
  bad(none, new AccountController.MessagingUpdate("9876543210", true, false), "SMS reminders are not available");
  bad(none, new AccountController.MessagingUpdate("9876543210", false, true), "WhatsApp reminders are not available");
 }
}
