package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.DepositService;
import in.rentmove.api.service.ReportService;
import in.rentmove.api.service.TaxRules;
import in.rentmove.api.service.TaxService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

@RestController @RequestMapping("/api/tax")
public class TaxController {
 private final TaxService tax; private final UserRepository users;
 public TaxController(TaxService tax, UserRepository users) { this.tax = tax; this.users = users; }

 @GetMapping("/profile") public TaxService.Profile profile(Authentication a) { return tax.profile(current(a)); }
 @PutMapping("/profile") public TaxService.Profile save(@Valid @RequestBody TaxService.Profile p, Authentication a) { return tax.save(current(a), p); }

 /** The owner's GST summary or the tenant's TDS summary for a financial year (default: the current one). */
 @GetMapping("/summary") public Object summary(@RequestParam(required = false) Integer fy, Authentication a) {
  AppUser u = current(a);
  int year = fy == null ? TaxRules.financialYear(DepositService.today()) : fy;
  if (year < 2017 || year > TaxRules.financialYear(DepositService.today()) + 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a financial year from 2017");
  return u.role == AppUser.Role.OWNER ? tax.owner(u, year) : tax.tenant(u, year);
 }

 @GetMapping("/accounting.csv") public ResponseEntity<byte[]> accounting(
   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication a) {
  LocalDate[] fy = ReportService.financialYearToDate(DepositService.today());
  LocalDate f = from == null ? fy[0] : from, t = to == null ? fy[1] : to;
  return ResponseEntity.ok().contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"rentmove-accounts-" + f + "-to-" + t + ".csv\"")
    .header(HttpHeaders.CACHE_CONTROL, "no-store").body(tax.accountingCsv(current(a), f, t));
 }

 private AppUser current(Authentication a) { return users.findByEmail(a.getName()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)); }
}
