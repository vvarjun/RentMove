package in.rentmove.api.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.springframework.stereotype.Service;

/** A review-only summary, not a completed contract or verified signature. */
@Service
public class AgreementDraftPdf {
 private static final PDFont FONT = PDType1Font.HELVETICA;
 private static final float FONT_SIZE = 11, WIDTH = 495, LEADING = 16;

 public byte[] generate(AgreementService.View agreement) throws IOException {
  List<String> paragraphs = List.of(
    "RENTMOVE - DRAFT FOR LEGAL REVIEW ONLY",
    "This is a summary of recorded terms, not a signed or legally reviewed rental agreement. Parties must obtain legal review, agree all remaining clauses, and complete applicable signing and stamping formalities outside RentMove.",
    "Agreement reference: " + agreement.id(),
    "Owner: " + agreement.ownerName() + " (" + agreement.ownerEmail() + ")",
    "Tenant: " + agreement.tenantName() + " (" + agreement.tenantEmail() + ")",
    "Property: " + agreement.propertyTitle() + ", " + agreement.city(),
    "The complete property address and parties' addresses must be verified and added before signing.",
    "Term: " + agreement.termType() + "; start: " + agreement.startDate() + "; end: " + (agreement.endDate() == null ? "not specified" : agreement.endDate()),
    "Monthly rent: INR " + agreement.rentAmount().toPlainString() + "; security deposit: INR " + agreement.depositAmount().toPlainString(),
    "Billing day: " + agreement.billingDay(),
    "Late fee: " + (agreement.terms() == null ? "No late fee" : agreement.terms().lateFeeText()) + "; notice period: "
      + (agreement.terms() == null ? 30 : agreement.terms().noticeDays()) + " days",
    "Owner conditions: " + (agreement.ownerTermsSnapshot() == null || agreement.ownerTermsSnapshot().isBlank() ? "Not recorded" : agreement.ownerTermsSnapshot()),
    "Additional notes: " + (agreement.notes() == null || agreement.notes().isBlank() ? "Not recorded" : agreement.notes()),
    "Important: deposit payment status, utility allocation, repairs, notice, termination, inventory and other legal terms are not established by this summary. Do not sign without completing and reviewing the agreement.",
    "Owner signature: ______________________________",
    "Tenant signature: ______________________________",
    "Date and place of execution: ______________________________"
  );
  try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
   List<String> lines = new ArrayList<>();
   for (String paragraph : paragraphs) { wrap(paragraph, lines); lines.add(""); }
   PDPageContentStream stream = null;
   float y = 0;
   try {
    for (String line : lines) {
     if (stream == null || y < 55) {
      if (stream != null) stream.close();
      PDPage page = new PDPage(PDRectangle.A4); document.addPage(page);
      stream = new PDPageContentStream(document, page); y = page.getMediaBox().getHeight() - 55;
     }
     stream.beginText(); stream.setFont(FONT, FONT_SIZE); stream.newLineAtOffset(50, y); stream.showText(line); stream.endText();
     y -= LEADING;
    }
   } finally { if (stream != null) stream.close(); }
   document.save(output); return output.toByteArray();
  }
 }

 private void wrap(String text, List<String> lines) throws IOException {
  for (String paragraph : text.replace('\r', ' ').split("\\n", -1)) {
   StringBuilder line = new StringBuilder();
   for (String word : paragraph.trim().split("\\s+")) {
    // Reject unsupported characters rather than silently changing a party's name or terms.
    FONT.getStringWidth(word);
    for (String piece : splitLongWord(word)) {
     String candidate = line.length() == 0 ? piece : line + " " + piece;
     if (FONT.getStringWidth(candidate) / 1000 * FONT_SIZE > WIDTH && line.length() > 0) {
      lines.add(line.toString()); line.setLength(0);
     }
     if (line.length() > 0) line.append(' ');
     line.append(piece);
    }
   }
   lines.add(line.toString());
  }
 }

 private List<String> splitLongWord(String word) throws IOException {
  List<String> pieces = new ArrayList<>(); StringBuilder part = new StringBuilder();
  for (int i = 0; i < word.length(); i++) {
   part.append(word.charAt(i));
   if (FONT.getStringWidth(part.toString()) / 1000 * FONT_SIZE > WIDTH) {
    char last = part.charAt(part.length() - 1); part.setLength(part.length() - 1);
    if (part.length() > 0) pieces.add(part.toString());
    part.setLength(0); part.append(last);
   }
  }
  if (part.length() > 0) pieces.add(part.toString());
  return pieces;
 }
}
