package in.rentmove.api.config;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@Configuration public class WebConfig implements WebMvcConfigurer {
 private final Path uploadRoot;

 public WebConfig(@Value("${app.upload-dir:uploads}") String uploadDir){
  this.uploadRoot=Paths.get(uploadDir).toAbsolutePath().normalize();
  try{Files.createDirectories(uploadRoot);}catch(IOException e){throw new IllegalStateException("Could not create upload directory "+uploadRoot,e);}
 }

 @Override public void addResourceHandlers(ResourceHandlerRegistry registry){
  String location=uploadRoot.toUri().toString();
  if(!location.endsWith("/"))location=location+"/";
  registry.addResourceHandler("/api/uploads/files/**").addResourceLocations(location).setCachePeriod(3600);
 }
}
