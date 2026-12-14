package in.rentmove.api.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Pure rules for rent reminders: which reminder (if any) an open invoice gets on a given day, and the
 * email text. No database or clock access, so it is unit-tested directly.
 *
 * <p>Schedule for an unpaid invoice, with the defaults (lead 3 days, every 7 days, 3 overdue reminders):
 * one "due soon" email 1-3 days before the due date, one on the due date, then an overdue email on days
 * 1, 8 and 15 after it. The owner gets a single email the first time the invoice is seen overdue.
 * Each step has a fixed dedupe key, so a missed day or a second run never sends the same step twice.
 */
public final class RentReminderPlan {
 private RentReminderPlan(){}

 public enum Kind { DUE_SOON, DUE_TODAY, OVERDUE }

 /** @param keySuffix appended to "RENT:&lt;invoice id&gt;:" to form the outbox dedupe key
  *  @param days days until due (DUE_SOON) or days late (OVERDUE); 0 on the due date */
 public record Step(Kind kind, String keySuffix, long days) {}

 public record Settings(int leadDays, int overdueEveryDays, int maxOverdueReminders) {
  public Settings {
   if (leadDays < 0) throw new IllegalArgumentException("leadDays must be >= 0");
   if (overdueEveryDays < 1) throw new IllegalArgumentException("overdueEveryDays must be >= 1");
   if (maxOverdueReminders < 0) throw new IllegalArgumentException("maxOverdueReminders must be >= 0");
  }
 }

 public record Invoice(long id, String invoiceNumber, String propertyTitle, String tenantName, String tenantEmail,
                       String ownerName, String ownerEmail, LocalDate dueDate, BigDecimal balance) {}

 public record Email(String kind, String to, String subject, String body, String dedupeKey) {}

 public static Optional<Step> stepFor(LocalDate dueDate, LocalDate today, Settings s) {
  long untilDue = ChronoUnit.DAYS.between(today, dueDate);
  if (untilDue > 0) {
   return untilDue <= s.leadDays() ? Optional.of(new Step(Kind.DUE_SOON, "DUE_SOON", untilDue)) : Optional.empty();
  }
  if (untilDue == 0) return Optional.of(new Step(Kind.DUE_TODAY, "DUE_TODAY", 0));
  long late = -untilDue;
  long round = (late - 1) / s.overdueEveryDays();
  if (round >= s.maxOverdueReminders()) return Optional.empty();
  return Optional.of(new Step(Kind.OVERDUE, "OVERDUE:" + round, late));
 }

 /** Emails for one automatic step: always the tenant; for an overdue invoice also the owner, once. */
 public static List<Email> emailsFor(Invoice inv, Step step) {
  List<Email> out = new ArrayList<>();
  String key = "RENT:" + inv.id() + ":";
  String due = date(inv.dueDate());
  String amount = rupees(inv.balance());
  String ref = "Invoice " + inv.invoiceNumber() + " for \"" + inv.propertyTitle() + "\"";
  String pay = "Pay or check the invoice on the Rent & bills page in RentMove.";
  switch (step.kind()) {
   case DUE_SOON -> out.add(new Email("RENT_DUE_SOON", inv.tenantEmail(),
     "Rent of " + amount + " due " + (step.days() == 1 ? "tomorrow" : "on " + due) + ": " + inv.propertyTitle(),
     hello(inv.tenantName()) + "Your rent of " + amount + " is due on " + due + " (in " + plural(step.days(), "day") + ").\n\n"
       + ref + ".\n\n" + pay + footer(), key + step.keySuffix()));
   case DUE_TODAY -> out.add(new Email("RENT_DUE_TODAY", inv.tenantEmail(),
     "Rent of " + amount + " is due today: " + inv.propertyTitle(),
     hello(inv.tenantName()) + "Your rent of " + amount + " is due today, " + due + ".\n\n" + ref + ".\n\n" + pay + footer(),
     key + step.keySuffix()));
   case OVERDUE -> {
    out.add(new Email("RENT_OVERDUE", inv.tenantEmail(),
      "Rent overdue: " + amount + " for " + inv.propertyTitle(),
      hello(inv.tenantName()) + "Your rent of " + amount + " was due on " + due + " and is now "
        + plural(step.days(), "day") + " overdue.\n\n" + ref + ".\n\n" + pay
        + " If you have already paid " + inv.ownerName() + " directly, ask them to record the payment so these reminders stop."
        + footer(), key + step.keySuffix()));
    out.add(new Email("RENT_OVERDUE_OWNER", inv.ownerEmail(),
      "Rent overdue from " + inv.tenantName() + ": " + inv.propertyTitle(),
      hello(inv.ownerName()) + inv.tenantName() + " has not paid " + amount + " of rent that was due on " + due + ".\n\n"
        + ref + ". RentMove has emailed the tenant a reminder and will send up to a few more.\n\n"
        + "If you were paid outside RentMove, record the payment on the Rent & bills page. You can turn automatic "
        + "reminders off for this tenancy there." + footer(), key + "OVERDUE:OWNER"));
   }
  }
  return out;
 }

