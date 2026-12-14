package in.rentmove.api.web;

import in.rentmove.api.service.StampDuty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;

/** Public stamp duty guide for a lease: GET /api/stamp-duty?state=Kerala&startDate=...&endDate=... */
@RestController @RequestMapping("/api/stamp-duty")
public class StampDutyController {
 @GetMapping public StampDuty.Estimate lease(@RequestParam(defaultValue = "Kerala") String state,
   @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
  if (state.length() > 60) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "State name is too long");
  try { return StampDuty.lease(state, startDate, endDate); }
  catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage()); }
 }
}
