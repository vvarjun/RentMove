package in.rentmove.api.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static in.rentmove.api.service.RentReminderPlan.*;
import static org.junit.jupiter.api.Assertions.*;

class RentReminderPlanTest {
 private final Settings defaults = new Settings(3, 7, 3);
 private final LocalDate due = LocalDate.of(2027, 1, 5);
 private final Invoice inv = new Invoice(42, "RM-R-7-202701", "2BHK near Infopark", "Anu", "anu@example.test",
   "Rahul", "rahul@example.test", due, new BigDecimal("125000"));

 private Optional<Step> on(int day) { return stepFor(due, LocalDate.of(2027, 1, 5).plusDays(day), defaults); }

 @Test void nothingBeforeTheLeadWindow() {
  assertTrue(on(-4).isEmpty());
  assertTrue(on(-30).isEmpty());
 }

 @Test void dueSoonInsideLeadWindowSharesOneKey() {
  for (int d = -3; d <= -1; d++) {
   Step s = on(d).orElseThrow();
   assertEquals(Kind.DUE_SOON, s.kind());
   assertEquals("DUE_SOON", s.keySuffix());
   assertEquals(-d, s.days());
  }
 }

 @Test void dueToday() {
  assertEquals(new Step(Kind.DUE_TODAY, "DUE_TODAY", 0), on(0).orElseThrow());
 }

 @Test void overdueRoundsAWeekApartThenStop() {
  assertEquals("OVERDUE:0", on(1).orElseThrow().keySuffix());
  assertEquals("OVERDUE:0", on(7).orElseThrow().keySuffix());
  assertEquals("OVERDUE:1", on(8).orElseThrow().keySuffix());
  assertEquals("OVERDUE:2", on(15).orElseThrow().keySuffix());
  assertEquals("OVERDUE:2", on(21).orElseThrow().keySuffix());
  assertTrue(on(22).isEmpty());
  assertTrue(on(400).isEmpty());
  assertEquals(8, on(8).orElseThrow().days());
 }

 @Test void zeroLeadDaysAndZeroOverdueTurnThoseStepsOff() {
  Settings none = new Settings(0, 7, 0);
  assertTrue(stepFor(due, due.minusDays(1), none).isEmpty());
  assertTrue(stepFor(due, due.plusDays(1), none).isEmpty());
  assertEquals(Kind.DUE_TODAY, stepFor(due, due, none).orElseThrow().kind());
 }

 @Test void settingsRejectNonsense() {
  assertThrows(IllegalArgumentException.class, () -> new Settings(-1, 7, 3));
  assertThrows(IllegalArgumentException.class, () -> new Settings(3, 0, 3));
  assertThrows(IllegalArgumentException.class, () -> new Settings(3, 7, -1));
 }

 @Test void dueSoonEmailGoesToTenantOnly() {
  List<Email> mails = emailsFor(inv, on(-1).orElseThrow());
  assertEquals(1, mails.size());
  Email m = mails.get(0);
  assertEquals("anu@example.test", m.to());
  assertEquals("RENT:42:DUE_SOON", m.dedupeKey());
  assertTrue(m.subject().contains("due tomorrow"), m.subject());
  assertTrue(m.body().startsWith("Hello Anu,"));
  assertTrue(m.body().contains("Rs. 1,25,000.00"), m.body()); // Indian digit grouping
  assertTrue(m.body().contains("05 Jan 2027"));
  assertTrue(m.body().contains("RM-R-7-202701"));
 }

 @Test void overdueEmailsTenantEveryRoundAndOwnerOnceWithFixedKey() {
  List<Email> first = emailsFor(inv, on(1).orElseThrow());
  List<Email> second = emailsFor(inv, on(8).orElseThrow());
  assertEquals(List.of("anu@example.test", "rahul@example.test"), first.stream().map(Email::to).toList());
  assertEquals("RENT:42:OVERDUE:0", first.get(0).dedupeKey());
  assertEquals("RENT:42:OVERDUE:1", second.get(0).dedupeKey());
  // The owner's copy uses the same key every round, so the outbox keeps only the first.
  assertEquals("RENT:42:OVERDUE:OWNER", first.get(1).dedupeKey());
  assertEquals(first.get(1).dedupeKey(), second.get(1).dedupeKey());
  assertTrue(first.get(0).body().contains("1 day overdue"));
  assertTrue(second.get(0).body().contains("8 days overdue"));
  assertTrue(first.get(1).body().contains("Anu has not paid"));
 }

