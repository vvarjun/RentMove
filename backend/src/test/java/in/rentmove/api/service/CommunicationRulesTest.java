package in.rentmove.api.service;

import in.rentmove.api.model.MaintenanceRequest.Priority;
import in.rentmove.api.model.MaintenanceRequest.Status;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class CommunicationRulesTest {
 private static final Instant RAISED = Instant.parse("2027-01-01T04:00:00Z");

 @Test void repairRemindersStepUpEachTargetPeriodAndStop() {
  assertEquals(0, MaintenanceRules.overdueStage(Status.OPEN, RAISED, Priority.HIGH, RAISED.plus(Duration.ofDays(3))));
  assertEquals(1, MaintenanceRules.overdueStage(Status.OPEN, RAISED, Priority.HIGH, RAISED.plus(Duration.ofDays(3)).plusSeconds(1)));
  assertEquals(2, MaintenanceRules.overdueStage(Status.OPEN, RAISED, Priority.HIGH, RAISED.plus(Duration.ofDays(6)).plusSeconds(1)));
  assertEquals(3, MaintenanceRules.overdueStage(Status.OPEN, RAISED, Priority.URGENT, RAISED.plus(Duration.ofDays(30))));
  assertEquals(0, MaintenanceRules.overdueStage(Status.IN_PROGRESS, RAISED, Priority.URGENT, RAISED.plus(Duration.ofDays(30))), "already started");
 }

 @Test void documentsAreRecognisedByTheirBytes() {
  assertEquals("application/pdf", DocumentService.sniff("%PDF-1.7\n".getBytes()));
  assertEquals("image/jpeg", DocumentService.sniff(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}));
  assertEquals("image/png", DocumentService.sniff(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}));
  assertNull(DocumentService.sniff("<html><script>".getBytes()));
  assertNull(DocumentService.sniff("%PD".getBytes()));
 }

 @Test void vendorMobilesAreStoredInOneFormat() {
  assertEquals(VendorService.phone("98470 12345"), VendorService.phone("+919847012345"));
  assertEquals("0484 2345678", VendorService.phone(" 0484 2345678 "));
  assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> VendorService.phone("call me"));
 }
}
