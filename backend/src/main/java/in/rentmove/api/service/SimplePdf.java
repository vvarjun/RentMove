package in.rentmove.api.service;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * A small A4 document builder for reports: headings, wrapped paragraphs, label/value rows and tables
 * that continue onto new pages. Uses the standard Helvetica fonts, so text is reduced to what they can
 * draw ("₹" becomes "Rs ", other unsupported characters become "?").
 */
public final class SimplePdf {
 private static final PDFont REGULAR = PDType1Font.HELVETICA, BOLD = PDType1Font.HELVETICA_BOLD;
 private static final float MARGIN = 50, WIDTH = PDRectangle.A4.getWidth() - 2 * MARGIN, BOTTOM = 60;

 private final PDDocument doc = new PDDocument();
 private final String footer;
 private PDPageContentStream out;
 private float y;
 private int pages;

 public SimplePdf(String footer) { this.footer = footer; newPage(); }

 public SimplePdf title(String text) { return text(text, BOLD, 16, 22).gap(4); }
 public SimplePdf heading(String text) { gap(8); return text(text, BOLD, 11.5f, 16).gap(2); }
 public SimplePdf paragraph(String text) { return text(text, REGULAR, 10, 14).gap(4); }
 public SimplePdf small(String text) { return text(text, REGULAR, 8.5f, 12).gap(4); }

 public SimplePdf gap(float points) { y -= points; return this; }

 /** Label on the left, value beside it, one row per pair. */
 public SimplePdf fields(String... labelValue) {
  List<String[]> rows = new ArrayList<>();
  for (int i = 0; i + 1 < labelValue.length; i += 2) rows.add(new String[]{labelValue[i], labelValue[i + 1]});
  return table(null, new float[]{150, WIDTH - 150}, rows, false);
 }

 /** A table; widths are in points and should add up to at most 495. Numbers columns can be right-aligned. */
 public SimplePdf table(String[] headers, float[] widths, List<String[]> rows, boolean... rightAligned) {
  float size = 9, leading = 12, pad = 4;
  if (headers != null) row(headers, widths, BOLD, size, leading, pad, rightAligned, true);
  for (String[] r : rows) row(r, widths, REGULAR, size, leading, pad, rightAligned, false);
  return gap(6);
 }

 public byte[] bytes() {
  try (doc) {
   drawFooter(); out.close();
   ByteArrayOutputStream bytes = new ByteArrayOutputStream();
   doc.save(bytes);
   return bytes.toByteArray();
  } catch (IOException e) { throw new UncheckedIOException(e); }
 }

 /** Text the standard fonts can draw. */
 public static String clean(String s) {
  if (s == null) return "";
  StringBuilder b = new StringBuilder(s.length());
  for (char c : s.replace("₹", "Rs ").replace('\t', ' ').toCharArray()) {
   if (c == '\n' || c == '\r') { b.append(' '); continue; }
   if (c == '–' || c == '—') { b.append('-'); continue; }
   if (c == '‘' || c == '’') { b.append('\''); continue; }
   if (c == '“' || c == '”') { b.append('"'); continue; }
   if (c == '→') { b.append("to"); continue; }
   b.append(c >= 32 && c < 127 || c >= 160 && c <= 255 ? c : '?');
  }
  return b.toString();
 }

 // ------------------------------------------------------------------ drawing
 private void row(String[] cells, float[] widths, PDFont font, float size, float leading, float pad, boolean[] right, boolean header) {
  List<List<String>> wrapped = new ArrayList<>();
  int lines = 1;
  for (int i = 0; i < widths.length; i++) {
   List<String> w = wrap(i < cells.length ? cells[i] : "", font, size, widths[i] - 2 * pad);
   wrapped.add(w); lines = Math.max(lines, w.size());
  }
  float height = lines * leading + 2 * pad;
  if (y - height < BOTTOM) newPage();
  try {
   if (header) {
    out.setNonStrokingColor(0.94f, 0.95f, 0.94f);
    out.addRect(MARGIN, y - height, sum(widths), height); out.fill();
    out.setNonStrokingColor(0f, 0f, 0f);
   }
   float x = MARGIN;
   for (int i = 0; i < widths.length; i++) {
    boolean alignRight = right != null && i < right.length && right[i];
    for (int l = 0; l < wrapped.get(i).size(); l++) {
     String line = wrapped.get(i).get(l);
     float tx = alignRight ? x + widths[i] - pad - font.getStringWidth(line) / 1000 * size : x + pad;
     draw(line, font, size, tx, y - pad - (l + 1) * leading + 3);
    }
    x += widths[i];
   }
   out.setStrokingColor(0.85f, 0.86f, 0.85f); out.setLineWidth(0.5f);
   out.moveTo(MARGIN, y - height); out.lineTo(MARGIN + sum(widths), y - height); out.stroke();
  } catch (IOException e) { throw new UncheckedIOException(e); }
  y -= height;
 }

 private SimplePdf text(String text, PDFont font, float size, float leading) {
  for (String line : wrap(text, font, size, WIDTH)) {
   if (y - leading < BOTTOM) newPage();
   draw(line, font, size, MARGIN, y - leading + 4);
   y -= leading;
  }
  return this;
 }

 private void draw(String line, PDFont font, float size, float x, float baseline) {
  try {
   out.beginText(); out.setFont(font, size); out.newLineAtOffset(x, baseline); out.showText(line); out.endText();
  } catch (IOException e) { throw new UncheckedIOException(e); }
 }

 private void newPage() {
  try {
   if (out != null) { drawFooter(); out.close(); }
   PDPage page = new PDPage(PDRectangle.A4);
   doc.addPage(page); pages++;
   out = new PDPageContentStream(doc, page);
   y = page.getMediaBox().getHeight() - MARGIN;
  } catch (IOException e) { throw new UncheckedIOException(e); }
 }

 private void drawFooter() {
  draw(clean(footer) + "   Page " + pages, REGULAR, 8, MARGIN, 30);
 }

 static List<String> wrap(String text, PDFont font, float size, float width) {
  List<String> lines = new ArrayList<>();
  StringBuilder line = new StringBuilder();
  try {
   for (String word : clean(text).trim().split(" +")) {
    while (font.getStringWidth(word) / 1000 * size > width && word.length() > 1) {
     int cut = word.length() - 1;
     while (cut > 1 && font.getStringWidth(word.substring(0, cut)) / 1000 * size > width) cut--;
     if (line.length() > 0) { lines.add(line.toString()); line.setLength(0); }
     lines.add(word.substring(0, cut)); word = word.substring(cut);
    }
    String candidate = line.length() == 0 ? word : line + " " + word;
    if (font.getStringWidth(candidate) / 1000 * size > width && line.length() > 0) {
     lines.add(line.toString()); line.setLength(0); line.append(word);
    } else { line.setLength(0); line.append(candidate); }
   }
  } catch (IOException e) { throw new UncheckedIOException(e); }
  lines.add(line.toString());
  return lines;
 }

 private static float sum(float[] w) { float s = 0; for (float f : w) s += f; return s; }
}
