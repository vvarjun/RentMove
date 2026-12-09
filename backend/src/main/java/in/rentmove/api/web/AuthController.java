package in.rentmove.api.web;
import in.rentmove.api.model.AppUser; import in.rentmove.api.repo.UserRepository;
import jakarta.validation.Valid; import jakarta.validation.constraints.*; import org.springframework.http.*; import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.*; import org.springframework.security.oauth2.jose.jws.MacAlgorithm; import org.springframework.web.bind.annotation.*; import org.springframework.web.server.ResponseStatusException;
import java.time.Instant; import java.time.temporal.ChronoUnit; import java.util.List;
@RestController @RequestMapping("/api/auth") public class AuthController {
 private final UserRepository users; private final PasswordEncoder passwords; private final JwtEncoder jwt;
 public AuthController(UserRepository users,PasswordEncoder passwords,JwtEncoder jwt){this.users=users;this.passwords=passwords;this.jwt=jwt;}
 public record Register(@NotBlank String name,@Email @NotBlank String email,@NotBlank @Size(min=8,max=72) String password,@NotNull AppUser.Role role){}
 public record Login(@Email @NotBlank String email,@NotBlank @Size(max=72) String password){}
 public record Token(String token,String name,String role){}
 @PostMapping("/register") public Token register(@Valid @RequestBody Register r){if(r.role()==AppUser.Role.ADMIN)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Admin signup disabled");if(users.existsByEmail(r.email().toLowerCase()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Email already registered");AppUser u=new AppUser();u.name=r.name();u.email=r.email().toLowerCase();u.passwordHash=passwords.encode(r.password());u.role=r.role();return token(users.save(u));}
 @PostMapping("/login") public Token login(@Valid @RequestBody Login r){AppUser u=users.findByEmail(r.email().toLowerCase()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid credentials"));if(!passwords.matches(r.password(),u.passwordHash))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid credentials");return token(u);}
 private Token token(AppUser u){Instant now=Instant.now();JwtClaimsSet claims=JwtClaimsSet.builder().issuer("rentmove").issuedAt(now).expiresAt(now.plus(8,ChronoUnit.HOURS)).subject(u.email).claim("roles",List.of(u.role.name())).build();JwsHeader header=JwsHeader.with(MacAlgorithm.HS256).build();return new Token(jwt.encode(JwtEncoderParameters.from(header,claims)).getTokenValue(),u.name,u.role.name());}
}
