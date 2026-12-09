package in.rentmove.api.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Public verification of an e-signed agreement. Personal data is masked; no documents are served. */
@RestController
@RequestMapping("/api/verify")
public class AgreementVerificationController {
 private final JdbcTemplate jdbc;
 public AgreementVerificationController(JdbcTemplate jdbc){this.jdbc=jdbc;}

 public record Verified(String code,String status,String signatureMode,boolean sandbox,String legalNotice,
                        String propertyTitle,String propertyCity,LocalDate startDate,LocalDate endDate,
                        String ownerName,String tenantName,Instant signedAt,Instant lastAuditAt,
                        String estampCertificate,String estampState,String estampStatus,
                        String documentSha256,BigDecimal monthlyRent){}

 @GetMapping("/{code}")
 public Verified verify(@PathVariable String code){
  if(code==null||!code.matches("RM-[A-Z0-9]{6,20}"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Verification codes look like RM-XXXXXXXXXX");
  List<Map<String,Object>> rows=jdbc.queryForList("""
    select a.id,a.status,a.start_date,a.end_date,a.signature_mode,a.verification_code,a.rent_amount,
           p.title,p.city,o.name as owner_name,t.name as tenant_name,
           (select max(r.signed_at) from agreement_esign_requests r where r.agreement_id=a.id and r.status='SIGNED') as signed_at,
           (select max(r.signed_at) from agreement_esign_requests r where r.agreement_id=a.id and r.status='SIGNED') as last_audit_at,
           (select e.certificate_number from agreement_estamps e where e.agreement_id=a.id) as stamp_no,
           (select e.state from agreement_estamps e where e.agreement_id=a.id) as stamp_state,
           (select e.status from agreement_estamps e where e.agreement_id=a.id) as stamp_status,
           (select d.sha256 from executed_agreement_documents d where d.agreement_id=a.id order by d.id desc limit 1) as sha
    from agreements a
    join properties p on p.id=a.property_id
    join app_users o on o.id=a.owner_id
    join app_users t on t.id=a.tenant_id
    where a.verification_code=?
    """,code.trim().toUpperCase());
  if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"No agreement matches that verification code");
  Map<String,Object> r=rows.get(0);
  String mode=String.valueOf(r.get("signature_mode"));
  boolean sandbox="ESIGN_SANDBOX".equals(mode);
  String notice=sandbox
    ? "This is a RentMove sandbox record. It is not an Aadhaar eSign, the e-stamp is a demonstration, and it is not a legally binding contract."
    : "This record was produced through a connected eSign provider. Legal effect still depends on a valid e-stamp, consent, provider verification and the executed document.";
  return new Verified(String.valueOf(r.get("verification_code")),String.valueOf(r.get("status")),mode,sandbox,notice,
    String.valueOf(r.get("title")),String.valueOf(r.get("city")),
    toDate(r.get("start_date")),toDate(r.get("end_date")),
    mask(String.valueOf(r.get("owner_name"))),mask(String.valueOf(r.get("tenant_name"))),
    toInstant(r.get("signed_at")),toInstant(r.get("last_audit_at")),
    nullable(r.get("stamp_no")),nullable(r.get("stamp_state")),nullable(r.get("stamp_status")),
    nullable(r.get("sha")),(BigDecimal)r.get("rent_amount"));
 }

 private static LocalDate toDate(Object value){
  if(value instanceof java.sql.Date d)return d.toLocalDate();
  if(value instanceof LocalDate d)return d;
  return null;
 }
 private static Instant toInstant(Object value){
  if(value instanceof java.sql.Timestamp t)return t.toInstant();
  if(value instanceof Instant i)return i;
  return null;
 }
 private static String nullable(Object value){return value==null?null:String.valueOf(value);}
 private static String mask(String name){
  if(name==null||name.isBlank())return "Not recorded";
  String[] parts=name.trim().split("\\s+");
  if(parts.length==1)return parts[0];
  return parts[0]+" "+parts[parts.length-1].charAt(0)+".";
 }
}
