package in.rentmove.api.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

/** Input validation only: these paths are rejected before any database or user lookup happens. */
class ModerationControllerTest {
  private final ModerationController controller = new ModerationController(null, null);

  private static void assertBadRequest(org.junit.jupiter.api.function.Executable call) {
    ResponseStatusException e = assertThrows(ResponseStatusException.class, call);
    assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
  }

  @Test
  void flaggingNeedsAReasonOfThreeToFiveHundredCharacters() {
    assertBadRequest(() -> controller.flag(1L, new ModerationController.FlagRequest(null), null));
    assertBadRequest(() -> controller.flag(1L, new ModerationController.FlagRequest("  ab  "), null));
    assertBadRequest(() -> controller.flag(1L, new ModerationController.FlagRequest("x".repeat(501)), null));
    assertBadRequest(() -> controller.flag(1L, null, null));
  }

  @Test
  void listRejectsUnknownFiltersAndBadPaging() {
    assertBadRequest(() -> controller.list("DELETED", 0, 50));
    assertBadRequest(() -> controller.list("ALL", -1, 50));
    assertBadRequest(() -> controller.list("ALL", 0, 0));
    assertBadRequest(() -> controller.list("ALL", 0, 101));
    assertBadRequest(() -> controller.list("ALL", 10001, 50));
  }
}
