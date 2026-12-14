package in.rentmove.api.service;

import java.util.regex.Pattern;

/** How an email becomes an in-app notification: where it links to and the short text shown under the bell. */
public final class NotificationRules {
 private NotificationRules() {}
 public static final int SUMMARY_LENGTH = 280;
 private static final Pattern GREETING = Pattern.compile("^(Hello|Hi|Dear)[^\\n]{0,80},\\s*\\n+");

 /** The page that deals with this kind of event. */
 public static String link(String kind) {
  if (kind == null) return "/dashboard";
  if (kind.startsWith("RENT_") || kind.startsWith("INVOICE") || kind.startsWith("BILL")) return "/invoices";
  if (kind.startsWith("DEPOSIT_") || kind.startsWith("INSPECTION_")) return "/deposits";
  if (kind.startsWith("MAINTENANCE_")) return "/maintenance";
  if (kind.startsWith("TENANCY_") || kind.startsWith("RENEWAL_") || kind.startsWith("AGREEMENT_")) return "/rentals";
  if (kind.startsWith("DOCUMENT_")) return "/documents";
  if (kind.startsWith("ENQUIRY") || kind.startsWith("MESSAGE")) return "/messages";
  return "/dashboard";
 }

 /** The email body without its greeting, on one line, cut at a word boundary. */
 public static String summary(String body) {
  if (body == null) return null;
  String s = GREETING.matcher(body.strip()).replaceFirst("").replaceAll("\\s+", " ").strip();
  if (s.length() <= SUMMARY_LENGTH) return s;
  int cut = s.lastIndexOf(' ', SUMMARY_LENGTH - 1);
  return s.substring(0, cut > SUMMARY_LENGTH / 2 ? cut : SUMMARY_LENGTH - 1) + "…";
 }
}
