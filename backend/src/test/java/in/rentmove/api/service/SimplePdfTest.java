package in.rentmove.api.service;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SimplePdfTest {
 @Test void longTablesContinueOnNewPagesAndRupeesAreSpelledOut() throws Exception {
  List<String[]> rows = new ArrayList<>();
  for (int i = 0; i < 120; i++) rows.add(new String[]{"Row " + i, "₹22,000 – paid"});
  byte[] bytes = new SimplePdf("Footer").title("Statement").fields("Owner", "Meera Nair")
    .table(new String[]{"Item", "Amount"}, new float[]{200, 100}, rows, false, true).bytes();
  try (PDDocument doc = PDDocument.load(bytes)) {
   assertTrue(doc.getNumberOfPages() >= 3);
   String text = new PDFTextStripper().getText(doc);
   assertTrue(text.contains("Row 119"));
   assertTrue(text.contains("Rs 22,000 - paid"));
   assertTrue(text.contains("Page 3"));
  }
 }

 @Test void cleanReplacesWhatHelveticaCannotDraw() {
  assertEquals("Rs 500 to Rs 1000 ?", SimplePdf.clean("₹500 → ₹1000 മ"));
  assertEquals("Café", SimplePdf.clean("Café"));
 }
}
