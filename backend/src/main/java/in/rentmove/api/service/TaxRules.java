package in.rentmove.api.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.regex.Pattern;

/**
 * Indian tax rules RentMove applies. Pure functions; no clock or database.
 * <ul>
 * <li>GST: renting a residential dwelling for residential use is exempt; RentMove's own fees (commission, Premium)
 *     carry 18% GST, split CGST + SGST within a state and IGST across states. Fees are treated as GST-inclusive.</li>
 * <li>TDS under section 194-IB: an individual or HUF tenant (not under tax audit) paying more than Rs 50,000 rent
 *     for a month deducts 2% (5% before 1 October 2024; 20% if the landlord has no PAN) once a year, from the rent for
 *     the last month of the financial year or of the tenancy if earlier, capped at that month's rent, and deposits it
 *     with Form 26QC within 30 days of the end of that month.</li>
 * </ul>
 * This is guidance for the figures RentMove shows, not tax advice.
 */
public final class TaxRules {
 private TaxRules() {}

 public static final BigDecimal GST_RATE = new BigDecimal("0.18");
 public static final BigDecimal TDS_THRESHOLD = new BigDecimal("50000");
 public static final LocalDate TDS_2PCT_FROM = LocalDate.of(2024, 10, 1);
 /** RentMove's own place of business, for deciding CGST + SGST or IGST. */
 public static final String PLATFORM_STATE_CODE = "32"; // Kerala

 private static final Pattern PAN = Pattern.compile("^[A-Z]{5}[0-9]{4}[A-Z]$");
 private static final Pattern GSTIN = Pattern.compile("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$");
 private static final String BASE36 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";

 public record GstSplit(BigDecimal gross, BigDecimal taxable, BigDecimal cgst, BigDecimal sgst, BigDecimal igst) {}
 public record Tds(boolean applies, BigDecimal ratePercent, BigDecimal amount, YearMonth deductionMonth, LocalDate form26qcDue,
                   LocalDate form16cDue, String reason) {}

 public static boolean validPan(String pan) { return pan != null && PAN.matcher(pan).matches(); }

 /** Format, the PAN inside it, a real state code and the check character. */
 public static boolean validGstin(String g) {
  if (g == null || !GSTIN.matcher(g).matches()) return false;
  int state = Integer.parseInt(g.substring(0, 2));
  if (state < 1 || state > 38 && state != 97 && state != 99) return false;
  return g.charAt(14) == gstinCheckChar(g.substring(0, 14));
 }

 static char gstinCheckChar(String first14) {
  int sum = 0;
  for (int i = 0; i < 14; i++) {
   int product = BASE36.indexOf(first14.charAt(i)) * (i % 2 == 0 ? 1 : 2);
   sum += product / 36 + product % 36;
  }
  return BASE36.charAt((36 - sum % 36) % 36);
 }

 /** The GST inside a GST-inclusive fee. Intra-state when the buyer's GSTIN state (or, unregistered, their state) is RentMove's. */
 public static GstSplit splitInclusive(BigDecimal gross, String buyerStateCode) {
  BigDecimal taxable = gross.divide(BigDecimal.ONE.add(GST_RATE), 2, RoundingMode.HALF_UP);
  BigDecimal tax = gross.subtract(taxable);
  if (PLATFORM_STATE_CODE.equals(buyerStateCode)) {
   BigDecimal half = tax.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
   return new GstSplit(m(gross), taxable, half, tax.subtract(half), m(BigDecimal.ZERO));
  }
  return new GstSplit(m(gross), taxable, m(BigDecimal.ZERO), m(BigDecimal.ZERO), m(tax));
 }

 /** GST on rent: exempt for homes let to live in; a plot or other use may be taxable if the owner is GST-registered. */
 public static String rentGst(String propertyType) {
  return "PLOT".equals(propertyType)
    ? "Renting land is not covered by the residential exemption; GST at 18% applies if the owner is GST-registered."
    : "Exempt: renting a residential dwelling for use as a residence (GST notification 12/2017, entry 12).";
 }

 /** The financial year (April to March) containing {@code d}, named by the year it starts. */
 public static int financialYear(LocalDate d) { return d.getMonthValue() >= 4 ? d.getYear() : d.getYear() - 1; }

 /**
  * TDS for one tenancy in financial year {@code fy}.
  * @param monthlyRent the agreed monthly rent
  * @param rentInYear rent for the months of the year within the tenancy (late fees excluded)
  * @param tenancyEnd the tenancy's last day (null if open-ended)
  * @param landlordHasPan whether the landlord has given a valid PAN
  */
 public static Tds tds194IB(int fy, BigDecimal monthlyRent, BigDecimal rentInYear, LocalDate tenancyEnd, boolean landlordHasPan) {
  if (monthlyRent.compareTo(TDS_THRESHOLD) <= 0)
   return new Tds(false, BigDecimal.ZERO, m(BigDecimal.ZERO), null, null, null, "Rent is Rs 50,000 a month or less, so section 194-IB does not apply.");
  YearMonth fyEnd = YearMonth.of(fy + 1, 3);
  YearMonth month = tenancyEnd != null && YearMonth.from(tenancyEnd).isBefore(fyEnd) ? YearMonth.from(tenancyEnd) : fyEnd;
  BigDecimal rate = !landlordHasPan ? new BigDecimal("20") : month.atEndOfMonth().isBefore(TDS_2PCT_FROM) ? new BigDecimal("5") : new BigDecimal("2");
  BigDecimal amount = rentInYear.multiply(rate).movePointLeft(2).min(monthlyRent).setScale(0, RoundingMode.HALF_UP).setScale(2);
  LocalDate due26qc = month.atEndOfMonth().plusDays(30);
  return new Tds(true, rate, amount, month, due26qc, due26qc.plusDays(15),
    landlordHasPan ? "Rent is more than Rs 50,000 a month." : "Rent is more than Rs 50,000 a month and the landlord has not given a PAN, so 20% applies.");
 }

 private static BigDecimal m(BigDecimal v) { return v.setScale(2, RoundingMode.HALF_UP); }
}
