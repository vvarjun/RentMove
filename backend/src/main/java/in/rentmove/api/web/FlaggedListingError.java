package in.rentmove.api.web;

import java.sql.SQLException;

/** Recognises the database error raised when someone acts on a listing an administrator has hidden (Flyway V20). */
final class FlaggedListingError {
  static final String SQL_STATE = "RM001";
  static final String MESSAGE = "This listing is not available right now.";

  private FlaggedListingError() {}

  /** True if the throwable, or any cause behind it, is the V20 trigger's error. Bounded so a cyclic chain cannot loop. */
  static boolean matches(Throwable error) {
    Throwable t = error;
    for (int depth = 0; t != null && depth < 20; depth++, t = t.getCause()) {
      if (t instanceof SQLException sql && SQL_STATE.equals(sql.getSQLState())) {
        return true;
      }
    }
    return false;
  }
}
