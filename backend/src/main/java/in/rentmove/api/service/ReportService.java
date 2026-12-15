package in.rentmove.api.service;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.service.ReportRules.ForecastMonth;
import in.rentmove.api.service.ReportRules.Lease;
import in.rentmove.api.service.ReportRules.Occupancy;
import in.rentmove.api.service.ReportRules.Span;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Owner reports (occupancy history and an income forecast) and statements for owners and tenants.
 * Statements cover rent and bills charged and every successful payment in or out, as CSV or PDF;
 * a tenant's PDF ends with rent paid per landlord, the figures an HRA claim needs.
 */
@Service
public class ReportService {
 public static final int MAX_STATEMENT_DAYS = 731;
 private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

 public record PropertyOccupancy(Long propertyId, String title, String city, List<Occupancy> months, BigDecimal average) {}
 public record OccupancyReport(List<String> months, List<PropertyOccupancy> properties, List<BigDecimal> portfolio, String note) {}
 public record ForecastLease(Long agreementId, String propertyTitle, String tenantName, BigDecimal rent, LocalDate start, LocalDate end, boolean noticeGiven) {}
 public record ForecastReport(List<ForecastMonth> months, List<ForecastLease> leases, BigDecimal total, String note) {}
 /** One statement line, from the reader's side: billed (charged), money in and money out. */
 public record Line(LocalDate date, String entry, String reference, String property, String party,
                    BigDecimal billed, BigDecimal moneyIn, BigDecimal moneyOut) {}
 public record RentPaid(String property, String address, String landlord, BigDecimal paid) {}
 public record Statement(String name, String email, String role, LocalDate from, LocalDate to, List<Line> lines,
                         BigDecimal billed, BigDecimal moneyIn, BigDecimal moneyOut, List<RentPaid> rentPaid) {}

 private final JdbcTemplate jdbc;
 public ReportService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

