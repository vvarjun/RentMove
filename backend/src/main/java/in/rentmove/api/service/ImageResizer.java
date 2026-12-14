package in.rentmove.api.service;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Optional;

/**
 * Re-encodes uploaded photos: applies the camera's orientation, scales down anything larger than needed and drops all
 * metadata (EXIF can hold the GPS position of the home and the phone's details). Also makes listing thumbnails.
 * JPEG and PNG are handled; WebP and GIF are stored as uploaded because the JDK cannot write them.
 */
public final class ImageResizer {
 private ImageResizer() {}
 public static final int MAX_SIDE = 2000, THUMB_WIDTH = 480;
 private static final float JPEG_QUALITY = 0.85f;

 /** The cleaned bytes for a JPEG or PNG upload; empty for other types or anything that does not decode. */
 public static Optional<byte[]> clean(byte[] data, String extension) {
  if (!extension.equals("jpg") && !extension.equals("png")) return Optional.empty();
  try {
   BufferedImage img = ImageIO.read(new ByteArrayInputStream(data));
   if (img == null) return Optional.empty();
   if (extension.equals("jpg")) img = orient(img, jpegOrientation(data));
   img = fit(img, MAX_SIDE, MAX_SIDE);
   return Optional.of(extension.equals("jpg") ? jpeg(img) : png(img));
  } catch (IOException | RuntimeException e) {
   return Optional.empty();
  }
 }

 /** A JPEG thumbnail {@link #THUMB_WIDTH} wide (never enlarged); empty if the source does not decode. */
 public static Optional<byte[]> thumbnail(byte[] data) {
  try {
   BufferedImage img = ImageIO.read(new ByteArrayInputStream(data));
   if (img == null) return Optional.empty();
   img = orient(img, jpegOrientation(data));
   return Optional.of(jpeg(fit(img, THUMB_WIDTH, THUMB_WIDTH * 4)));
  } catch (IOException | RuntimeException e) {
   return Optional.empty();
  }
 }

 /** Scales down (never up) to fit within the box, keeping the aspect ratio, with smooth interpolation. */
 static BufferedImage fit(BufferedImage src, int maxW, int maxH) {
  double scale = Math.min(1.0, Math.min((double) maxW / src.getWidth(), (double) maxH / src.getHeight()));
  boolean alpha = src.getColorModel().hasAlpha();
  int w = Math.max(1, (int) Math.round(src.getWidth() * scale)), h = Math.max(1, (int) Math.round(src.getHeight() * scale));
  BufferedImage out = new BufferedImage(w, h, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
  Graphics2D g = out.createGraphics();
  g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
  g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
  g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
  if (!alpha) { g.setColor(Color.WHITE); g.fillRect(0, 0, w, h); }
  g.drawImage(src, 0, 0, w, h, null);
  g.dispose();
  return out;
 }

 /** Turns the pixels so the image looks right without the EXIF orientation tag (values 1 to 8). */
 static BufferedImage orient(BufferedImage src, int orientation) {
  if (orientation < 2 || orientation > 8) return src;
  int w = src.getWidth(), h = src.getHeight();
  boolean swap = orientation >= 5;
  AffineTransform t = new AffineTransform();
  switch (orientation) {
   case 2 -> { t.translate(w, 0); t.scale(-1, 1); }
   case 3 -> { t.translate(w, h); t.rotate(Math.PI); }
   case 4 -> { t.translate(0, h); t.scale(1, -1); }
   case 5 -> t = new AffineTransform(0, 1, 1, 0, 0, 0);          // transpose
   case 6 -> { t.translate(h, 0); t.rotate(Math.PI / 2); }
   case 7 -> t = new AffineTransform(0, -1, -1, 0, h, w);        // transverse
   case 8 -> { t.translate(0, w); t.rotate(3 * Math.PI / 2); }
   default -> { }
  }
  BufferedImage out = new BufferedImage(swap ? h : w, swap ? w : h,
    src.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
  Graphics2D g = out.createGraphics();
  g.drawImage(src, t, null);
  g.dispose();
  return out;
 }

 /** The EXIF orientation of a JPEG (1 when absent or unreadable). Reads only the APP1 segment's first directory. */
 static int jpegOrientation(byte[] b) {
  if (b.length < 4 || (b[0] & 0xFF) != 0xFF || (b[1] & 0xFF) != 0xD8) return 1;
  int i = 2;
  while (i + 4 <= b.length && (b[i] & 0xFF) == 0xFF) {
   int marker = b[i + 1] & 0xFF, len = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
   if (marker == 0xDA || len < 2) return 1; // image data starts: no EXIF before it
   int seg = i + 4;
   if (marker == 0xE1 && seg + 14 <= b.length && b[seg] == 'E' && b[seg + 1] == 'x' && b[seg + 2] == 'i' && b[seg + 3] == 'f') {
    int tiff = seg + 6;
    boolean little = b[tiff] == 'I';
    int ifd = tiff + u32(b, tiff + 4, little);
    if (ifd + 2 > b.length) return 1;
    int entries = u16(b, ifd, little);
    for (int e = 0; e < entries; e++) {
     int at = ifd + 2 + e * 12;
     if (at + 12 > b.length) return 1;
     if (u16(b, at, little) == 0x0112) { int v = u16(b, at + 8, little); return v >= 1 && v <= 8 ? v : 1; }
    }
    return 1;
   }
   i = seg + len - 2;
  }
  return 1;
 }

 private static int u16(byte[] b, int i, boolean little) {
  return little ? (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8 : (b[i] & 0xFF) << 8 | (b[i + 1] & 0xFF);
 }
 private static int u32(byte[] b, int i, boolean little) {
  return little ? u16(b, i, true) | u16(b, i + 2, true) << 16 : u16(b, i, false) << 16 | u16(b, i + 2, false);
 }

 private static byte[] jpeg(BufferedImage img) throws IOException {
  if (img.getColorModel().hasAlpha()) { // JPEG has no transparency: flatten onto white
   BufferedImage rgb = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
   Graphics2D g = rgb.createGraphics(); g.setColor(Color.WHITE); g.fillRect(0, 0, rgb.getWidth(), rgb.getHeight()); g.drawImage(img, 0, 0, null); g.dispose();
   img = rgb;
  }
  ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
  ByteArrayOutputStream out = new ByteArrayOutputStream();
  try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
   writer.setOutput(ios);
   ImageWriteParam p = writer.getDefaultWriteParam();
   p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT); p.setCompressionQuality(JPEG_QUALITY);
   writer.write(null, new IIOImage(img, null, null), p);
  } finally { writer.dispose(); }
  return out.toByteArray();
 }
 private static byte[] png(BufferedImage img) throws IOException {
  ByteArrayOutputStream out = new ByteArrayOutputStream();
  ImageIO.write(img, "png", out);
  return out.toByteArray();
 }
}
