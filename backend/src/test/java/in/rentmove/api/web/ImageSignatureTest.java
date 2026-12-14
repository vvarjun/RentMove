package in.rentmove.api.web;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class ImageSignatureTest {
  private static byte[] bytes(int... v) {
    byte[] b = new byte[v.length];
    for (int i = 0; i < v.length; i++) b[i] = (byte) v[i];
    return b;
  }

  @Test
  void recognisesEachSupportedType() {
    assertEquals("jpg", ImageSignature.detect(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 0x10, 'J', 'F', 'I', 'F', 0, 1)));
    assertEquals("png", ImageSignature.detect(bytes(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13)));
    assertEquals("gif", ImageSignature.detect("GIF89a\u0001\u0000\u0001\u0000\u0000\u0000".getBytes(StandardCharsets.ISO_8859_1)));
    assertEquals("gif", ImageSignature.detect("GIF87a......".getBytes(StandardCharsets.ISO_8859_1)));
    assertEquals("webp", ImageSignature.detect("RIFF$\u0000\u0000\u0000WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1)));
  }

  @Test
  void rejectsDisguisedAndTruncatedFiles() {
    assertNull(ImageSignature.detect("<html><script>alert(1)</script>".getBytes(StandardCharsets.UTF_8)));
    assertNull(ImageSignature.detect("<svg xmlns='http://www.w3.org/2000/svg'/>".getBytes(StandardCharsets.UTF_8)));
    assertNull(ImageSignature.detect("RIFF$\u0000\u0000\u0000WAVEfmt ".getBytes(StandardCharsets.ISO_8859_1)));  // RIFF but not WebP
    assertNull(ImageSignature.detect(bytes(0xFF, 0xD8)));          // truncated JPEG
    assertNull(ImageSignature.detect(new byte[0]));
    assertNull(ImageSignature.detect(null));
  }
}
