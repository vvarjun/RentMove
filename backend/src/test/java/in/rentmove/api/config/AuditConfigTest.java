package in.rentmove.api.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AuditConfigTest {
 @Test void adminRequestsGetReadableActionNames() {
  assertEquals("admin.properties.flag", AuditConfig.action("POST", "/api/admin/properties/{id}/flag"));
  assertEquals("admin.owners.verify.remove", AuditConfig.action("DELETE", "/api/admin/owners/{id}/verify"));
  assertEquals("admin.jobs.daily", AuditConfig.action("POST", "/api/admin/jobs/daily"));
  assertEquals("admin.payments.refunds", AuditConfig.action("POST", "/api/payments/admin/refunds"));
  assertEquals("owners", AuditConfig.target("/api/admin/owners/{id}/verify"));
 }
}
