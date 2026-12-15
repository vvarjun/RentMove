package in.rentmove.api.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AgreementDraftPdfTest {
 private AgreementService.View agreement(String owner) {
  return new AgreementService.View(1L, 2L, "Home", "Kochi", owner, "owner@example.test", "Tenant", "tenant@example.test",
    "PENDING_OWNER", "LONG_TERM", new BigDecimal("10000.00"), new BigDecimal("5000.00"), 1,
    LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 1), BigDecimal.ZERO, BigDecimal.ZERO, "PENDING",
    false, null, null, "No pets", null, null, null, "Owner terms", null, null, null, null, "Kerala", null, null);
 }
 @Test void pdfIsReviewOnlyAndContainsRecordedTerms() throws Exception {
  byte[] bytes = new AgreementDraftPdf().generate(agreement("Owner"));
  try (PDDocument doc = PDDocument.load(bytes)) {
   String text = new PDFTextStripper().getText(doc);
   assertTrue(text.contains("DRAFT FOR LEGAL REVIEW ONLY"));
   assertTrue(text.contains("Owner terms"));
   assertTrue(text.contains("10000.00"));
   assertTrue(text.contains("not a signed or legally reviewed rental agreement"));
  }
 }
 @Test void doesNotSilentlyReplaceUnsupportedText() {
  assertThrows(IllegalArgumentException.class, () -> new AgreementDraftPdf().generate(agreement("മലയാളം")));
 }
}
