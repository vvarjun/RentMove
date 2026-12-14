package in.rentmove.api.web;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class ImageVerifierTest {
  private static byte[] encode(String format) throws Exception {
    BufferedImage img = new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB);
    for (int x = 0; x < 40; x++) for (int y = 0; y < 30; y++) img.setRGB(x, y, (x * 6) << 16 | (y * 8) << 8 | 0x40);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    assertTrue(ImageIO.write(img, format, out));
    return out.toByteArray();
  }

  @Test
  void acceptsRealImages() throws Exception {
    assertTrue(ImageVerifier.isValid(encode("png"), "png"));
    assertTrue(ImageVerifier.isValid(encode("jpg"), "jpg"));
    assertTrue(ImageVerifier.isValid(encode("gif"), "gif"));
  }

  @Test
  void rejectsSignatureFollowedByJunkAndTruncatedFiles() throws Exception {
    byte[] png = encode("png");
    byte[] junk = new byte[200];
    Arrays.fill(junk, (byte) 0x41);
    byte[] fake = new byte[8 + junk.length];
    System.arraycopy(png, 0, fake, 0, 8);          // valid PNG signature, then garbage
    System.arraycopy(junk, 0, fake, 8, junk.length);
    assertFalse(ImageVerifier.isValid(fake, "png"));
    assertFalse(ImageVerifier.isValid(Arrays.copyOf(png, png.length / 2), "png"));
    byte[] jpg = encode("jpg");
    assertFalse(ImageVerifier.isValid(Arrays.copyOf(jpg, jpg.length / 2), "jpg"));
    assertFalse(ImageVerifier.isValid(png, "gif"));   // right image, wrong claimed type
    assertFalse(ImageVerifier.isValid(null, "png"));
  }

  @Test
  void checksWebpContainerStructure() {
    byte[] ok = new byte[30];
    System.arraycopy("RIFF".getBytes(), 0, ok, 0, 4);
    ok[4] = 22;                                         // 30 - 8
    System.arraycopy("WEBPVP8 ".getBytes(), 0, ok, 8, 8);
    ok[16] = 10;                                        // chunk size
    assertTrue(ImageVerifier.isValid(ok, "webp"));
    assertFalse(ImageVerifier.isValid(Arrays.copyOf(ok, 25), "webp"));     // truncated
    byte[] extra = Arrays.copyOf(ok, 60);                                   // junk appended
    assertFalse(ImageVerifier.isValid(extra, "webp"));
  }
}
