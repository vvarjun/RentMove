package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Google Sign-In. Real ID tokens are verified with Google when a Client ID is configured;
 *  a clearly labelled demo fallback exists only in non-production profiles. */
@RestController @RequestMapping("/api/auth") public class GoogleAuthController {
 private final UserRepository users; private final PasswordEncoder passwords; private final JwtEncoder jwt; private final Environment environment;
 @Value("${app.google-client-id:}") private String clientId;
 @Value("${app.google-demo-enabled:false}") private boolean demoEnabled;
 public GoogleAuthController(UserRepository users,PasswordEncoder passwords,JwtEncoder jwt,Environment environment){
  this.users=users;this.passwords=passwords;this.jwt=jwt;this.environment=environment;
 }
 public record GoogleConfig(String clientId,boolean enabled,boolean demoEnabled){}
 public record GoogleLogin(String credential,String email,String name,String role){}
 public record Token(String token,String name,String role,String email,String provider){}

 @GetMapping("/google/config") public GoogleConfig config(){
  return new GoogleConfig(clientId.isBlank()?"":clientId,!clientId.isBlank(),demoEnabled&&!isProd());
 }
 private boolean isProd(){for(String p:environment.getActiveProfiles())if("prod".equals(p))return true;return false;}

 @PostMapping("/google") public Token google(@RequestBody GoogleLogin r){
  String email,name;
  if(!clientId.isBlank()){
   if(r.credential()==null||r.credential().isBlank())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Google credential is required");
   var claims=verify(r.credential());
   email=String.valueOf(claims.get("email")).toLowerCase(Locale.ROOT);
   name=claims.get("name")==null?email:String.valueOf(claims.get("name"));
  }else if(demoEnabled&&!isProd()){
   if(r.email()==null||!r.email().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A valid demo email is required");
   email=r.email().toLowerCase(Locale.ROOT);
   name=r.name()==null||r.name().isBlank()?"Demo Google User":r.name().trim();
  }else throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Google sign-in is not configured");

  AppUser user=users.findByEmail(email).orElseGet(()->{
   AppUser u=new AppUser();u.email=email;u.name=name;
   u.passwordHash=passwords.encode(UUID.randomUUID().toString());
   u.role=AppUser.Role.USER;
   if(r.role()!=null&&!clientId.isBlank()){ /* real Google users cannot self-assign a role */ }
   if(r.role()!=null&&clientId.isBlank()&&demoEnabled&&!isProd()){
    try{u.role=AppUser.Role.valueOf(r.role());}catch(IllegalArgumentException ignored){}
    if(u.role==AppUser.Role.ADMIN)u.role=AppUser.Role.USER;
   }
   return users.save(u);
  });
  Instant now=Instant.now();
  JwtClaimsSet claims=JwtClaimsSet.builder().issuer("rentmove").issuedAt(now).expiresAt(now.plus(8,ChronoUnit.HOURS)).subject(user.email).claim("roles",List.of(user.role.name())).build();
  String token=jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),claims)).getTokenValue();
  return new Token(token,user.name,user.role.name(),user.email,"GOOGLE");
 }

 private java.util.Map<String,Object> verify(String idToken){
  try{
   String url="https://oauth2.googleapis.com/tokeninfo?id_token="+URLEncoder.encode(idToken,StandardCharsets.UTF_8);
   HttpResponse<String> response=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(url)).GET().timeout(java.time.Duration.ofSeconds(10)).build(),HttpResponse.BodyHandlers.ofString());
   if(response.statusCode()!=200)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid Google credential");
   @SuppressWarnings("unchecked") java.util.Map<String,Object> claims=new com.fasterxml.jackson.databind.ObjectMapper().readValue(response.body(),java.util.Map.class);
   if(!clientId.equals(claims.get("aud")))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Google credential was issued for another application");
   if(!"true".equalsIgnoreCase(String.valueOf(claims.get("email_verified"))))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Google email is not verified");
   return claims;
  }catch(ResponseStatusException e){throw e;}
  catch(Exception e){throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Could not verify Google credential");}
 }
}
