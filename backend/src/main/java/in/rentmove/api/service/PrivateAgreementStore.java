package in.rentmove.api.service;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

/** Private S3 objects are accessed only by server-side authorization, never public URLs.
 *  Local development may use app.agreement-dir instead of a bucket; production must set a bucket. */
@Service
public class PrivateAgreementStore {
 private final String bucket, region, endpoint, directory;
 public PrivateAgreementStore(@Value("${app.agreement-bucket:}") String bucket,
   @Value("${app.agreement-region:ap-south-1}") String region,
   @Value("${app.agreement-s3-endpoint:}") String endpoint,
   @Value("${app.agreement-dir:}") String directory) {
  this.bucket=bucket;this.region=region;this.endpoint=endpoint;this.directory=directory;
 }
 private boolean local(){return bucket.isBlank()&&!directory.isBlank();}
 private S3Client client(){
  if(bucket.isBlank())throw unavailable();
  var builder=S3Client.builder().region(Region.of(region));
  if(!endpoint.isBlank())builder.endpointOverride(URI.create(endpoint)).forcePathStyle(true);
  return builder.build();
 }
 private ResponseStatusException unavailable(){
  return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Private agreement storage is not configured");
 }
 private Path resolve(String key){
  Path root=Path.of(directory).toAbsolutePath().normalize();
  Path target=root.resolve(key).normalize();
  if(!target.startsWith(root))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid agreement document key");
  return target;
 }
 public boolean configured(){return !bucket.isBlank()||!directory.isBlank();}
 public void put(String key,byte[] bytes){put(key,bytes,"application/pdf");}
 public void put(String key,byte[] bytes,String contentType){
  if(local()){
   try{
    Path target=resolve(key);
    Files.createDirectories(target.getParent());
    Files.write(target,bytes,StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING,StandardOpenOption.WRITE);
    return;
   }catch(IOException e){throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"Could not store agreement document");}
  }
  try(S3Client s3=client()){
   s3.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentType(contentType).serverSideEncryption(ServerSideEncryption.AES256).build(),RequestBody.fromBytes(bytes));
  }
 }
 public byte[] get(String key){
  if(local()){
   Path target=resolve(key);
   if(!Files.isRegularFile(target))throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Stored agreement document not found");
   try{return Files.readAllBytes(target);}
   catch(IOException e){throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"Could not read agreement document");}
  }
  try(S3Client s3=client()){
   return s3.getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(key).build()).asByteArray();
  }
 }
}
