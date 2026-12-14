package in.rentmove.api.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/**
 * Stamp duty on a residential lease, from the Kerala Stamp Act, 1959, Schedule serial number 33 as
 * substituted by the Kerala Finance Act, 2024 (Act 18 of 2024), in force from 1 April 2024:
 * <ul>
 *  <li>(a) term less than one year: Rs. 500, flat;</li>
 *  <li>(b) 1 to 5 years: conveyance duty on 10% of the value of the property (minimum Rs. 500);</li>
 *  <li>(c) over 5 to 10 years: on 20% (minimum Rs. 1,000); (d) over 10 to 20 years: on 35% (minimum Rs. 2,000);</li>
 *  <li>(e) over 20 to 30 years: on 60%; (f) over 30 years or no definite term: on 90%.</li>
 * </ul>
 * For bands (b) onwards the value is the whole rent payable plus any premium or advance, or the
 * proportionate fair value of the land, whichever is higher (Explanations II and III); that needs a
 * valuation, so only the band is reported. A renewal period written into the lease counts as part of
 * the term (Explanation IV). Registration is compulsory for leases of a year or more (Registration
 * Act, 1908, s.17(1)(d)). This is guidance, not legal advice.
 */
public final class StampDuty {
 private StampDuty(){}

 public static final BigDecimal KERALA_SHORT_LEASE = new BigDecimal("500");
 public static final String SOURCE = "Kerala Stamp Act, 1959, Schedule No. 33 (as substituted by the Kerala Finance Act, 2024, from 1 April 2024)";

 public record Estimate(String state, boolean kerala, Long termDays, String band, BigDecimal duty, String basis,
                        Integer valuePercent, BigDecimal minimumDuty, boolean registrationCompulsory, String advice) {}

 /** @param end inclusive last day of the lease, or null for no definite term */
 public static Estimate lease(String state, LocalDate start, LocalDate end) {
  if (start == null) throw new IllegalArgumentException("start date is required");
  if (end != null && end.isBefore(start)) throw new IllegalArgumentException("the end date is before the start date");
  boolean kerala = state != null && state.trim().toLowerCase(Locale.ROOT).equals("kerala");
  Long days = end == null ? null : ChronoUnit.DAYS.between(start, end) + 1;
  boolean underOneYear = end != null && end.plusDays(1).isBefore(start.plusYears(1));
  boolean registration = !underOneYear;
  if (!kerala)
   return new Estimate(state, false, days, null, null, null, null, null, registration,
     "RentMove only knows Kerala's rates. Check the stamp duty for " + (state == null || state.isBlank() ? "your state" : state.trim())
       + " with the state's registration department or a licensed advocate.");
  if (underOneYear)
   return new Estimate(state, true, days, "LESS_THAN_ONE_YEAR", KERALA_SHORT_LEASE,
     SOURCE + ", item (a): lease for a term less than one year.", null, null, false,
     "Buy Rs. 500 non-judicial stamp paper (or an e-stamp of that value) and print the agreement on it. "
       + "Registration is optional for a term under one year. If the agreement provides for a renewal period, "
       + "that period counts towards the term.");
  LocalDate after = end == null ? null : end.plusDays(1);  // first day after the lease
  String band; int pct; BigDecimal min;
  if (end == null) { band = "NO_DEFINITE_TERM"; pct = 90; min = null; }
  else if (!after.isAfter(start.plusYears(5))) { band = "ONE_TO_FIVE_YEARS"; pct = 10; min = KERALA_SHORT_LEASE; }
  else if (!after.isAfter(start.plusYears(10))) { band = "FIVE_TO_TEN_YEARS"; pct = 20; min = new BigDecimal("1000"); }
  else if (!after.isAfter(start.plusYears(20))) { band = "TEN_TO_TWENTY_YEARS"; pct = 35; min = new BigDecimal("2000"); }
  else if (!after.isAfter(start.plusYears(30))) { band = "TWENTY_TO_THIRTY_YEARS"; pct = 60; min = null; }
  else { band = "OVER_THIRTY_YEARS"; pct = 90; min = null; }
  return new Estimate(state, true, days, band, null,
    SOURCE + ": same duty as a conveyance on " + pct + "% of the value of the property"
      + (min == null ? "." : ", minimum Rs. " + min.toPlainString() + "."),
    pct, min, true,
    "For a term of one year or more the duty depends on the value of the property: the whole rent payable plus any "
      + "advance or premium, or the land's proportionate fair value, whichever is higher. The lease must also be "
      + "registered. Ask the Sub Registrar's office or a licensed advocate for the exact amount.");
 }
}