 // ------------------------------------------------------------------ occupancy
 public OccupancyReport occupancy(AppUser owner, int months) {
  requireOwner(owner);
  LocalDate today = DepositService.today();
  YearMonth last = YearMonth.from(today);
  List<YearMonth> span = new ArrayList<>();
  for (int i = months - 1; i >= 0; i--) span.add(last.minusMonths(i));
  Map<Long, List<Span>> spans = new HashMap<>();
  jdbc.query("""
    select property_id, start_date,
           case when status = 'TERMINATED' and terminated_at is not null
                then least(coalesce(end_date, (terminated_at at time zone 'Asia/Kolkata')::date), (terminated_at at time zone 'Asia/Kolkata')::date)
                else end_date end as last_day
      from agreements where owner_id = ? and status in ('ACTIVE', 'TERMINATED')
    union all
    select property_id, check_in, check_out - 1 from short_stay_bookings where owner_id = ? and status = 'CONFIRMED'
    """, rs -> {
   spans.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new Span(rs.getDate(2).toLocalDate(), date(rs.getDate(3))));
  }, owner.id, owner.id);
  List<PropertyOccupancy> rows = new ArrayList<>();
  int[] occ = new int[span.size()], counted = new int[span.size()];
  // Rentals only: occupancy means nothing for a listing that is for sale.
  jdbc.query("select id, title, city, (created_at at time zone 'Asia/Kolkata')::date from properties where owner_id = ? and category = 'RENT' order by id", rs -> {
   long id = rs.getLong(1);
   List<Span> mine = spans.getOrDefault(id, List.of());
   // Months before the home was listed (or first let, if that was earlier) are left blank, not shown as empty.
   LocalDate since = mine.stream().map(Span::first).reduce(rs.getDate(4).toLocalDate(), (x, y) -> x.isBefore(y) ? x : y);
   List<Occupancy> cells = new ArrayList<>();
   int o = 0, c = 0;
   for (int i = 0; i < span.size(); i++) {
    Occupancy x = span.get(i).atEndOfMonth().isBefore(since) ? new Occupancy(0, 0, null) : ReportRules.occupancy(mine, span.get(i), today);
    cells.add(x); o += x.occupiedDays(); c += x.countedDays(); occ[i] += x.occupiedDays(); counted[i] += x.countedDays();
   }
   rows.add(new PropertyOccupancy(id, rs.getString(2), rs.getString(3), cells, pct(o, c)));
  }, owner.id);
  List<BigDecimal> portfolio = new ArrayList<>();
  for (int i = 0; i < span.size(); i++) portfolio.add(pct(occ[i], counted[i]));
  return new OccupancyReport(span.stream().map(YearMonth::toString).toList(), rows, portfolio,
    "Days let under a signed agreement or a confirmed short stay, as a share of the days in the month so far.");
 }

 // ------------------------------------------------------------------ forecast
 public ForecastReport forecast(AppUser owner, int months) {
  requireOwner(owner);
  YearMonth from = YearMonth.from(DepositService.today());
  List<ForecastLease> leases = jdbc.query("""
    select a.id, p.title, t.name, a.rent_amount, a.start_date, a.end_date, a.notice_given_at is not null
      from agreements a join properties p on p.id = a.property_id join app_users t on t.id = a.tenant_id
     where a.owner_id = ? and a.status = 'ACTIVE' and (a.end_date is null or a.end_date >= ?) order by a.start_date
    """, (rs, i) -> new ForecastLease(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4),
      rs.getDate(5).toLocalDate(), date(rs.getDate(6)), rs.getBoolean(7)), owner.id, Date.valueOf(from.atDay(1)));
  List<ForecastMonth> f = ReportRules.forecast(leases.stream().map(l -> new Lease(l.rent(), l.start(), l.end())).toList(), from, months);
  return new ForecastReport(f, leases, f.stream().map(ForecastMonth::expectedRent).reduce(BigDecimal.ZERO, BigDecimal::add),
    "Rent from signed agreements only, prorated for months a tenancy starts or ends. Agreements end on the date agreed or "
      + "the move-out date in a notice; nothing is assumed about renewals or new tenants.");
 }

 // ------------------------------------------------------------------ statement
 public Statement statement(AppUser user, LocalDate from, LocalDate to) {
  if (from == null || to == null || to.isBefore(from)) throw bad("Choose a start date on or before the end date");
  if (from.plusDays(MAX_STATEMENT_DAYS).isBefore(to)) throw bad("A statement can cover at most two years");
  List<Line> lines = new ArrayList<>();
  Date f = Date.valueOf(from), t = Date.valueOf(to);
  jdbc.query("""
    select i.due_date, i.invoice_number, i.amount, i.late_fee, i.period_start, i.period_end, p.title,
           case when i.owner_id = ? then tu.name else ou.name end as party
      from rent_invoices i join agreements a on a.id = i.agreement_id join properties p on p.id = a.property_id
      join app_users tu on tu.id = i.tenant_id join app_users ou on ou.id = i.owner_id
     where (i.owner_id = ? or i.tenant_id = ?) and i.status <> 'VOID' and i.due_date between ? and ?
    """, rs -> {
   BigDecimal fee = rs.getBigDecimal(4);
   lines.add(new Line(rs.getDate(1).toLocalDate(), "Rent " + DAY.format(rs.getDate(5).toLocalDate()) + " to " + DAY.format(rs.getDate(6).toLocalDate())
     + (fee.signum() > 0 ? " (incl. Rs " + fee.stripTrailingZeros().toPlainString() + " late fee)" : ""),
     rs.getString(2), rs.getString(7), rs.getString(8), rs.getBigDecimal(3), null, null));
  }, user.id, user.id, user.id, f, t);
  jdbc.query("""
    select b.due_date, b.bill_type, b.bill_number, b.amount, p.title, case when b.owner_id = ? then tu.name else ou.name end
      from utility_bills b join properties p on p.id = b.property_id
      join app_users tu on tu.id = b.tenant_id join app_users ou on ou.id = b.owner_id
     where (b.owner_id = ? or b.tenant_id = ?) and b.status <> 'VOID' and b.due_date between ? and ?
    """, rs -> { lines.add(new Line(rs.getDate(1).toLocalDate(), capital(rs.getString(2)) + " bill", rs.getString(3), rs.getString(5),
     rs.getString(6), rs.getBigDecimal(4), null, null)); }, user.id, user.id, user.id, f, t);
  jdbc.query("""
    select (p.paid_at at time zone 'Asia/Kolkata')::date, p.payment_type, coalesce(i.invoice_number, p.reference), p.method, p.amount,
           pr.title, payer.name, payee.name, p.payee_id = ? as incoming
      from payments p
      left join rent_invoices i on i.id = p.invoice_id
      left join utility_bills b on b.id = p.bill_id
      left join agreements a on a.id = coalesce(p.agreement_id, i.agreement_id, b.agreement_id)
      left join properties pr on pr.id = coalesce(a.property_id, b.property_id)
      join app_users payer on payer.id = p.payer_id
      left join app_users payee on payee.id = p.payee_id
     where p.status = 'SUCCESS' and (p.payee_id = ? or p.payer_id = ?)
       and (p.paid_at at time zone 'Asia/Kolkata')::date between ? and ?
    """, rs -> {
   boolean in = rs.getBoolean(9);
   String type = rs.getString(2), method = rs.getString(4);
   String entry = switch (type) {
    case "RENT" -> in ? "Rent received" : "Rent paid";
    case "BILL" -> in ? "Bill payment received" : "Bill paid";
    case "DEPOSIT" -> in ? "Deposit received" : "Deposit paid";
    case "COMMISSION" -> "RentMove commission";
    case "SUBSCRIPTION" -> "RentMove Premium";
    default -> capital(type);
   } + (method == null ? "" : " (" + method(method) + ")");
   BigDecimal amt = rs.getBigDecimal(5);
   lines.add(new Line(rs.getDate(1).toLocalDate(), entry, rs.getString(3), rs.getString(6), in ? rs.getString(7) : rs.getString(8),
     null, in ? amt : null, in ? null : amt));
  }, user.id, user.id, user.id, f, t);
  jdbc.query("""
    select s.check_in, s.check_out, s.id, s.total, s.owner_payout, s.commission_amount, p.title, s.owner_id = ?,
           case when s.owner_id = ? then g.name else o.name end
      from short_stay_bookings s join properties p on p.id = s.property_id
      join app_users g on g.id = s.guest_id join app_users o on o.id = s.owner_id
     where (s.owner_id = ? or s.guest_id = ?) and s.status = 'CONFIRMED' and s.check_in between ? and ?
    """, rs -> {
   boolean host = rs.getBoolean(8);
   String nights = DAY.format(rs.getDate(1).toLocalDate()) + " to " + DAY.format(rs.getDate(2).toLocalDate());
   lines.add(host
     ? new Line(rs.getDate(1).toLocalDate(), "Short stay " + nights + " (Rs " + rs.getBigDecimal(6).toPlainString() + " commission deducted)",
         "STAY-" + rs.getLong(3), rs.getString(7), rs.getString(9), null, rs.getBigDecimal(5), null)
     : new Line(rs.getDate(1).toLocalDate(), "Short stay " + nights, "STAY-" + rs.getLong(3), rs.getString(7), rs.getString(9),
         null, null, rs.getBigDecimal(4)));
  }, user.id, user.id, user.id, user.id, f, t);
  lines.sort(Comparator.comparing(Line::date).thenComparing(l -> l.billed() == null ? 1 : 0).thenComparing(Line::entry));

  List<RentPaid> rentPaid = user.role == AppUser.Role.OWNER ? List.of() : jdbc.query("""
    select pr.title, concat_ws(', ', pr.locality, pr.city, pr.state), o.name, sum(p.amount)
      from payments p join rent_invoices i on i.id = p.invoice_id join agreements a on a.id = i.agreement_id
      join properties pr on pr.id = a.property_id join app_users o on o.id = a.owner_id
     where p.status = 'SUCCESS' and p.payment_type = 'RENT' and p.payer_id = ?
       and (p.paid_at at time zone 'Asia/Kolkata')::date between ? and ?
     group by pr.id, pr.title, pr.locality, pr.city, pr.state, o.name order by pr.title
    """, (rs, i) -> new RentPaid(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4)), user.id, f, t);
  return new Statement(user.name, user.email, user.role.name(), from, to, lines, sum(lines, Line::billed), sum(lines, Line::moneyIn),
    sum(lines, Line::moneyOut), rentPaid);
 }

 public byte[] csv(Statement s) {
  StringBuilder sb = new StringBuilder("﻿"); // BOM so Excel reads UTF-8
  sb.append(ReportRules.csvLine("Date", "Entry", "Reference", "Property", "With", "Billed", "Money in", "Money out"));
  for (Line l : s.lines())
   sb.append(ReportRules.csvLine(l.date(), l.entry(), l.reference(), l.property(), l.party(), l.billed(), l.moneyIn(), l.moneyOut()));
  sb.append(ReportRules.csvLine(null, "Total", null, null, null, s.billed(), s.moneyIn(), s.moneyOut()));
  return sb.toString().getBytes(StandardCharsets.UTF_8);
 }

 public byte[] pdf(Statement s) {
  SimplePdf pdf = new SimplePdf("RentMove statement - " + s.name() + " - " + s.from() + " to " + s.to());
  pdf.title("Statement");
  pdf.fields("Name", s.name(), "Email", s.email(), "Period", DAY.format(s.from()) + " to " + DAY.format(s.to()),
    "Generated", DAY.format(DepositService.today()));
  pdf.fields("Billed", rs(s.billed()), "Money in", rs(s.moneyIn()), "Money out", rs(s.moneyOut()));
  pdf.heading("Entries");
  if (s.lines().isEmpty()) pdf.paragraph("Nothing was billed or paid in this period.");
  else {
   List<String[]> rows = new ArrayList<>();
   for (Line l : s.lines())
    rows.add(new String[]{DAY.format(l.date()), l.entry() + (l.party() == null ? "" : " - " + l.party()), nz(l.reference()), nz(l.property()),
      amount(l.billed()), amount(l.moneyIn()), amount(l.moneyOut())});
   rows.add(new String[]{"", "Total", "", "", amount(s.billed()), amount(s.moneyIn()), amount(s.moneyOut())});
   pdf.table(new String[]{"Date", "Entry", "Reference", "Property", "Billed", "In", "Out"},
     new float[]{58, 122, 80, 73, 54, 54, 54}, rows, false, false, false, false, true, true, true);
  }
  if (!s.rentPaid().isEmpty()) {
   pdf.heading("Rent paid in this period");
   List<String[]> rows = s.rentPaid().stream().map(r -> new String[]{r.property(), nz(r.address()), r.landlord(), rs(r.paid())}).toList();
   pdf.table(new String[]{"Property", "Address", "Landlord", "Rent paid"}, new float[]{165, 135, 105, 90}, rows, false, false, false, true);
   pdf.small("For a house rent allowance (HRA) claim, give your employer these totals with rent receipts. If the rent you pay in "
     + "a financial year is more than Rs 1,00,000, the landlord's PAN is also required.");
  }
  pdf.small("Billed is rent and bills charged for the period by due date. Money in and out are payments recorded in RentMove "
    + "on the day they were paid. Payments made outside RentMove appear only if they were recorded here.");
  return pdf.bytes();
 }

 /** The current Indian financial year so far, the default statement period. */
 public static LocalDate[] financialYearToDate(LocalDate today) {
  LocalDate start = LocalDate.of(today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1, 4, 1);
  return new LocalDate[]{start, today};
 }

 private static void requireOwner(AppUser u) {
  if (u.role != AppUser.Role.OWNER) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Owner account required");
 }
 private static BigDecimal pct(int n, int d) { return d == 0 ? null : BigDecimal.valueOf(n * 100L).divide(BigDecimal.valueOf(d), 1, java.math.RoundingMode.HALF_UP); }
 private static LocalDate date(Date d) { return d == null ? null : d.toLocalDate(); }
 private static BigDecimal sum(List<Line> lines, java.util.function.Function<Line, BigDecimal> f) {
  return lines.stream().map(f).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, java.math.RoundingMode.HALF_UP);
 }
 private static String capital(String s) { s = s.replace('_', ' ').toLowerCase(Locale.ROOT); return Character.toUpperCase(s.charAt(0)) + s.substring(1); }
 public static String method(String m) {
  return switch (m) { case "UPI" -> "UPI"; case "NETBANKING" -> "net banking"; case "AUTO_DEBIT" -> "auto-debit"; case "MOCK" -> "test payment";
   default -> m.replace('_', ' ').toLowerCase(Locale.ROOT); };
 }
 private static String nz(String s) { return s == null ? "" : s; }
 private static String amount(BigDecimal b) { return b == null ? "" : String.format(Locale.ENGLISH, "%,.2f", b); }
 private static String rs(BigDecimal b) { return "Rs " + amount(b); }
 private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
}
