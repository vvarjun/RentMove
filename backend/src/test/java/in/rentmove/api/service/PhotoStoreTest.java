package in.rentmove.api.service;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;
import static org.junit.jupiter.api.Assertions.*;

/** Local-disk mode, and S3 mode against an in-memory fake S3 client (no live bucket in the test run). */
class PhotoStoreTest {
 @TempDir Path dir;
 private static final String NAME = "0123456789abcdef0123456789abcdef.png";

 private PhotoStore local() { return new PhotoStore(dir.toString(), "", "ap-south-1", "", "photos/"); }

 @Test void storesAndReadsBackWithContentType() throws Exception {
  PhotoStore store = local();
  assertFalse(store.usesS3());
  store.put(NAME, new byte[]{1, 2, 3});
  assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(dir.resolve(NAME)));
  PhotoStore.Photo p = store.get(NAME).orElseThrow();
  assertArrayEquals(new byte[]{1, 2, 3}, p.bytes());
  assertEquals("image/png", p.contentType());
 }

 @Test void missingPhotoIsEmpty() {
  assertTrue(local().get("ffffffffffffffffffffffffffffffff.jpg").isEmpty());
 }

 @Test void onlyGeneratedNamesAreAccepted() throws Exception {
  Files.writeString(dir.getParent().resolve("secret.txt"), "x");
  PhotoStore store = local();
  for (String bad : new String[]{"../secret.txt", "..%2Fsecret.txt", "secret.txt", "0123456789ABCDEF0123456789ABCDEF.png",
    "0123456789abcdef0123456789abcdef.svg", "0123456789abcdef0123456789abcdef.png.html", "", null}) {
   assertFalse(PhotoStore.validName(bad), String.valueOf(bad));
   assertTrue(store.get(bad).isEmpty(), String.valueOf(bad));
  }
  assertThrows(IllegalArgumentException.class, () -> store.put("../evil.png", new byte[]{1}));
 }

 @Test void everyExtensionHasAnImageContentType() {
  for (String ext : new String[]{"jpg", "png", "webp", "gif"})
   assertTrue(PhotoStore.contentType("a." + ext).startsWith("image/"));
 }

 // ---------- S3 mode ----------
 /** In-memory S3: records put requests and serves stored objects; anything else is unsupported. */
 static final class FakeS3 {
  final java.util.Map<String, byte[]> objects = new java.util.HashMap<>();
  final java.util.List<PutObjectRequest> puts = new java.util.ArrayList<>();
  int calls;
  final S3Client client = (S3Client) java.lang.reflect.Proxy.newProxyInstance(S3Client.class.getClassLoader(),
    new Class<?>[]{S3Client.class}, (proxy, m, args) -> {
     switch (m.getName()) {
      case "putObject" -> {
       calls++;
       PutObjectRequest r = (PutObjectRequest) args[0];
       puts.add(r);
       objects.put(r.key(), ((RequestBody) args[1]).contentStreamProvider().newStream().readAllBytes());
       return PutObjectResponse.builder().build();
      }
      case "getObjectAsBytes" -> {
       calls++;
       byte[] b = objects.get(((GetObjectRequest) args[0]).key());
       if (b == null) throw NoSuchKeyException.builder().message("no such key").build();
       return ResponseBytes.fromByteArray(GetObjectResponse.builder().build(), b);
      }
      case "close" -> { return null; }
      case "toString" -> { return "FakeS3"; }
      default -> throw new UnsupportedOperationException(m.getName());
     }
    });
 }

 @Test void s3PutUsesPrefixedKeyTypeCacheAndEncryption() throws Exception {
  FakeS3 s3 = new FakeS3();
  PhotoStore store = new PhotoStore(dir, s3.client, "bucket", "photos/");
  assertTrue(store.usesS3());
  store.put(NAME, new byte[]{9});
  PutObjectRequest req = s3.puts.get(0);
  assertEquals("bucket", req.bucket());
  assertEquals("photos/" + NAME, req.key());
  assertEquals("image/png", req.contentType());
  assertEquals(ServerSideEncryption.AES256, req.serverSideEncryption());
  assertTrue(req.cacheControl().contains("immutable"));
  assertArrayEquals(new byte[]{9}, s3.objects.get("photos/" + NAME));
  assertFalse(Files.exists(dir.resolve(NAME)), "S3 mode must not also write to disk");
 }

 @Test void s3GetReadsWhatWasPut() throws Exception {
  FakeS3 s3 = new FakeS3();
  PhotoStore store = new PhotoStore(dir, s3.client, "bucket", "photos/");
  store.put(NAME, new byte[]{7, 7});
  PhotoStore.Photo p = store.get(NAME).orElseThrow();
  assertArrayEquals(new byte[]{7, 7}, p.bytes());
  assertEquals("image/png", p.contentType());
 }

 @Test void s3FallsBackToDiskForPhotosNotYetCopied() throws Exception {
  FakeS3 s3 = new FakeS3();
  Files.write(dir.resolve(NAME), new byte[]{5});
  PhotoStore store = new PhotoStore(dir, s3.client, "bucket", "photos/");
  assertArrayEquals(new byte[]{5}, store.get(NAME).orElseThrow().bytes());
  assertTrue(store.get("ffffffffffffffffffffffffffffffff.jpg").isEmpty());
 }

 @Test void s3IsNeverAskedForAnInvalidName() {
  FakeS3 s3 = new FakeS3();
  assertTrue(new PhotoStore(dir, s3.client, "bucket", "photos/").get("../x.png").isEmpty());
  assertEquals(0, s3.calls);
 }
}
