package in.rentmove.api.config;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@Configuration public class WebConfig implements WebMvcConfigurer {
 private final Path uploadRoot;
 private final boolean prod;

 public WebConfig(@Value("${app.upload-dir:uploads}") String uploadDir,Environment env){
  this.uploadRoot=Paths.get(uploadDir).toAbsolutePath().normalize();
  this.prod=env.matchesProfiles("prod");
  try{Files.createDirectories(uploadRoot);}catch(IOException e){throw new IllegalStateException("Could not create upload directory "+uploadRoot,e);}
 }

 @Override public void addResourceHandlers(ResourceHandlerRegistry registry){
  String location=uploadRoot.toUri().toString();
  if(!location.endsWith("/"))location+="/";
  registry.addResourceHandler("/api/uploads/files/**").addResourceLocations(location).setCachePeriod(3600);
 }

 /**
  * Long-term tenancy is advertising-only in the pilot. The agreement, renewal, mandate,
  * executed-document and eSign code is retained for a later release, but writes are
  * disabled in prod until legal/stamping/provider work is complete. Reads still work.
  */
 @Override public void addInterceptors(InterceptorRegistry registry){
  if(!prod)return;
  HandlerInterceptor gate=new HandlerInterceptor(){
   @Override public boolean preHandle(HttpServletRequest request,HttpServletResponse response,Object handler){
    if(longTermWrite(request.getMethod(),request.getRequestURI()))
     throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
      "Long-term agreements are not enabled in this deployment. Enquire about the listing instead.");
    return true;
   }
  };
  registry.addInterceptor(gate).addPathPatterns("/api/agreements","/api/agreements/**");
 }

 static boolean longTermWrite(String method,String path){
  boolean safe="GET".equalsIgnoreCase(method)||"HEAD".equalsIgnoreCase(method)||"OPTIONS".equalsIgnoreCase(method);
  return !safe&&path.startsWith("/api/agreements");
 }
}
