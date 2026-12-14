package in.rentmove.api.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.rentmove.api.service.AuditLog;
import in.rentmove.api.web.ApiExceptionHandler;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;

/**
 * Applies the per-IP and per-user limits to sign-in, sign-up, token refresh, uploads and enquiries. Runs after
 * Spring Security, so the signed-in user is known. The per-account login limit is applied in AuthController,
 * where the email address has been read.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {
 private final RateLimits limits; private final AuditLog audit; private final ObjectMapper json;
 public RateLimitFilter(RateLimits limits, AuditLog audit, ObjectMapper json) { this.limits = limits; this.audit = audit; this.json = json; }

 @Override protected boolean shouldNotFilter(HttpServletRequest request) { return !"POST".equals(request.getMethod()); }

 @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
  RateLimiter.Rule rule = rule(request.getRequestURI());
  if (rule != null) {
   String key = rule == RateLimits.UPLOAD_USER || rule == RateLimits.ENQUIRY_USER ? user(request) : "ip:" + request.getRemoteAddr();
   long wait = limits.check(rule, key);
   if (wait > 0) {
    audit.record("auth.rate_limited", null, signedIn(), "rule", rule.name(), request.getRequestURI());
    response.setStatus(429);
    response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(wait));
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    json.writeValue(response.getOutputStream(), new ApiExceptionHandler.ApiError(Instant.now(), 429, "Too Many Requests",
      new RateLimits.Limited(wait).getReason(), request.getRequestURI()));
    return;
   }
  }
  chain.doFilter(request, response);
 }

 static RateLimiter.Rule rule(String path) {
  return switch (path) {
   case "/api/auth/login", "/api/auth/google" -> RateLimits.LOGIN_IP;
   case "/api/auth/register" -> RateLimits.SIGNUP_IP;
   case "/api/auth/refresh" -> RateLimits.REFRESH_IP;
   case "/api/enquiries" -> RateLimits.ENQUIRY_USER;
   default -> path.startsWith("/api/uploads/") ? RateLimits.UPLOAD_USER : null;
  };
 }

 private static String signedIn() {
  Authentication a = SecurityContextHolder.getContext().getAuthentication();
  return a == null || !a.isAuthenticated() || "anonymousUser".equals(a.getName()) ? null : a.getName();
 }
 private static String user(HttpServletRequest request) { String u = signedIn(); return u == null ? "ip:" + request.getRemoteAddr() : "user:" + u; }
}
