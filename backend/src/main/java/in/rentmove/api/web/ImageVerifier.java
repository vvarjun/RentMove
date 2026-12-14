package in.rentmove.api.web;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

/**
 * Confirms that bytes are a complete, decodable image of the claimed type, not merely a file that starts with an image
 * signature. JPEG, PNG and GIF are fully decoded (after a size check, so a tiny file cannot expand into a huge bitmap).
 * WebP is not decodable with the JDK alone, so its RIFF container structure is checked instead.
 */
final class ImageVerifier {
  static final int MAX_DIMENSION = 10_000;
  static final long MAX_PIXELS = 40_000_000L;

  private ImageVerifier() {}

  /** @param type one of "jpg", "png", "gif", "webp" (as returned by {@link ImageSignature#detect}) */
  static boolean isValid(byte[] data, String type) {
    if (data == null || type == null) {
      return false;
    }
    try {
      return "webp".equals(type) ? validWebp(data) : decodes(data, "jpg".equals(type) ? "jpeg" : type);
    } catch (IOException | RuntimeException | OutOfMemoryError e) {
      return false;
    }
  }

  private static boolean decodes(byte[] data, String format) throws IOException {
    try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
      if (in == null) {
        return false;
      }
      Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format);
      while (readers.hasNext()) {
        ImageReader reader = readers.next();
        try {
          reader.setInput(in, true, true);
          int w = reader.getWidth(0);
          int h = reader.getHeight(0);
          if (w <= 0 || h <= 0 || w > MAX_DIMENSION || h > MAX_DIMENSION || (long) w * h > MAX_PIXELS) {
            return false;
          }
          return reader.read(0) != null;   // full decode: fails on truncated or corrupt data
        } finally {
          reader.dispose();
        }
      }
      return false;
    }
  }

  private static boolean validWebp(byte[] d) {
    if (d.length < 20 || !ascii(d, 0, "RIFF") || !ascii(d, 8, "WEBP")) {
      return false;
    }
    long declared = (d[4] & 0xFFL) | (d[5] & 0xFFL) << 8 | (d[6] & 0xFFL) << 16 | (d[7] & 0xFFL) << 24;
    if (declared + 8 != d.length && declared + 9 != d.length) {   // RIFF pads odd sizes with one byte
      return false;                                              // truncated, or junk appended
    }
    boolean knownChunk = ascii(d, 12, "VP8 ") || ascii(d, 12, "VP8L") || ascii(d, 12, "VP8X");
    long chunk = (d[16] & 0xFFL) | (d[17] & 0xFFL) << 8 | (d[18] & 0xFFL) << 16 | (d[19] & 0xFFL) << 24;
    return knownChunk && 20 + chunk <= d.length;
  }

  private static boolean ascii(byte[] d, int offset, String s) {
    return new String(d, offset, 4, StandardCharsets.ISO_8859_1).equals(s);
  }
}
