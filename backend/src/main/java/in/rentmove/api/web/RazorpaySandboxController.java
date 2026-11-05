package in.rentmove.api.web;

import in.rentmove.api.model.*;
import in.rentmove.api.repo.*;
import in.rentmove.api.service.BillingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Test-mode rent checkout only. No live keys, mandates, transfers or settlements. */
@RestController @RequestMapping("/api/sandbox/razorpay")
public class RazorpaySandboxController {
 private final String key,secret; private final UserRepository users; private final RentInvoiceRepository invoices;
 private final BillingService billing; private final JdbcTemplate jdbc; private final RestClient client;
 public RazorpaySandboxController(@Value("${app.razorpay-key-id:}") String key,@Value("${app.razorpay-key-secret:}") String secret,
     UserRepository users,RentInvoiceRepository invoices,BillingService billing,JdbcTemplate jdbc){
  this.key=key;this.secret=secret;this.users=users;this.invoices=invoices;this.billing=billing;this.jdbc=jdbc;
  this.client=RestClient.builder().baseUrl("https://api.razorpay.com/v1").build();
 }
 public record OrderRequest(@NotNull Long invoiceId){}
 public record VerifyRequest(@NotBlank @Size(max=100) String orderId,@NotBlank @Size(max=100) String paymentId,@NotBlank @Size(max=128) String signature){}
 public record OrderView(String keyId,String orderId,long amount,String currency){}
 private void configured(){if(!key.startsWith("rzp_test_")||secret.isBlank())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Configure Razorpay test credentials; live keys are not accepted");}
 private AppUser current(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
 @PostMapping("/orders") @Transactional public OrderView order(@Valid @RequestBody OrderRequest request,Authentication auth){
  configured();AppUser user=current(auth);
  RentInvoice inv=invoices.findLockedById(request.invoiceId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Invoice not found"));
  if(!inv.tenant.id.equals(user.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Only the tenant can initiate checkout");
  BigDecimal balance=inv.amount.subtract(inv.amountPaid);
  if(inv.status==RentInvoice.Status.VOID||balance.signum()<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invoice has no payable balance");
  long amount=balance.movePointRight(2).longValueExact();
  if(amount<100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"The minimum test payment is ₹1.00");
  Map<?,?> response;
  try{response=client.post().uri("/orders").headers(h->h.setBasicAuth(key,secret)).body(Map.of("amount",amount,"currency","INR","receipt","rm_"+UUID.randomUUID().toString().replace("-","").substring(0,24))).retrieve().body(Map.class);}
  catch(RestClientResponseException e){if(e.getStatusCode().value()==401)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Razorpay rejected the test credentials");throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Razorpay could not create the test order");}
  catch(RestClientException e){throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Could not connect to Razorpay");}
  if(response==null||!(response.get("id") instanceof String id)||!id.startsWith("order_"))throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Invalid Razorpay order response");
  jdbc.update("insert into sandbox_orders(order_id,invoice_id,tenant_id,amount_paise) values(?,?,?,?)",id,inv.id,user.id,amount);
  return new OrderView(key,id,amount,"INR");
 }
 @PostMapping("/verify") @Transactional public BillingService.InvoiceView verify(@Valid @RequestBody VerifyRequest request,Authentication auth){
  configured();AppUser user=current(auth);
  var rows=jdbc.queryForList("select * from sandbox_orders where order_id=? for update",request.orderId());
  if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Order not found");
  var row=rows.get(0);if(((Number)row.get("tenant_id")).longValue()!=user.id)throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  if(row.get("payment_id")!=null)throw new ResponseStatusException(HttpStatus.CONFLICT,"Order already recorded");
  if(!validSignature(request.orderId()+"|"+request.paymentId(),request.signature()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid payment signature");
  Map<?,?> payment=client.get().uri("/payments/{id}",request.paymentId()).headers(h->h.setBasicAuth(key,secret)).retrieve().body(Map.class);
  long amount=((Number)row.get("amount_paise")).longValue();
  if(payment==null||!request.orderId().equals(payment.get("order_id"))||!"captured".equals(payment.get("status"))||!"INR".equals(payment.get("currency"))||!(payment.get("amount") instanceof Number n)||n.longValue()!=amount)
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Payment is not captured or does not match this order");
  long invoiceId=((Number)row.get("invoice_id")).longValue();
  BillingService.InvoiceView result=billing.payInvoice(invoiceId,user,new BillingService.PayRequest(BigDecimal.valueOf(amount,2),Payment.Method.MOCK,request.paymentId(),"Razorpay test-mode captured payment; no real funds"));
  jdbc.update("update sandbox_orders set payment_id=? where order_id=?",request.paymentId(),request.orderId());
  return result;
 }
 private boolean validSignature(String data,String signature){
  try{Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));byte[] expected=mac.doFinal(data.getBytes(StandardCharsets.UTF_8));return MessageDigest.isEqual(expected,HexFormat.of().parseHex(signature));}catch(Exception e){return false;}
 }
}
