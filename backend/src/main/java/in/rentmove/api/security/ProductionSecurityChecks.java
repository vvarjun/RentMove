package in.rentmove.api.security;

import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Fail closed on known development settings; this is not a production security audit. */
@Component
@Profile("prod")
public class ProductionSecurityChecks {
 private final String secret;
 private final boolean demoData;
 public ProductionSecurityChecks(@Value("${app.jwt-secret}") String secret,@Value("${app.demo-data:false}") boolean demoData){this.secret=secret;this.demoData=demoData;}
 @PostConstruct public void validate(){
  if(secret.getBytes(StandardCharsets.UTF_8).length<32||secret.equals("local-dev-secret-change-before-production-1234567890"))
   throw new IllegalStateException("Production requires a unique JWT_SECRET of at least 32 bytes");
  if(demoData)throw new IllegalStateException("Demo data must be disabled in production");
 }
}
