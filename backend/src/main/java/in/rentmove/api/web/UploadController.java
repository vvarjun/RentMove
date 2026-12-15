package in.rentmove.api.web;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.PhotoStore;
import in.rentmove.api.service.PrivatePhotos;
import org.springframework.security.core.Authentication;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@RestController @RequestMapping("/api/uploads")
public class UploadController {
 private static final long MAX_BYTES=8L*1024*1024;
 private static final Map<String,String> TYPES=Map.of(
   "image/jpeg","jpg","image/png","png","image/webp","webp","image/gif","gif");
 private final PhotoStore photos;
 private final PrivatePhotos privatePhotos;
 private final UserRepository users;

 public UploadController(PhotoStore photos,PrivatePhotos privatePhotos,UserRepository users){
  this.photos=photos;this.privatePhotos=privatePhotos;this.users=users;
 }

 public record UploadView(String url,String filename,long size,String contentType){}

 @PostMapping(value="/images",consumes="multipart/form-data")
 @ResponseStatus(HttpStatus.CREATED)
 public UploadView uploadImage(@RequestParam("file") MultipartFile file,
                               @RequestParam(name="private",defaultValue="false") boolean privatePhoto,Authentication auth){
  if(file==null||file.isEmpty())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose an image to upload");
  if(file.getSize()>MAX_BYTES)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Image is larger than 8 MB");
  String contentType=file.getContentType()==null?"":file.getContentType().toLowerCase(Locale.ROOT);
  String extension=TYPES.get(contentType);
  if(extension==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Only JPG, PNG, WebP and GIF images are allowed");
  byte[] data;
  try{data=file.getBytes();}  // at most 8 MB (checked above)
  catch(IOException e){throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"Could not read the image");}
  // The declared type comes from the client: check the signature, then that the whole file really decodes as that image.
  byte[] head=java.util.Arrays.copyOf(data,Math.min(data.length,ImageSignature.HEADER_BYTES));
  if(!extension.equals(ImageSignature.detect(head))||!ImageVerifier.isValid(data,extension))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"The file is not a valid JPG, PNG, WebP or GIF image");
  // Re-encode JPEG and PNG: applies the camera orientation, caps the size and strips EXIF (which can hold GPS).
  data=in.rentmove.api.service.ImageResizer.clean(data,extension).orElse(data);
  String filename=UUID.randomUUID().toString().replace("-","")+"."+extension;
  try{
   photos.put(filename,data);
  }catch(IOException|RuntimeException e){
   throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"Could not store the image");
  }
  String url="/api/uploads/files/"+filename;
  if(privatePhoto){
   Long userId=users.findByEmail(auth.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED)).id;
   privatePhotos.markPrivate(filename,userId);
   url=privatePhotos.sign(url);
  }
  return new UploadView(url,filename,file.getSize(),contentType);
 }

 /** Public listing photos, from S3 or local disk. Names are random and never reused, so they cache forever. */
 @GetMapping("/files/{name}")
 public ResponseEntity<byte[]> photo(@PathVariable String name){
  if(!PhotoStore.validName(name))throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Photo not found");
  String original=name.substring(0,32);
  if(privatePhotos.isPrivate(PhotoStore.isThumb(name)?findOriginal(original).orElse(name):name))throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Photo not found");
  PhotoStore.Photo p=photos.get(name).or(()->PhotoStore.isThumb(name)?makeThumb(name,original):java.util.Optional.empty())
    .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Photo not found"));
  return ResponseEntity.ok().contentType(MediaType.parseMediaType(p.contentType()))
    .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
    .header("X-Content-Type-Options","nosniff").header(HttpHeaders.CONTENT_DISPOSITION,"inline")
    .body(p.bytes());
 }
 /** The stored name of a photo given its 32-character id (its extension is not in the thumbnail's name). */
 private java.util.Optional<String> findOriginal(String id){
  for(String ext:new String[]{"jpg","png","webp","gif"})if(photos.get(id+"."+ext).isPresent())return java.util.Optional.of(id+"."+ext);
  return java.util.Optional.empty();
 }
 /** Thumbnails are made the first time they are asked for, so photos uploaded before thumbnails existed get one too. */
 private java.util.Optional<PhotoStore.Photo> makeThumb(String thumb,String id){
  return findOriginal(id).flatMap(photos::get).map(orig->{
   byte[] small=in.rentmove.api.service.ImageResizer.thumbnail(orig.bytes()).orElse(null);
   if(small==null)return orig; // WebP and others the JDK cannot decode: serve the original
   try{photos.put(thumb,small);}catch(IOException|RuntimeException e){/* serve it anyway; the next request retries */}
   return new PhotoStore.Photo(small,"image/jpeg");
  });
 }
 /** Inspection and repair photos, through a link signed by {@link PrivatePhotos}. */
 @GetMapping("/private/{name}")
 public ResponseEntity<byte[]> privatePhoto(@PathVariable String name,@RequestParam long exp,@RequestParam String sig){
  if(!PhotoStore.validName(name)||!privatePhotos.verify(name,exp,sig))
   throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This photo link has expired. Reload the page.");
  PhotoStore.Photo p=photos.get(name).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Photo not found"));
  long seconds=Math.max(0,exp-java.time.Instant.now().getEpochSecond());
  return ResponseEntity.ok().contentType(MediaType.parseMediaType(p.contentType()))
    .cacheControl(CacheControl.maxAge(Duration.ofSeconds(seconds)).cachePrivate())
    .header("X-Content-Type-Options","nosniff").header(HttpHeaders.CONTENT_DISPOSITION,"inline")
    .header("Referrer-Policy","no-referrer").body(p.bytes());
 }
}
