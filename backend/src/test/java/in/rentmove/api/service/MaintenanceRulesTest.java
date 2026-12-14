package in.rentmove.api.service;

import in.rentmove.api.model.MaintenanceRequest.Priority;
import in.rentmove.api.model.MaintenanceRequest.Status;
import in.rentmove.api.service.MaintenanceRules.Actor;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MaintenanceRulesTest {
 private static final Instant NOW = Instant.parse("2027-03-10T06:00:00Z");
 private static boolean ok(Status from, Status to, Actor who) { return MaintenanceRules.allowed(from, to, who, false, null, NOW); }

 @Test void onlyTheOwnerStartsAndResolvesWork() {
  assertTrue(ok(Status.OPEN, Status.IN_PROGRESS, Actor.OWNER));
  assertTrue(ok(Status.OPEN, Status.RESOLVED, Actor.OWNER), "a quick fix can skip in-progress");
  assertTrue(ok(Status.IN_PROGRESS, Status.RESOLVED, Actor.OWNER));
  assertFalse(ok(Status.OPEN, Status.IN_PROGRESS, Actor.TENANT));
  assertFalse(ok(Status.IN_PROGRESS, Status.RESOLVED, Actor.TENANT));
 }

 @Test void theTenantConfirmsOrReopensAResolvedRequest() {
  assertTrue(ok(Status.RESOLVED, Status.CLOSED, Actor.TENANT));
  assertTrue(ok(Status.RESOLVED, Status.IN_PROGRESS, Actor.TENANT));
  assertFalse(ok(Status.RESOLVED, Status.IN_PROGRESS, Actor.OWNER));
  assertFalse(ok(Status.IN_PROGRESS, Status.CLOSED, Actor.TENANT), "nothing to confirm before it is resolved");
 }

 @Test void theOwnerClosesOnlyAfterTheConfirmWindow() {
  Instant resolved = NOW.minus(Duration.ofDays(6));
  assertFalse(MaintenanceRules.allowed(Status.RESOLVED, Status.CLOSED, Actor.OWNER, false, resolved, NOW));
  assertTrue(MaintenanceRules.allowed(Status.RESOLVED, Status.CLOSED, Actor.OWNER, false, NOW.minus(Duration.ofDays(7)), NOW));
 }

 @Test void onlyTheRaiserCancelsAndOnlyWhileOpen() {
  assertTrue(MaintenanceRules.allowed(Status.OPEN, Status.CANCELLED, Actor.TENANT, true, null, NOW));
  assertTrue(MaintenanceRules.allowed(Status.OPEN, Status.CANCELLED, Actor.OWNER, true, null, NOW));
  assertFalse(MaintenanceRules.allowed(Status.OPEN, Status.CANCELLED, Actor.OWNER, false, null, NOW));
  assertFalse(MaintenanceRules.allowed(Status.IN_PROGRESS, Status.CANCELLED, Actor.TENANT, true, null, NOW));
 }

 @Test void closedAndCancelledAreFinal() {
  for (Status to : Status.values())
   for (Actor a : Actor.values()) {
    assertFalse(MaintenanceRules.allowed(Status.CLOSED, to, a, true, NOW.minus(Duration.ofDays(30)), NOW), "CLOSED->" + to);
    assertFalse(MaintenanceRules.allowed(Status.CANCELLED, to, a, true, null, NOW), "CANCELLED->" + to);
   }
 }

 @Test void responseTargetsAndOverdue() {
  Instant raised = Instant.parse("2027-03-08T06:00:00Z");  // two days before NOW
  assertEquals(Instant.parse("2027-03-09T06:00:00Z"), MaintenanceRules.respondBy(raised, Priority.URGENT));
  assertTrue(MaintenanceRules.overdue(Status.OPEN, raised, Priority.URGENT, NOW));
  assertFalse(MaintenanceRules.overdue(Status.OPEN, raised, Priority.HIGH, NOW));
  assertFalse(MaintenanceRules.overdue(Status.IN_PROGRESS, raised, Priority.URGENT, NOW), "work started: not overdue");
  assertEquals(14, MaintenanceRules.responseTarget(Priority.LOW).toDays());
 }
}
