package in.rentmove.api.web;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.CalendarService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@RestController @RequestMapping("/api/properties/{id}/calendar") public class CalendarController {
 private final CalendarService calendar;private final UserRepository users;
 public CalendarController(CalendarService calendar,UserRepository users){this.calendar=calendar;this.users=users;}
 private AppUser current(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
 @GetMapping public List<CalendarService.Entry> list(@PathVariable Long id,Authentication a){return calendar.list(id,current(a));}
 @PostMapping("/blocks") @ResponseStatus(HttpStatus.CREATED) public CalendarService.Entry block(@PathVariable Long id,@Valid @RequestBody CalendarService.BlockRequest r,Authentication a){return calendar.block(id,current(a),r);}
 @PostMapping("/holds") @ResponseStatus(HttpStatus.CREATED) public CalendarService.Entry hold(@PathVariable Long id,@Valid @RequestBody CalendarService.HoldRequest r,Authentication a){return calendar.hold(id,current(a),r);}
 @DeleteMapping("/blocks/{blockId}") @ResponseStatus(HttpStatus.NO_CONTENT) public void cancel(@PathVariable Long id,@PathVariable Long blockId,Authentication a){calendar.cancel(id,blockId,current(a));}
}
