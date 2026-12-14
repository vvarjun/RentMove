package in.rentmove.api.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NotificationRulesTest {
 @Test void eachKindLinksToItsPage() {
  assertEquals("/invoices", NotificationRules.link("RENT_LATE_FEE"));
  assertEquals("/deposits", NotificationRules.link("INSPECTION_SUBMITTED"));
  assertEquals("/maintenance", NotificationRules.link("MAINTENANCE_OVERDUE"));
  assertEquals("/rentals", NotificationRules.link("TENANCY_NOTICE"));
  assertEquals("/documents", NotificationRules.link("DOCUMENT_ADDED"));
  assertEquals("/dashboard", NotificationRules.link("SOMETHING_NEW"));
 }

 @Test void summaryDropsTheGreetingAndShortens() {
  assertEquals("Rent is due. Pay on the Rent & bills page.", NotificationRules.summary("Hello Arun Menon,\n\nRent is due.\n\nPay on the Rent & bills page."));
  assertEquals("No greeting here.", NotificationRules.summary("No greeting here."));
  String longBody = "Hello,\n\n" + "word ".repeat(100);
  String s = NotificationRules.summary(longBody);
  assertTrue(s.length() <= NotificationRules.SUMMARY_LENGTH + 1 && s.endsWith("…") && !s.contains("Hello"));
 }
}
