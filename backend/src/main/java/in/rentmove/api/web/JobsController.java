package in.rentmove.api.web;

import in.rentmove.api.service.DailyJobs;
import in.rentmove.api.service.DepositService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;

/** Operator trigger for the daily jobs (ADMIN only, via /api/admin/**). Safe to repeat: emails are deduplicated. */
@RestController @RequestMapping("/api/admin/jobs")
public class JobsController {
 private final DailyJobs jobs;
 public JobsController(DailyJobs jobs) { this.jobs = jobs; }

 @PostMapping("/daily")
 public Map<String, Integer> daily(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
  return jobs.run(date == null ? DepositService.today() : date);
 }
}