 /** A reminder the owner asked for. At most one per invoice per day (the date is in the key). */
 public static Email manualEmail(Invoice inv, LocalDate today) {
  long untilDue = ChronoUnit.DAYS.between(today, inv.dueDate());
  String state = untilDue > 0 ? "is due on " + date(inv.dueDate())
    : untilDue == 0 ? "is due today"
    : "was due on " + date(inv.dueDate()) + " and is " + plural(-untilDue, "day") + " overdue";
  return new Email("RENT_REMINDER_MANUAL", inv.tenantEmail(),
    "Rent reminder from " + inv.ownerName() + ": " + inv.propertyTitle(),
    hello(inv.tenantName()) + inv.ownerName() + " sent you a reminder: your rent of " + rupees(inv.balance()) + " " + state + ".\n\n"
      + "Invoice " + inv.invoiceNumber() + " for \"" + inv.propertyTitle() + "\".\n\n"
      + "Pay or check the invoice on the Rent & bills page in RentMove.\n\nSent through RentMove at your landlord's request.",
    "RENT:" + inv.id() + ":MANUAL:" + today);
 }

 // ---------- SMS / WhatsApp ----------
 /**
  * A short phone message. {@code params} are the template variables, numbered as WhatsApp and
  * DLT-registered SMS templates expect: 1 tenant's first name, 2 amount, 3 property, 4 due date,
  * 5 days overdue (0 when not overdue). Register templates with that order (docs/DEPLOY.md).
  */
 public record ShortMessage(String kind, String text, java.util.Map<String, String> params) {}

 public static ShortMessage shortMessage(Invoice inv, Step step) {
  String amount = rupees(inv.balance()), prop = shortTitle(inv.propertyTitle()), due = date(inv.dueDate());
  return switch (step.kind()) {
   case DUE_SOON -> shortMsg("RENT_DUE_SOON", "RentMove: rent of " + amount + " for " + prop + " is due on " + due
     + ". Pay on RentMove > Rent & bills.", inv, 0);
   case DUE_TODAY -> shortMsg("RENT_DUE_TODAY", "RentMove: rent of " + amount + " for " + prop + " is due today, " + due
     + ". Pay on RentMove > Rent & bills.", inv, 0);
   case OVERDUE -> shortMsg("RENT_OVERDUE", "RentMove: rent of " + amount + " for " + prop + " was due " + due + ", now "
     + plural(step.days(), "day") + " overdue. Please pay, or ask your owner to record it.", inv, step.days());
  };
 }

 public static ShortMessage shortManual(Invoice inv, LocalDate today) {
  long untilDue = ChronoUnit.DAYS.between(today, inv.dueDate());
  String state = untilDue > 0 ? "is due on " + date(inv.dueDate()) : untilDue == 0 ? "is due today"
    : "was due on " + date(inv.dueDate()) + " (" + plural(-untilDue, "day") + " overdue)";
  return shortMsg("RENT_REMINDER_MANUAL", "RentMove: reminder from " + firstName(inv.ownerName()) + ": rent of "
    + rupees(inv.balance()) + " for " + shortTitle(inv.propertyTitle()) + " " + state + ".", inv, Math.max(0, -untilDue));
 }

 private static ShortMessage shortMsg(String kind, String text, Invoice inv, long daysLate) {
  var params = new java.util.LinkedHashMap<String, String>();
  params.put("1", firstName(inv.tenantName()));
  params.put("2", rupees(inv.balance()));
  params.put("3", shortTitle(inv.propertyTitle()));
  params.put("4", date(inv.dueDate()));
  params.put("5", String.valueOf(daysLate));
  return new ShortMessage(kind, text, java.util.Collections.unmodifiableMap(params));
 }
 static String shortTitle(String title) {
  String t = title == null ? "" : title.trim().replaceAll("\\s+", " ");
  if (t.length() <= 30) return t;
  String cut = t.substring(0, 27);
  int space = cut.lastIndexOf(' ');
  return (space >= 15 ? cut.substring(0, space) : cut).trim() + "...";  // break at a word when one is close
 }
 static String firstName(String name) {
  String n = name == null ? "" : name.trim();
  return n.isEmpty() ? "there" : n.split("\\s+")[0];
 }

 /** "Rs. 1,25,000.00": Indian digit grouping (lakh/crore), which java.text does not produce. */
 static String rupees(BigDecimal amount) {
  String plain = amount.setScale(2, RoundingMode.HALF_UP).abs().toPlainString();
  String whole = plain.substring(0, plain.indexOf('.')), paise = plain.substring(plain.indexOf('.'));
  StringBuilder b = new StringBuilder();
  int n = whole.length();
  for (int i = 0; i < n; i++) {
   int after = n - i - 1; // digits still to come
   b.append(whole.charAt(i));
   if (after == 3 || (after > 3 && (after - 3) % 2 == 0)) b.append(',');
  }
  return "Rs. " + (amount.signum() < 0 ? "-" : "") + b + paise;
 }
 static String date(LocalDate d) { return d.format(DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)); }
 private static String plural(long n, String word) { return n + " " + word + (n == 1 ? "" : "s"); }
 private static String hello(String name) { return "Hello" + (name == null || name.isBlank() ? "" : " " + name.trim()) + ",\n\n"; }
 private static String footer() { return "\n\nThis is an automatic reminder from RentMove."; }
}
