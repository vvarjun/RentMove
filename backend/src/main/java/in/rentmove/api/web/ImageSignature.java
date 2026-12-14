package in.rentmove.api.web;

import java.nio.charset.StandardCharsets;

/** Identifies an image by its leading bytes (magic number), so a renamed HTML or script file is not accepted as a picture. */
final class ImageSignature {
  private ImageSignature() {}

  /** Number of leading bytes needed to recognise every supported type. */
  static final int HEADER_BYTES = 12;

  /** Returns "jpg", "png", "gif" or "webp", or null if the bytes are not one of those. */
  static String detect(byte[] h) {
    if (h == null) {
      return null;
    }
    if (h.length >= 3 && u(h[0]) == 0xFF && u(h[1]) == 0xD8 && u(h[2]) == 0xFF) {
      return "jpg";
    }
    if (h.length >= 8 && u(h[0]) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G'
        && h[4] == 0x0D && h[5] == 0x0A && h[6] == 0x1A && h[7] == 0x0A) {
      return "png";
    }
    if (h.length >= 6) {
      String start = new String(h, 0, 6, StandardCharsets.ISO_8859_1);
      if (start.equals("GIF87a") || start.equals("GIF89a")) {
        return "gif";
      }
    }
    if (h.length >= 12 && new String(h, 0, 4, StandardCharsets.ISO_8859_1).equals("RIFF")
        && new String(h, 8, 4, StandardCharsets.ISO_8859_1).equals("WEBP")) {
      return "webp";
    }
    return null;
  }

  private static int u(byte b) {
    return b & 0xFF;
  }
}
