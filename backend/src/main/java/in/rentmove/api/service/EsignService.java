package in.rentmove.api.service;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.service.esign.EsignProvider;
import java.io.IOException;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Aadhaar-style eSign and e-stamp orchestration. Only the sandbox provider is wired in this build,
 * so every record is marked SANDBOX / DEMO and is not legally binding. A live provider adapter must
 * replace the sandbox before this can be offered to real parties.
 */
@Service
public class EsignService {
 private final JdbcTemplate jdbc;
 private final AgreementService agreements;
 private final AgreementDraftPdf draftPdf;
 private final EsignedAgreementPdf signedPdf;
 private final PrivateAgreementStore store;
 private final Map<String,EsignProvider> providers;
 private final String providerId,consentVersion,stampState;
 private final BigDecimal stampDuty;
 private final int maxAttempts;

 public EsignService(JdbcTemplate jdbc,AgreementService agreements,AgreementDraftPdf draftPdf,
   EsignedAgreementPdf signedPdf,PrivateAgreementStore store,List<EsignProvider> providers,
   @Value("${app.esign.provider:sandbox}") String providerId,
   @Value("${app.esign.consent-version:ESIGN-CONSENT-2026-11}") String consentVersion,
   @Value("${app.esign.max-otp-attempts:5}") int maxAttempts,
   @Value("${app.esign.sandbox-stamp-duty:500}") BigDecimal stampDuty,
   @Value("${app.esign.stamp-state:Kerala}") String stampState){
  this.jdbc=jdbc;this.agreements=agreements;this.draftPdf=draftPdf;this.signedPdf=signedPdf;this.store=store;
  this.providers=providers.stream().collect(Collectors.toMap(EsignProvider::id,Function.identity()));
  this.providerId=providerId;this.consentVersion=consentVersion;this.maxAttempts=maxAttempts;
  this.stampDuty=stampDuty;this.stampState=stampState;
 }

 public record Signer(String role,String name,String aadhaarLast4,String status,Instant signedAt,Instant otpExpiresAt,boolean canSign){}
 public record Estamp(String certificateNumber,String state,BigDecimal dutyAmount,Instant issuedAt,String status,String mode){}
 public record Status(String mode,String provider,String providerLabel,boolean sandbox,boolean legallyBinding,String notice,
                      boolean canSign,String signerRole,boolean bothSigned,List<Signer> signers,Estamp estamp,
                      String verificationCode,ExecutedAgreementService.Document document){}
 public record StartRequest(String aadhaarLast4,Boolean consent,Boolean acceptSandbox){}
 public record StartResult(Long requestId,String signerRole,String sandboxOtp,Instant expiresAt,String notice){}
 public record VerifyRequest(Long requestId,String otp){}

 private EsignProvider provider(){
  EsignProvider p=providers.get(providerId);
  if(p==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
    "The configured eSign provider is not available. Only the sandbox adapter is bundled; connect a licensed eSign ASP before going live.");
  return p;
 }

 private String roleOf(AgreementService.View a,AppUser actor){
  if(actor.email.equalsIgnoreCase(a.ownerEmail()))return "OWNER";
  if(actor.email.equalsIgnoreCase(a.tenantEmail()))return "TENANT";
  throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You are not a party to this agreement");
 }

