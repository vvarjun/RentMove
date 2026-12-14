package in.rentmove.api.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.function.Supplier;

/**
 * Who may read /actuator/prometheus: a scraper sending basic auth with METRICS_TOKEN as the password, or, when no
 * token is set, only requests from this machine. (Basic rather than bearer, so the JWT filter leaves it alone.)
 */
@Component
public class MetricsAccess implements AuthorizationManager<RequestAuthorizationContext> {
 private final byte[] token;
 public MetricsAccess(@Value("${app.metrics-token:}") String token) { this.token = token.getBytes(StandardCharsets.UTF_8); }

 @Override public AuthorizationDecision check(Supplier<Authentication> authentication, RequestAuthorizationContext context) {
  return new AuthorizationDecision(allowed(context.getRequest()));
 }

 boolean allowed(HttpServletRequest request) {
  if (token.length == 0) return loopback(request.getRemoteAddr());
  String header = request.getHeader("Authorization");
  if (header == null || !header.regionMatches(true, 0, "Basic ", 0, 6)) return false;
  String decoded;
  try { decoded = new String(Base64.getDecoder().decode(header.substring(6).trim()), StandardCharsets.UTF_8); }
  catch (IllegalArgumentException e) { return false; }
  int colon = decoded.indexOf(':');
  return colon >= 0 && MessageDigest.isEqual(decoded.substring(colon + 1).getBytes(StandardCharsets.UTF_8), token);
 }

 static boolean loopback(String address) {
  try { return address != null && InetAddress.getByName(address).isLoopbackAddress(); } catch (Exception e) { return false; }
 }
}