 @Test void manualReminderIsOncePerDayAndDescribesState() {
  Email early = manualEmail(inv, due.minusDays(10));
  Email late = manualEmail(inv, due.plusDays(2));
  assertEquals("RENT:42:MANUAL:2026-12-26", early.dedupeKey());
  assertEquals("RENT:42:MANUAL:2027-01-07", late.dedupeKey());
  assertTrue(early.body().contains("is due on 05 Jan 2027"));
  assertTrue(late.body().contains("2 days overdue"));
  assertTrue(early.subject().startsWith("Rent reminder from Rahul"));
 }

 @Test void rupeesUseIndianGrouping() {
  assertEquals("Rs. 0.50", rupees(new BigDecimal("0.5")));
  assertEquals("Rs. 999.00", rupees(new BigDecimal("999")));
  assertEquals("Rs. 1,000.00", rupees(new BigDecimal("1000")));
  assertEquals("Rs. 12,500.00", rupees(new BigDecimal("12500")));
  assertEquals("Rs. 1,25,000.00", rupees(new BigDecimal("125000")));
  assertEquals("Rs. 12,34,56,789.13", rupees(new BigDecimal("123456789.125")));
 }

 @Test void blankNameGivesPlainGreeting() {
  Invoice noName = new Invoice(1, "N", "P", " ", "t@example.test", "O", "o@example.test", due, BigDecimal.ONE);
  assertTrue(emailsFor(noName, on(0).orElseThrow()).get(0).body().startsWith("Hello,\n"));
 }

 @Test void dedupeKeysFitTheOutboxColumn() {
  Invoice big = new Invoice(Long.MAX_VALUE, "N", "P", "T", "t@example.test", "O", "o@example.test", due, BigDecimal.ONE);
  assertTrue(manualEmail(big, due).dedupeKey().length() <= 120);
  assertTrue(emailsFor(big, on(15).orElseThrow()).stream().allMatch(e -> e.dedupeKey().length() <= 120));
 }
 @Test void shortMessagesAreBriefAndCarryNumberedTemplateParams() {
  Invoice longTitle = new Invoice(42, "RM-R-7-202701", "Spacious 3BHK villa with garden near Infopark Phase 2",
    "Anu Thomas", "anu@example.test", "Rahul Nair", "rahul@example.test", due, new BigDecimal("125000"));
  for (int day : new int[]{-2, 0, 1, 8}) {
   ShortMessage m = shortMessage(longTitle, on(day).orElseThrow());
   assertTrue(m.text().startsWith("RentMove: "), m.text());
   assertTrue(m.text().length() <= 160, m.text().length() + ": " + m.text());
   assertTrue(m.text().contains("Spacious 3BHK villa with..."), m.text());
   assertEquals(java.util.List.of("1", "2", "3", "4", "5"), java.util.List.copyOf(m.params().keySet()));
   assertEquals("Anu", m.params().get("1"));
   assertEquals("Rs. 1,25,000.00", m.params().get("2"));
   assertEquals("05 Jan 2027", m.params().get("4"));
  }
  assertEquals("RENT_DUE_SOON", shortMessage(longTitle, on(-2).orElseThrow()).kind());
  ShortMessage late = shortMessage(longTitle, on(8).orElseThrow());
  assertEquals("RENT_OVERDUE", late.kind());
  assertEquals("8", late.params().get("5"));
  assertTrue(late.text().contains("now 8 days overdue"));
  assertEquals("0", shortMessage(longTitle, on(0).orElseThrow()).params().get("5"));
 }

 @Test void manualShortMessageNamesTheOwner() {
  ShortMessage m = shortManual(inv, due.plusDays(3));
  assertEquals("RENT_REMINDER_MANUAL", m.kind());
  assertTrue(m.text().startsWith("RentMove: reminder from Rahul: rent of Rs. 1,25,000.00"), m.text());
  assertTrue(m.text().contains("(3 days overdue)"));
  assertTrue(m.text().length() <= 160);
  assertEquals("3", m.params().get("5"));
  assertEquals("0", shortManual(inv, due.minusDays(3)).params().get("5"));
 }
}
