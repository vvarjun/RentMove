package in.rentmove.api.service;

import in.rentmove.api.model.Agreement;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.AgreementRepository;
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ExecutedAgreementService {
 private static final int MAX_BYTES=8*1024*1024;
 private final AgreementRepository agreements; private final CalendarService calendar; private final EntityManager em;
 private final JdbcTemplate jdbc; private final PrivateAgreementStore store; private final AgreementService agreementService;
 public ExecutedAgreementService(AgreementRepository agreements,CalendarService calendar,EntityManager em,JdbcTemplate jdbc,PrivateAgreementStore store,AgreementService agreementService){
  this.agreements=agreements;this.calendar=calendar;this.em=em;this.jdbc=jdbc;this.store=store;this.agreementService=agreementService;
 }
 public record Document(Long id,String sha256,Instant uploadedAt,Instant ownerConfirmedAt,Instant tenantConfirmedAt){}
 private Agreement lock(Long id,AppUser actor){
  Agreement a=agreements.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Agreement not found"));
  if(!a.owner.id.equals(actor.id)&&!a.tenant.id.equals(actor.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  calendar.lock(a.property.id);em.refresh(a);
  return a;
 }
 private void pending(Agreement a){
  if(a.termType!=Agreement.TermType.LONG_TERM||(a.status!=Agreement.Status.PENDING_OWNER&&a.status!=Agreement.Status.PENDING_TENANT))
   throw new ResponseStatusException(HttpStatus.CONFLICT,"Only a pending long-term agreement can receive confirmations");
 }
 private List<Document> latest(Long id){return jdbc.query("select id,sha256,uploaded_at,owner_confirmed_at,tenant_confirmed_at from executed_agreement_documents where agreement_id=? order by id desc limit 1",(rs,n)->new Document(rs.getLong(1),rs.getString(2),rs.getTimestamp(3).toInstant(),instant(rs.getTimestamp(4)),instant(rs.getTimestamp(5))),id);}
 private static Instant instant(Timestamp t){return t==null?null:t.toInstant();}
 private String digest(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}

 @Transactional public Document upload(Long id,AppUser actor,MultipartFile file) throws IOException {
  Agreement a=lock(id,actor);pending(a);
  if(!a.owner.id.equals(actor.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Only the owner can upload the document");
  if(file==null||file.isEmpty()||file.getSize()>MAX_BYTES)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Upload a PDF up to 8 MB");
  byte[] bytes=file.getBytes();
  if(bytes.length<5||bytes[0]!='%'||bytes[1]!='P'||bytes[2]!='D'||bytes[3]!='F'||bytes[4]!='-')throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A valid PDF is required");
  try(PDDocument pdf=PDDocument.load(bytes)){if(pdf.isEncrypted()||pdf.getNumberOfPages()==0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"PDF must be unencrypted and contain pages");}
  catch(IOException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"PDF could not be read");}
  String key="executed-agreements/"+UUID.randomUUID()+".pdf";String hash=digest(bytes);
  store.put(key,bytes);
  jdbc.update("insert into executed_agreement_documents(agreement_id,object_key,sha256,uploaded_by) values(?,?,?,?)",id,key,hash,actor.id);
  return latest(id).get(0);
 }
 @Transactional public Document status(Long id,AppUser actor){Agreement a=lock(id,actor);return latest(a.id).stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"No executed document uploaded"));}
 @Transactional public byte[] download(Long id,AppUser actor){
  Agreement a=lock(id,actor);
  var rows=jdbc.queryForList("select object_key,sha256 from executed_agreement_documents where agreement_id=? order by id desc limit 1",id);
  if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"No executed document uploaded");
  byte[] data=store.get((String)rows.get(0).get("object_key"));
  if(!digest(data).equals(rows.get(0).get("sha256")))throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"Stored document integrity check failed");
  return data;
 }
 @Transactional public Document confirm(Long id,Long documentId,String sha256,AppUser actor){
  Agreement a=lock(id,actor);pending(a);
  Document d=latest(id).stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"No executed document uploaded"));
  if(!d.id().equals(documentId)||!d.sha256().equals(sha256))throw new ResponseStatusException(HttpStatus.CONFLICT,"Document changed; review the latest version before confirming");
  if(a.owner.id.equals(actor.id))jdbc.update("update executed_agreement_documents set owner_confirmed_at=coalesce(owner_confirmed_at,now()) where id=?",d.id());
  else jdbc.update("update executed_agreement_documents set tenant_confirmed_at=coalesce(tenant_confirmed_at,now()) where id=?",d.id());
  Document updated=latest(id).get(0);
  if(updated.ownerConfirmedAt()!=null&&updated.tenantConfirmedAt()!=null)agreementService.activateConfirmed(id,actor);
  return updated;
 }
}
