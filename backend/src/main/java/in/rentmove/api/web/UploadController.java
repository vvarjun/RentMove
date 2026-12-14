package in.rentmove.api.web;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.nio.file.*;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@RestController @RequestMapping("/api/uploads")
public class UploadController {
 private static final long MAX_BYTES=8L*1024*1024;
 private static final Map<String,String> TYPES=Map.of(
   "image/jpeg","jpg","image/png","png","image/webp","webp","image/gif","gif");
 private final Path root;

 public UploadController(@Value("${app.upload-dir:uploads}") String uploadDir){
  this.root=Paths.get(uploadDir).toAbsolutePath().normalize();
  try{Files.createDirectories(root);}catch(IOException e){throw new IllegalStateException("Could not create upload directory "+root,e);}
 }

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
   Files.write(root.resolve(filename),data);
  }catch(IOException e){
   throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"Could not store the image");
  }
  return new UploadView("/api/uploads/files/"+filename,filename,file.getSize(),contentType);
 }
}
