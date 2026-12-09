package in.rentmove.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.rentmove.api.service.PaymentIntentService;
import in.rentmove.api.service.RazorpayGateway;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Public Razorpay webhook: signature first, then replay-safe processing. */
@RestController
public class PaymentWebhookController {
 private final RazorpayGateway gateway; private final PaymentIntentService payments; private final ObjectMapper mapper;
 public PaymentWebhookController(RazorpayGateway gateway,PaymentIntentService payments,ObjectMapper mapper){
  this.gateway=gateway;this.payments=payments;this.mapper=mapper;
 }
 @PostMapping(value="/api/webhooks/razorpay",consumes=MediaType.APPLICATION_JSON_VALUE)
 public ResponseEntity<Map<String,String>> webhook(@RequestBody byte[] body,
   @RequestHeader(value="X-Razorpay-Signature",required=false) String signature){
  gateway.verifyWebhookSignature(new String(body,StandardCharsets.UTF_8),signature);
  JsonNode event;
  try{event=mapper.readTree(body);}catch(Exception e){return ResponseEntity.badRequest().body(Map.of("status","INVALID_JSON"));}
  if(event==null||!event.isObject()||!event.has("event"))return ResponseEntity.badRequest().body(Map.of("status","INVALID_EVENT"));
  String outcome=payments.processWebhook(event);
  return ResponseEntity.ok(Map.of("status",outcome));
 }
}
