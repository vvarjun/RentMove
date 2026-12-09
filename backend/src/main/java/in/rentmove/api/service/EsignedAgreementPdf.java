package in.rentmove.api.service;

import in.rentmove.api.service.AgreementService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

/**
 * Appends a signing and e-stamp record to the review draft. In sandbox mode the page is marked
 * prominently as a demonstration and must never be presented as a legally executed document.
 */
@org.springframework.stereotype.Service
public class EsignedAgreementPdf {
 private static final PDFont FONT=PDType1Font.HELVETICA;
 private static final PDFont BOLD=PDType1Font.HELVETICA_BOLD;
 private static final float SIZE=10,LEADING=14,WIDTH=495;
 private static final DateTimeFormatter WHEN=DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm 'UTC'").withZone(ZoneId.of("UTC"));

 public record SignatureLine(String role,String name,String aadhaarLast4,Instant signedAt,String certificateSerial){}
 public record EstampLine(String certificateNumber,String state,BigDecimal dutyAmount,Instant issuedAt,String status){}

 public byte[] append(byte[] draft,AgreementService.View agreement,List<SignatureLine> signatures,
                      EstampLine estamp,String sourceSha256) throws IOException {
  List<String[]> lines=new ArrayList<>();
  lines.add(new String[]{"RENTMOVE E-SIGN AND E-STAMP RECORD (SANDBOX DEMO - NOT LEGALLY BINDING)","B"});
  lines.add(new String[]{"This record was produced by the RentMove sandbox. It is not an Aadhaar eSign, not an e-stamp issued by a competent authority and creates no legal obligation.",""});
  lines.add(new String[]{"",""});
  lines.add(new String[]{"Agreement reference: RM-AGREEMENT-"+agreement.id(),"B"});
  lines.add(new String[]{"Property: "+agreement.propertyTitle()+", "+agreement.city(),""});
  lines.add(new String[]{"Owner: "+agreement.ownerName()+" ("+maskEmail(agreement.ownerEmail())+")",""});
  lines.add(new String[]{"Tenant: "+agreement.tenantName()+" ("+maskEmail(agreement.tenantEmail())+")",""});
  lines.add(new String[]{"Term: "+agreement.startDate()+" to "+agreement.endDate()+" ("+agreement.termType()+")",""});
  lines.add(new String[]{"Monthly rent: INR "+agreement.rentAmount().toPlainString()+"   Security deposit: INR "+agreement.depositAmount().toPlainString(),""});
  lines.add(new String[]{"",""});
  lines.add(new String[]{"E-STAMP (SANDBOX)","B"});
  lines.add(new String[]{"Certificate: "+estamp.certificateNumber(),""});
  lines.add(new String[]{"State: "+estamp.state()+"   Duty recorded: INR "+estamp.dutyAmount().toPlainString()+"   Status: "+estamp.status(),""});
  lines.add(new String[]{"Issued: "+WHEN.format(estamp.issuedAt())+"",""});
  lines.add(new String[]{"The sandbox does not purchase or verify a government e-stamp certificate.",""});
  lines.add(new String[]{"",""});
  lines.add(new String[]{"SIGNATURES (SANDBOX)","B"});
  for(SignatureLine s:signatures){
   lines.add(new String[]{s.role()+": "+s.name(),"B"});
   lines.add(new String[]{"Aadhaar on record: **** **** "+s.aadhaarLast4()+"   OTP verified: yes",""});
   lines.add(new String[]{"Signed: "+WHEN.format(s.signedAt())+"   Certificate: "+s.certificateSerial(),""});
   lines.add(new String[]{"",""});
  }
  lines.add(new String[]{"Source document SHA-256 (before this record was appended):",""});
  lines.add(new String[]{sourceSha256,""});
  lines.add(new String[]{"",""});
  lines.add(new String[]{"Verification: sandbox records can be checked in the RentMove app, but a sandbox verification is not proof of a legally executed contract.",""});
  lines.add(new String[]{"To become legally binding, the agreement must be signed through a licensed eSign ASP using Aadhaar e-KYC and a DSC, stamped with a valid e-stamp certificate, and reviewed by counsel.",""});

  try(PDDocument document=PDDocument.load(draft); ByteArrayOutputStream output=new ByteArrayOutputStream()){
   PDPageContentStream stream=null;float y=0;
   try{
    for(String[] line:lines){
     List<String> wrapped=wrap(line[0],line[1].equals("B")?BOLD:FONT);
     for(String text:wrapped){
      if(stream==null||y<55){
       if(stream!=null)stream.close();
       PDPage page=new PDPage(PDRectangle.A4);document.addPage(page);
       stream=new PDPageContentStream(document,page);y=page.getMediaBox().getHeight()-55;
      }
      stream.beginText();stream.setFont(line[1].equals("B")?BOLD:FONT,SIZE);stream.newLineAtOffset(50,y);stream.showText(text);stream.endText();
      y-=LEADING;
     }
    }
   }finally{if(stream!=null)stream.close();}
   document.save(output);
   return output.toByteArray();
  }
 }

 private List<String> wrap(String text,PDFont font) throws IOException {
  List<String> result=new ArrayList<>();
  if(text==null||text.isBlank()){result.add("");return result;}
  StringBuilder line=new StringBuilder();
  for(String word:text.replace('\r',' ').replace('\n',' ').trim().split("\\s+")){
   font.getStringWidth(word);
   String candidate=line.length()==0?word:line+" "+word;
   if(font.getStringWidth(candidate)/1000*SIZE>WIDTH&&line.length()>0){
    result.add(line.toString());line.setLength(0);
   }
   if(line.length()>0)line.append(' ');
   line.append(word);
  }
  result.add(line.toString());
  return result;
 }

 private static String maskEmail(String email){
  if(email==null||!email.contains("@"))return "not recorded";
  String local=email.substring(0,email.indexOf('@'));
  return (local.isEmpty()?"*":local.charAt(0)+"***")+email.substring(email.indexOf('@'));
 }
}
