package in.rentmove.api.service;

import in.rentmove.api.model.MaintenanceRequest.Priority;
import in.rentmove.api.model.MaintenanceRequest.Status;
import java.time.Duration;
import java.time.Instant;

/** Pure maintenance rules: who may move a request between states, and response targets. */
public final class MaintenanceRules {
 private MaintenanceRules(){}

 public enum Actor { OWNER, TENANT }

 /** After the owner marks a request resolved, the tenant has this long to confirm or reopen; then the owner may close it. */
 public static final Duration CONFIRM_WINDOW = Duration.ofDays(7);

 /** RentMove's default targets for the owner's first response (starting the work). Guidance, not a legal deadline. */
 public static Duration responseTarget(Priority p) {
  return switch (p) { case URGENT -> Duration.ofDays(1); case HIGH -> Duration.ofDays(3); case NORMAL -> Duration.ofDays(7); case LOW -> Duration.ofDays(14); };
 }

 public static Instant respondBy(Instant raisedAt, Priority p) { return raisedAt.plus(responseTarget(p)); }

 /** An open request past its response target. */
 public static boolean overdue(Status s, Instant raisedAt, Priority p, Instant now) {
  return s == Status.OPEN && raisedAt != null && now.isAfter(respondBy(raisedAt, p));
 }

 /** Reminders about an unanswered request stop after this many. */
 public static final int MAX_OVERDUE_REMINDERS = 3;

 /**
  * Which overdue reminder is due: 0 while within the target, then 1 once the target passes, 2 after twice the
  * target, and so on, up to {@link #MAX_OVERDUE_REMINDERS}. Only open requests (no response yet) count.
  */
 public static int overdueStage(Status s, Instant raisedAt, Priority p, Instant now) {
  if (!overdue(s, raisedAt, p, now)) return 0;
  long periods = Duration.between(raisedAt, now).toMillis() / responseTarget(p).toMillis();
  return (int) Math.min(MAX_OVERDUE_REMINDERS, periods);
 }

 /**
  * Whether {@code actor} may move a request from {@code from} to {@code to}.
  * @param raisedByActor whether the actor raised this request (only the raiser cancels)
  * @param resolvedAt when it was resolved (the owner may close it once the confirm window has passed)
  */
 public static boolean allowed(Status from, Status to, Actor actor, boolean raisedByActor, Instant resolvedAt, Instant now) {
  return switch (to) {
   case IN_PROGRESS -> (from == Status.OPEN && actor == Actor.OWNER)
     || (from == Status.RESOLVED && actor == Actor.TENANT);                       // reopen
   case RESOLVED -> (from == Status.OPEN || from == Status.IN_PROGRESS) && actor == Actor.OWNER;
   case CLOSED -> from == Status.RESOLVED && (actor == Actor.TENANT
     || (resolvedAt != null && !now.isBefore(resolvedAt.plus(CONFIRM_WINDOW))));
   case CANCELLED -> from == Status.OPEN && raisedByActor;
   case OPEN -> false;
  };
 }
}
