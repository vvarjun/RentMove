package in.rentmove.api.web;
import in.rentmove.api.service.PhotoStore;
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

 public UploadController(PhotoStore photos){this.photos=photos;}

 public record UploadView(String url,String filename,long size,String contentType){}

 @PostMapping(value="/images",consumes="multipart/form-data")
 @ResponseStatus(HttpStatus.CREATED)
 public UploadView uploadImage(@RequestParam("file") MultipartFile file){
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
  String filename=UUID.randomUUID().toString().replace("-","")+"."+extension;
  try{
   photos.put(filename,data);
  }catch(IOException|RuntimeException e){
   throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"Could not store the image");
  }
  return new UploadView("/api/uploads/files/"+filename,filename,file.getSize(),contentType);
 }

 /** Public listing photos, from S3 or local disk. Names are random and never reused, so they cache forever. */
 @GetMapping("/files/{name}")
 public ResponseEntity<byte[]> photo(@PathVariable String name){
  PhotoStore.Photo p=photos.get(name).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Photo not found"));
  return ResponseEntity.ok().contentType(MediaType.parseMediaType(p.contentType()))
    .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
    .header("X-Content-Type-Options","nosniff").header(HttpHeaders.CONTENT_DISPOSITION,"inline")
    .body(p.bytes());
 }
}
