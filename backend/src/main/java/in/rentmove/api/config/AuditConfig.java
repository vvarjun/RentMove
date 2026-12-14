package in.rentmove.api.config;

import in.rentmove.api.service.AuditLog;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Map;

/** Records every change an admin makes (any non-GET request under /api/admin or /api/payments/admin). */
@Configuration
public class AuditConfig implements WebMvcConfigurer {
 private final AuditLog audit;
 public AuditConfig(AuditLog audit) { this.audit = audit; }

 @Override public void addInterceptors(InterceptorRegistry registry) {
  registry.addInterceptor(new HandlerInterceptor() {
   @Override public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
    if ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod()) || "OPTIONS".equals(request.getMethod())) return;
    Authentication a = SecurityContextHolder.getContext().getAuthentication();
    Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    @SuppressWarnings("unchecked") Map<String, String> vars = (Map<String, String>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
    String path = pattern == null ? request.getRequestURI() : pattern.toString();
    int status = ex != null && response.getStatus() < 400 ? 500 : response.getStatus();
    audit.record(action(request.getMethod(), path), null, a == null ? null : a.getName(), target(path),
      vars == null ? null : vars.get("id"), request.getMethod() + " " + request.getRequestURI() + (request.getQueryString() == null ? "" : "?" + request.getQueryString()) + " -> " + status);
   }
  }).addPathPatterns("/api/admin/**", "/api/payments/admin/**");
 }

 /** "POST /api/admin/properties/{id}/flag" becomes "admin.properties.flag"; a DELETE adds ".remove". */
 static String action(String method, String path) {
  String p = path.replaceFirst("^/api/(payments/)?admin/", "$1").replaceAll("/\\{[^}]+}", "").replace('/', '.');
  String a = "admin." + (p.isEmpty() ? "request" : p) + ("DELETE".equals(method) ? ".remove" : "");
  return a.length() > 60 ? a.substring(0, 60) : a;
 }
 static String target(String path) {
  String p = path.replaceFirst("^/api/(payments/)?admin/", "");
  int slash = p.indexOf('/');
  return slash < 0 ? p : p.substring(0, slash);
 }
}
