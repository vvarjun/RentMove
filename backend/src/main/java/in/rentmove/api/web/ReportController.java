package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.DepositService;
import in.rentmove.api.service.ReportService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

@RestController @RequestMapping("/api/reports")
public class ReportController {
 private final ReportService reports; private final UserRepository users;
 public ReportController(ReportService reports, UserRepository users) { this.reports = reports; this.users = users; }

 @GetMapping("/occupancy") public ReportService.OccupancyReport occupancy(@RequestParam(defaultValue = "12") int months, Authentication a) {
  return reports.occupancy(current(a), Math.max(1, Math.min(months, 24)));
 }
 @GetMapping("/forecast") public ReportService.ForecastReport forecast(@RequestParam(defaultValue = "6") int months, Authentication a) {
  return reports.forecast(current(a), Math.max(1, Math.min(months, 12)));
 }

 /** JSON by default; {@code format=csv} or {@code format=pdf} downloads it. Defaults to the financial year so far. */
 @GetMapping("/statement") public ResponseEntity<?> statement(
   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
   @RequestParam(defaultValue = "json") String format, Authentication a) {
  LocalDate[] fy = ReportService.financialYearToDate(DepositService.today());
  ReportService.Statement s = reports.statement(current(a), from == null ? fy[0] : from, to == null ? fy[1] : to);
  String name = "rentmove-statement-" + s.from() + "-to-" + s.to();
  return switch (format) {
   case "csv" -> file(reports.csv(s), new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8), name + ".csv");
   case "pdf" -> file(reports.pdf(s), MediaType.APPLICATION_PDF, name + ".pdf");
   case "json" -> ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(s);
   default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "format must be json, csv or pdf");
  };
 }

 private static ResponseEntity<byte[]> file(byte[] body, MediaType type, String filename) {
  return ResponseEntity.ok().contentType(type).header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
    .header(HttpHeaders.CACHE_CONTROL, "no-store").body(body);
 }
 private AppUser current(Authentication a) { return users.findByEmail(a.getName()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)); }
}
