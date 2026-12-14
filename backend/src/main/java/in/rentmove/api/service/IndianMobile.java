package in.rentmove.api.service;

import java.util.Optional;

/** Normalises an Indian mobile number to E.164 (+91 followed by 10 digits starting 6-9). */
public final class IndianMobile {
 private IndianMobile(){}

 /** Accepts "98765 43210", "098765-43210", "+91 98765 43210", "91 9876543210". Empty for anything else. */
 public static Optional<String> normalise(String input) {
  if (input == null) return Optional.empty();
  String digits = input.replaceAll("[\\s\\-().]", "");
  if (digits.startsWith("+")) {
   if (!digits.startsWith("+91")) return Optional.empty();
   digits = digits.substring(3);
  } else if (digits.length() == 12 && digits.startsWith("91")) {
   digits = digits.substring(2);
  } else if (digits.length() == 11 && digits.startsWith("0")) {
   digits = digits.substring(1);
  }
  return digits.matches("[6-9][0-9]{9}") ? Optional.of("+91" + digits) : Optional.empty();
 }

 /** "+91 98765 43210" for display. */
 public static String pretty(String e164) {
  if (e164 == null || e164.length() != 13) return e164;
  return e164.substring(0, 3) + " " + e164.substring(3, 8) + " " + e164.substring(8);
 }
}
