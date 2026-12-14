package in.rentmove.api.security;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionSecurityChecksTest {
 @Test void rejectsDevelopmentSettings(){
  assertThrows(IllegalStateException.class,()->new ProductionSecurityChecks("local-dev-secret-change-before-production-1234567890",false,true).validate());
  assertThrows(IllegalStateException.class,()->new ProductionSecurityChecks("short",false,true).validate());
  assertThrows(IllegalStateException.class,()->new ProductionSecurityChecks("a-secure-secret-must-be-random-and-long",true,true).validate());
  assertThrows(IllegalStateException.class,()->new ProductionSecurityChecks("a-secure-secret-must-be-random-and-long",false,false).validate(),"refresh cookie must be Secure");
 }
 @Test void acceptsConfiguredSecretWithDemoDisabled(){
  assertDoesNotThrow(()->new ProductionSecurityChecks("a-secure-secret-must-be-random-and-long",false,true).validate());
 }
}
