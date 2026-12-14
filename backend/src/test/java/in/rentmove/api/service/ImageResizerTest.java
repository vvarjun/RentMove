package in.rentmove.api.service;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ImageResizerTest {
 private static byte[] encode(BufferedImage img, String fmt) throws Exception {
  ByteArrayOutputStream out = new ByteArrayOutputStream(); ImageIO.write(img, fmt, out); return out.toByteArray();
 }
 private static BufferedImage decode(byte[] b) throws Exception { return ImageIO.read(new ByteArrayInputStream(b)); }

 /** A JPEG with an APP1 Exif segment holding only an orientation tag, inserted after SOI. */
 private static byte[] withOrientation(byte[] jpeg, int orientation, boolean little) {
  byte[] tiff = little
    ? new byte[]{'I', 'I', 42, 0, 8, 0, 0, 0, 1, 0, 0x12, 0x01, 3, 0, 1, 0, 0, 0, (byte) orientation, 0, 0, 0, 0, 0, 0, 0}
    : new byte[]{'M', 'M', 0, 42, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) orientation, 0, 0, 0, 0, 0, 0};
  int len = 2 + 6 + tiff.length;
  byte[] out = new byte[jpeg.length + 2 + len];
  out[0] = (byte) 0xFF; out[1] = (byte) 0xD8; out[2] = (byte) 0xFF; out[3] = (byte) 0xE1; out[4] = (byte) (len >> 8); out[5] = (byte) len;
  System.arraycopy(new byte[]{'E', 'x', 'i', 'f', 0, 0}, 0, out, 6, 6);
  System.arraycopy(tiff, 0, out, 12, tiff.length);
  System.arraycopy(jpeg, 2, out, 12 + tiff.length, jpeg.length - 2);
  return out;
 }

 @Test void largePhotosAreScaledDownAndSmallOnesKept() throws Exception {
  byte[] big = encode(new BufferedImage(4000, 3000, BufferedImage.TYPE_INT_RGB), "jpg");
  BufferedImage cleaned = decode(ImageResizer.clean(big, "jpg").orElseThrow());
  assertEquals(2000, cleaned.getWidth()); assertEquals(1500, cleaned.getHeight());
  BufferedImage thumb = decode(ImageResizer.thumbnail(big).orElseThrow());
  assertEquals(480, thumb.getWidth()); assertEquals(360, thumb.getHeight());
  byte[] small = encode(new BufferedImage(300, 200, BufferedImage.TYPE_INT_ARGB), "png");
  BufferedImage png = decode(ImageResizer.clean(small, "png").orElseThrow());
  assertEquals(300, png.getWidth()); assertTrue(png.getColorModel().hasAlpha());
 }

 @Test void cameraOrientationIsAppliedAndMetadataDropped() throws Exception {
  byte[] plain = encode(new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB), "jpg");
  for (boolean little : new boolean[]{true, false}) {
   byte[] tagged = withOrientation(plain, 6, little);
   assertEquals(6, ImageResizer.jpegOrientation(tagged));
   byte[] cleaned = ImageResizer.clean(tagged, "jpg").orElseThrow();
   BufferedImage img = decode(cleaned);
   assertEquals(200, img.getWidth(), "rotated a quarter turn"); assertEquals(400, img.getHeight());
   assertEquals(1, ImageResizer.jpegOrientation(cleaned), "no EXIF left");
  }
  assertEquals(1, ImageResizer.jpegOrientation(plain));
 }

 @Test void everyOrientationLandsThePixelInTheRightCorner() {
  // A 3x2 image with one red pixel at the top-left as stored; after orienting, where should it be?
  int[][] expected = {null, {0, 0}, {2, 0}, {2, 1}, {0, 1}, {0, 0}, {1, 0}, {1, 2}, {0, 2}}; // {x, y} per orientation
  for (int o = 1; o <= 8; o++) {
   BufferedImage src = new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB);
   src.setRGB(0, 0, 0xFF0000);
   BufferedImage out = ImageResizer.orient(src, o);
   assertEquals(o >= 5 ? 2 : 3, out.getWidth(), "width for " + o);
   assertEquals(0xFF0000, out.getRGB(expected[o][0], expected[o][1]) & 0xFFFFFF, "orientation " + o);
  }
 }

 @Test void otherFormatsAndBrokenFilesAreLeftAlone() {
  assertTrue(ImageResizer.clean(new byte[]{1, 2, 3}, "jpg").isEmpty());
  assertTrue(ImageResizer.clean(new byte[]{1, 2, 3}, "webp").isEmpty());
  assertTrue(ImageResizer.thumbnail(new byte[]{1, 2, 3}).isEmpty());
 }
}
