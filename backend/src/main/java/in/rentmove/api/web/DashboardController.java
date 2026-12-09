package in.rentmove.api.web;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.DashboardService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController @RequestMapping("/api/dashboard") public class DashboardController {
 private final DashboardService dashboard;private final UserRepository users;
 private final in.rentmove.api.service.ShortStaySettlementService staySettlements;
 public DashboardController(DashboardService dashboard,UserRepository users,in.rentmove.api.service.ShortStaySettlementService staySettlements){this.dashboard=dashboard;this.users=users;this.staySettlements=staySettlements;}

 @GetMapping("/owner") public DashboardService.OwnerDashboard owner(Authentication a){return dashboard.owner(current(a));}
 @GetMapping("/owner/stays") public java.util.List<in.rentmove.api.service.ShortStaySettlementService.Stay> ownerStays(Authentication a){return staySettlements.stays(current(a));}
 @GetMapping("/tenant") public DashboardService.TenantDashboard tenant(Authentication a){return dashboard.tenant(current(a));}

 private AppUser current(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
}
