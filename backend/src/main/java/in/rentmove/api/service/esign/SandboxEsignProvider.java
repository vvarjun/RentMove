package in.rentmove.api.service.esign;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Demonstration provider: generates a local six-digit challenge and records a sandbox signature.
 * It does not contact Aadhaar, does not use a DSC and does not create a legally valid signature.
 */
@Component
public class SandboxEsignProvider implements EsignProvider {
 private static final SecureRandom RANDOM = new SecureRandom();
 private final long ttlMinutes;
 public SandboxEsignProvider(@Value("${app.esign.otp-ttl-minutes:10}") long ttlMinutes){this.ttlMinutes=ttlMinutes;}

 @Override public String id(){return "sandbox";}
 @Override public String label(){return "RentMove sandbox eSign";}
 @Override public boolean sandbox(){return true;}
 @Override public boolean legallyBinding(){return false;}

 @Override public Challenge begin(EsignContext context){
  String otp=String.format("%06d",RANDOM.nextInt(1_000_000));
  return new Challenge(otp,sha256(otp),Instant.now().plus(ttlMinutes,ChronoUnit.MINUTES),null,"SBX-"+UUID.randomUUID());
 }

 @Override public Completion verify(EsignContext context,String otp,String expectedOtpHash,Instant expiresAt){
  if(otp==null||expectedOtpHash==null||expiresAt==null||!Instant.now().isBefore(expiresAt))
   return new Completion(false,null,"The sandbox OTP has expired. Start signing again.");
  byte[] expected=expectedOtpHash.getBytes(StandardCharsets.US_ASCII);
  byte[] actual=sha256(otp).getBytes(StandardCharsets.US_ASCII);
  if(!MessageDigest.isEqual(expected,actual))return new Completion(false,null,"That OTP is not correct.");
  return new Completion(true,"SBX-ESIGN-"+UUID.randomUUID().toString().substring(0,8).toUpperCase(),
    "Sandbox signature recorded. Not an Aadhaar eSign and not legally binding.");
 }

 static String sha256(String value){
  try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
  catch(Exception e){throw new IllegalStateException(e);}
 }
}
