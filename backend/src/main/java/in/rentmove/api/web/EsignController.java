package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.EsignService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/agreements/{id}/esign")
public class EsignController {
 private final EsignService esign;private final UserRepository users;
 public EsignController(EsignService esign,UserRepository users){this.esign=esign;this.users=users;}

 @GetMapping public EsignService.Status status(@PathVariable Long id,Authentication a){return esign.status(id,current(a));}
 @PostMapping("/start")
 public EsignService.StartResult start(@PathVariable Long id,@RequestBody EsignService.StartRequest body,Authentication auth,HttpServletRequest request){
  return esign.start(id,current(auth),body,request.getRemoteAddr(),request.getHeader("User-Agent"));
 }
 @PostMapping("/verify")
 public EsignService.Status verify(@PathVariable Long id,@RequestBody EsignService.VerifyRequest body,Authentication auth,HttpServletRequest request){
  if(body.requestId()==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Signing request id is required");
  if(body.otp()==null||!body.otp().matches("\\d{6}"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter the six-digit OTP");
  return esign.verify(id,body.requestId(),current(auth),body,request.getRemoteAddr(),request.getHeader("User-Agent"));
 }

 private AppUser current(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
}