 private void requireSignable(AgreementService.View a){
  if(!"LONG_TERM".equals(a.termType()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Online signing is available only for long-term agreements");
  if(!"PENDING_OWNER".equals(a.status())&&!"PENDING_TENANT".equals(a.status()))
   throw new ResponseStatusException(HttpStatus.CONFLICT,"This agreement is no longer awaiting signatures");
 }

 @Transactional(readOnly=true)
 public Status status(Long id,AppUser actor){
  AgreementService.View a=agreements.get(id,actor);
  if(!"LONG_TERM".equals(a.termType()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Online signing is available only for long-term agreements");
  String role=roleOf(a,actor);
  EsignProvider provider=provider();
  boolean pending="PENDING_OWNER".equals(a.status())||"PENDING_TENANT".equals(a.status());
  List<Signer> signers=jdbc.query("select signer_role,signer_name,aadhaar_last4,status,signed_at,otp_expires_at from agreement_esign_requests where agreement_id=? order by signer_role",
    (rs,n)->new Signer(rs.getString("signer_role"),rs.getString("signer_name"),rs.getString("aadhaar_last4"),
      rs.getString("status"),instant(rs.getTimestamp("signed_at")),instant(rs.getTimestamp("otp_expires_at")),
      pending&&rs.getString("signer_role").equals(role)&&!"SIGNED".equals(rs.getString("status"))),id);
  boolean ownerSigned=signers.stream().anyMatch(s->s.role().equals("OWNER")&&s.status().equals("SIGNED"));
  boolean tenantSigned=signers.stream().anyMatch(s->s.role().equals("TENANT")&&s.status().equals("SIGNED"));
  boolean both=ownerSigned&&tenantSigned;
  boolean meSigned=signers.stream().anyMatch(s->s.role().equals(role)&&s.status().equals("SIGNED"));
  Estamp estamp=estamp(id);
  String notice=provider.sandbox()
    ? "Sandbox signing only. This is not an Aadhaar eSign, the e-stamp is a demo record, and the result is not legally binding."
    : "Signing is provided by "+provider.label()+". Review the provider's consent and audit trail before relying on the signature.";
  return new Status(provider.sandbox()?"SANDBOX":"LIVE",provider.id(),provider.label(),provider.sandbox(),provider.legallyBinding(),
    notice,pending&&!meSigned,role,both,signers,estamp,a.verificationCode(),document(id));
 }

 @Transactional
 public StartResult start(Long id,AppUser actor,StartRequest request,String ip,String userAgent){
  AgreementService.View a=agreements.get(id,actor);
  requireSignable(a);
  String role=roleOf(a,actor);
  EsignProvider provider=provider();
  if(provider.sandbox()&&!Boolean.TRUE.equals(request.acceptSandbox()))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Confirm that you understand this is a sandbox demonstration");
  if(!Boolean.TRUE.equals(request.consent()))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Signing consent is required");
  if(request.aadhaarLast4()==null||!request.aadhaarLast4().matches("\\d{4}"))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter the last four digits of the Aadhaar number");
  Integer signed=jdbc.queryForObject("select count(*) from agreement_esign_requests where agreement_id=? and signer_role=? and status='SIGNED'",Integer.class,id,role);
  if(signed!=null&&signed>0)throw new ResponseStatusException(HttpStatus.CONFLICT,"You have already signed this agreement");
  String name=role.equals("OWNER")?a.ownerName():a.tenantName();
  String email=role.equals("OWNER")?a.ownerEmail():a.tenantEmail();
  EsignProvider.Challenge challenge=provider.begin(new EsignProvider.EsignContext(id,role,name,email,request.aadhaarLast4(),consentVersion));
  Long requestId=jdbc.queryForObject("""
    insert into agreement_esign_requests(agreement_id,provider,mode,signer_role,signer_user_id,signer_name,signer_email,
      aadhaar_last4,consent_version,consent_at,otp_hash,otp_expires_at,status)
    values(?,?,?,?,?,?,?,?,?,now(),?,?,'OTP_PENDING')
    on conflict (agreement_id,signer_role) do update set
      provider=excluded.provider,mode=excluded.mode,signer_user_id=excluded.signer_user_id,
      signer_name=excluded.signer_name,signer_email=excluded.signer_email,aadhaar_last4=excluded.aadhaar_last4,
      consent_version=excluded.consent_version,consent_at=excluded.consent_at,otp_hash=excluded.otp_hash,
      otp_expires_at=excluded.otp_expires_at,otp_attempts=0,status='OTP_PENDING',signed_at=null,
      signing_ip=null,user_agent=null,certificate_serial=null,updated_at=now()
    returning id
    """,Long.class,id,provider.id(),provider.sandbox()?"SANDBOX":"LIVE",role,actor.id,name,email,
    request.aadhaarLast4(),consentVersion,challenge.otpHash(),java.sql.Timestamp.from(challenge.expiresAt()));
  audit(id,"OTP_ISSUED",role,actor.email,provider.sandbox()?"Sandbox OTP issued (not sent by SMS)":"Provider OTP issued",ip,userAgent);
  String notice=provider.sandbox()
    ? "Sandbox OTP shown on screen. No SMS was sent and no Aadhaar service was contacted."
    : "Continue on the provider's secure signing page.";
  return new StartResult(requestId,role,provider.sandbox()?challenge.otp():null,challenge.expiresAt(),notice);
 }

 @Transactional
 public Status verify(Long id,Long requestId,AppUser actor,VerifyRequest request,String ip,String userAgent){
  AgreementService.View a=agreements.get(id,actor);
  requireSignable(a);
  String role=roleOf(a,actor);
  var rows=jdbc.queryForList("select * from agreement_esign_requests where id=? and agreement_id=?",requestId,id);
  if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Signing request not found");
  Map<String,Object> row=rows.get(0);
  if(!role.equals(row.get("signer_role")))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This signing request belongs to the other party");
  if(!String.valueOf(actor.id).equals(String.valueOf(row.get("signer_user_id"))))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  String status=String.valueOf(row.get("status"));
  if("SIGNED".equals(status))throw new ResponseStatusException(HttpStatus.CONFLICT,"You have already signed this agreement");
  if(!"OTP_PENDING".equals(status))throw new ResponseStatusException(HttpStatus.CONFLICT,"Start signing again to receive a new OTP");
  Instant expiry=instant((java.sql.Timestamp)row.get("otp_expires_at"));
  if(expiry==null||!Instant.now().isBefore(expiry)){
   jdbc.update("update agreement_esign_requests set status='EXPIRED',updated_at=now() where id=?",requestId);
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"The OTP has expired. Start signing again.");
  }
  int attempts=((Number)row.get("otp_attempts")).intValue();
  if(attempts>=maxAttempts){
   jdbc.update("update agreement_esign_requests set status='FAILED',updated_at=now() where id=?",requestId);
   throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Too many incorrect attempts. Start signing again.");
  }
  EsignProvider provider=providers.get(String.valueOf(row.get("provider")));
  if(provider==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"This signing provider is not configured");
  EsignProvider.Completion completion=provider.verify(
    new EsignProvider.EsignContext(id,role,String.valueOf(row.get("signer_name")),String.valueOf(row.get("signer_email")),
      String.valueOf(row.get("aadhaar_last4")),String.valueOf(row.get("consent_version"))),
    request.otp(),String.valueOf(row.get("otp_hash")),expiry);
  if(!completion.signed()){
   int next=attempts+1;
   jdbc.update("update agreement_esign_requests set otp_attempts=?,status=?,updated_at=now() where id=?",next,next>=maxAttempts?"FAILED":"OTP_PENDING",requestId);
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,completion.detail());
  }
  jdbc.update("""
    update agreement_esign_requests set status='SIGNED',signed_at=now(),signing_ip=?,user_agent=?,
      certificate_serial=?,updated_at=now() where id=?
    """,trim(ip,64),trim(userAgent,400),completion.certificateSerial(),requestId);
  audit(id,"SIGNED",role,actor.email,"Sandbox signature recorded",ip,userAgent);
  Integer signedCount=jdbc.queryForObject("select count(*) from agreement_esign_requests where agreement_id=? and status='SIGNED'",Integer.class,id);
  if(signedCount!=null&&signedCount>=2)finalizeAgreement(id,actor,ip,userAgent);
  return status(id,actor);
 }

 private void finalizeAgreement(Long id,AppUser actor,String ip,String userAgent){
  AgreementService.View a=agreements.get(id,actor);
  List<EsignedAgreementPdf.SignatureLine> signatures=jdbc.query("select signer_role,signer_name,aadhaar_last4,signed_at,certificate_serial from agreement_esign_requests where agreement_id=? and status='SIGNED' order by signer_role",
    (rs,n)->new EsignedAgreementPdf.SignatureLine(rs.getString("signer_role"),rs.getString("signer_name"),
      rs.getString("aadhaar_last4"),rs.getTimestamp("signed_at").toInstant(),rs.getString("certificate_serial")),id);
  if(signatures.size()<2)throw new ResponseStatusException(HttpStatus.CONFLICT,"Both parties must sign before the document is finalised");
  Estamp estamp=ensureEstamp(id);
  byte[] draft;
  try{draft=draftPdf.generate(a);}
  catch(IOException e){throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"Could not generate the agreement draft");}
  byte[] finalPdf;
  try{finalPdf=signedPdf.append(draft,a,signatures,new EsignedAgreementPdf.EstampLine(estamp.certificateNumber(),estamp.state(),estamp.dutyAmount(),estamp.issuedAt(),estamp.status()),sha256(draft));}
  catch(IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,"The agreement contains characters the PDF writer cannot render; contact support.");}
  catch(IOException e){throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"Could not assemble the signed agreement");}
  String key="executed-agreements/esign-"+id+"-"+UUID.randomUUID()+".pdf";
  store.put(key,finalPdf);
  Long ownerId=jdbc.queryForObject("select owner_id from agreements where id=?",Long.class,id);
  Long documentId=jdbc.queryForObject("""
    insert into executed_agreement_documents(agreement_id,object_key,sha256,uploaded_by,source,owner_confirmed_at,tenant_confirmed_at)
    values(?,?,?,?,'ESIGN',now(),now()) returning id
    """,Long.class,id,key,sha256(finalPdf),ownerId);
  String code=jdbc.queryForObject("select verification_code from agreements where id=?",String.class,id);
  if(code==null||code.isBlank()){
   code="RM-"+UUID.randomUUID().toString().replace("-","").substring(0,10).toUpperCase();
   jdbc.update("update agreements set signature_mode=?,verification_code=? where id=?",provider().sandbox()?"ESIGN_SANDBOX":"ESIGN_LIVE",code,id);
  }else jdbc.update("update agreements set signature_mode=? where id=?",provider().sandbox()?"ESIGN_SANDBOX":"ESIGN_LIVE",id);
  audit(id,"DOCUMENT_SEALED",null,null,"Signed PDF stored with SHA-256 "+sha256(finalPdf),ip,userAgent);
  agreements.activateConfirmed(id,actor);
  audit(id,"AGREEMENT_ACTIVATED",null,null,"Availability rechecked and invoices generated",ip,userAgent);
 }

 private Estamp estamp(Long id){
  List<Estamp> found=jdbc.query("select certificate_number,state,stamp_duty_amount,issued_at,status,mode from agreement_estamps where agreement_id=?",
    (rs,n)->new Estamp(rs.getString("certificate_number"),rs.getString("state"),rs.getBigDecimal("stamp_duty_amount"),
      rs.getTimestamp("issued_at").toInstant(),rs.getString("status"),rs.getString("mode")),id);
  return found.isEmpty()?null:found.get(0);
 }

 private Estamp ensureEstamp(Long id){
  Estamp existing=estamp(id);
  if(existing!=null)return existing;
  EsignProvider provider=provider();
  String number="SBX-ESTAMP-"+stampState.replaceAll("[^A-Za-z]","").toUpperCase()+"-"+UUID.randomUUID().toString().substring(0,8).toUpperCase();
  jdbc.update("insert into agreement_estamps(agreement_id,provider,mode,state,stamp_duty_amount,certificate_number,issued_at,status) values(?,?,?,?,?,?,now(),'DEMO')",
    id,provider.id(),provider.sandbox()?"SANDBOX":"LIVE",stampState,stampDuty,number);
  audit(id,"ESTAMP_RECORDED",null,null,"Sandbox e-stamp "+number+" recorded; no government certificate was purchased",null,null);
  return estamp(id);
 }

 private ExecutedAgreementService.Document document(Long id){
  List<ExecutedAgreementService.Document> docs=jdbc.query("select id,sha256,uploaded_at,owner_confirmed_at,tenant_confirmed_at from executed_agreement_documents where agreement_id=? order by id desc limit 1",
    (rs,n)->new ExecutedAgreementService.Document(rs.getLong(1),rs.getString(2),rs.getTimestamp(3).toInstant(),
      instant(rs.getTimestamp(4)),instant(rs.getTimestamp(5))),id);
  return docs.isEmpty()?null:docs.get(0);
 }

 private void audit(Long agreementId,String event,String role,String email,String detail,String ip,String userAgent){
  jdbc.update("insert into agreement_esign_audit(agreement_id,event,actor_role,actor_email,detail) values(?,?,?,?,?)",
    agreementId,event,role,email,trim(detail+(ip==null?"":" [ip "+ip+"]")+(userAgent==null?"":" [ua "+trim(userAgent,120)+"]"),1000));
 }

 private static String trim(String value,int max){return value==null?null:value.length()<=max?value:value.substring(0,max);}
 private static Instant instant(java.sql.Timestamp t){return t==null?null:t.toInstant();}
 private static String sha256(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(Exception e){throw new IllegalStateException(e);}}
}
