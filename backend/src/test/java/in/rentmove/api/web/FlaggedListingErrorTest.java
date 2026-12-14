package in.rentmove.api.web;

import org.junit.jupiter.api.Test;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

class FlaggedListingErrorTest {
  @Test
  void recognisesTheTriggerErrorDirectlyAndWhenWrapped() {
    SQLException trigger = new SQLException("listing 7 is hidden by an administrator", "RM001");
    assertTrue(FlaggedListingError.matches(trigger));
    assertTrue(FlaggedListingError.matches(new RuntimeException("wrapper", new IllegalStateException(trigger))));
  }

  @Test
  void ignoresOtherDatabaseAndGenericErrors() {
    assertFalse(FlaggedListingError.matches(new SQLException("duplicate key", "23505")));
    assertFalse(FlaggedListingError.matches(new SQLException("no state")));
    assertFalse(FlaggedListingError.matches(new RuntimeException("boom")));
    assertFalse(FlaggedListingError.matches(null));
  }

  @Test
  void aCyclicCauseChainDoesNotLoopForever() {
    RuntimeException a = new RuntimeException("a");
    RuntimeException b = new RuntimeException("b", a);
    a.initCause(b);
    assertFalse(FlaggedListingError.matches(a));
  }
}
