package in.rentmove.api.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** Occupancy, forecast and CSV rules behind owner reports. Pure functions; no clock or database. */
public final class ReportRules {
 private ReportRules() {}

 /** Days a property is let, both ends inclusive. {@code last} may be null for an open-ended tenancy. */
 public record Span(LocalDate first, LocalDate last) {}
 /** A tenancy's monthly rent between two dates, both inclusive. */
 public record Lease(BigDecimal rent, LocalDate start, LocalDate end) {}
 public record Occupancy(int occupiedDays, int countedDays, BigDecimal percent) {}
 public record ForecastMonth(String month, BigDecimal expectedRent, int leasesEnding) {}

 /**
  * Occupied days in {@code month}, counted up to {@code today} so the current month is not diluted by days
  * yet to come. Overlapping spans (a stay inside a tenancy, say) count once. Months after today count nothing.
  */
 public static Occupancy occupancy(List<Span> spans, YearMonth month, LocalDate today) {
  LocalDate first = month.atDay(1), last = month.atEndOfMonth();
  if (today.isBefore(last)) last = today;
  if (last.isBefore(first)) return new Occupancy(0, 0, null);
  int counted = last.getDayOfMonth();
  BitSet days = new BitSet(counted);
  for (Span s : spans) {
   LocalDate a = s.first().isBefore(first) ? first : s.first();
   LocalDate b = s.last() == null || s.last().isAfter(last) ? last : s.last();
   if (!b.isBefore(a)) days.set(a.getDayOfMonth() - 1, b.getDayOfMonth());
  }
  int occupied = days.cardinality();
  return new Occupancy(occupied, counted, BigDecimal.valueOf(occupied * 100L).divide(BigDecimal.valueOf(counted), 1, RoundingMode.HALF_UP));
 }

 /** Rent expected in each of the {@code months} months from {@code from}, prorated by days for leases that start or end mid-month. */
 public static List<ForecastMonth> forecast(List<Lease> leases, YearMonth from, int months) {
  List<ForecastMonth> out = new ArrayList<>();
  for (int i = 0; i < months; i++) {
   YearMonth m = from.plusMonths(i);
   LocalDate first = m.atDay(1), last = m.atEndOfMonth();
   BigDecimal total = BigDecimal.ZERO; int ending = 0;
   for (Lease l : leases) {
    LocalDate a = l.start().isAfter(first) ? l.start() : first;
    LocalDate b = l.end() == null || l.end().isAfter(last) ? last : l.end();
    if (b.isBefore(a)) continue;
    int days = b.getDayOfMonth() - a.getDayOfMonth() + 1;
    total = total.add(l.rent().multiply(BigDecimal.valueOf(days)).divide(BigDecimal.valueOf(m.lengthOfMonth()), 2, RoundingMode.HALF_UP));
    if (l.end() != null && !l.end().isBefore(first) && !l.end().isAfter(last)) ending++;
   }
   out.add(new ForecastMonth(m.toString(), total.setScale(2, RoundingMode.HALF_UP), ending));
  }
  return out;
 }

 /**
  * One CSV line (RFC 4180). Text a spreadsheet would run as a formula (starting =, +, -, @, tab or CR) is
  * prefixed with an apostrophe; plain numbers are left alone so they stay numbers.
  */
 public static String csvLine(Object... cells) {
  StringBuilder sb = new StringBuilder();
  for (int i = 0; i < cells.length; i++) {
   if (i > 0) sb.append(',');
   Object c = cells[i];
   if (c == null) continue;
   String s = c instanceof BigDecimal b ? b.toPlainString() : c.toString();
   if (!(c instanceof Number) && !s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
   if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) s = '"' + s.replace("\"", "\"\"") + '"';
   sb.append(s);
  }
  return sb.append("\r\n").toString();
 }
}
