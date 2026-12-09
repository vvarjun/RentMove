package in.rentmove.api.service;

import com.fasterxml.jackson.databind.JsonNode;
import in.rentmove.api.model.AppUser;
import in.rentmove.api.model.Payment;
import in.rentmove.api.repo.RentInvoiceRepository;
import in.rentmove.api.repo.UserRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Provider-backed payments shared by rent invoices and short stays. All amounts come from
 * the server; the client supplies only an idempotency key and the signed checkout result.
 */
@Service
public class PaymentIntentService {
 private static final Logger log = LoggerFactory.getLogger(PaymentIntentService.class);
 public static final String RENT_INVOICE = "RENT_INVOICE";
 public static final String SHORT_STAY = "SHORT_STAY";
 private static final List<String> SETTLED = List.of("CAPTURED", "PARTIALLY_REFUNDED", "REFUNDED");

 private final JdbcTemplate jdbc;
 private final TransactionTemplate tx;
 private final RazorpayGateway gateway;
 private final CalendarService calendar;
 private final BillingService billing;
 private final RentInvoiceRepository invoices;
 private final UserRepository users;

 public record CheckoutConfig(boolean available, String mode, String keyId) {}
 public record Order(Long intentId, String mode, String keyId, String orderId, long amount,
                     String currency, String state) {}
 public record VerifyResult(Long intentId, String state, Long invoiceId, Long bookingId,
                            long amountPaise, String message) {}
 public record IntentView(Long id, String kind, Long referenceId, long amountPaise, String mode,
                          String state, String orderId, String paymentId, Instant createdAt, Instant updatedAt) {}
 public record RefundView(Long id, Long intentId, long amountPaise, String kind, String status, String refundId) {}
 public record ReconcileResult(Long intentId, String previousState, String newState, String detail) {}
 public record LiveBooking(Long bookingId,Long propertyId,String propertyTitle,String guestName,LocalDate checkIn,
                           LocalDate checkOut,BigDecimal total,String bookingStatus,String paymentState,Long intentId,String receipt) {}
 private record Prepared(Long intentId, long amount, String receipt, String providerOrderId,
                         String state, String mode, boolean create) {}

 public PaymentIntentService(JdbcTemplate jdbc, TransactionTemplate tx, RazorpayGateway gateway,
   CalendarService calendar, BillingService billing, RentInvoiceRepository invoices, UserRepository users) {
  this.jdbc = jdbc; this.tx = tx; this.gateway = gateway; this.calendar = calendar;
  this.billing = billing; this.invoices = invoices; this.users = users;
 }

 public CheckoutConfig config() {
  return new CheckoutConfig(gateway.available(), gateway.available() ? gateway.mode().name() : null,
    gateway.available() ? gateway.keyId() : null);
 }

 private static RuntimeException fail(HttpStatus status, String message) {
  return new ResponseStatusException(status, message);
 }
 private static long paise(BigDecimal amount) { return amount.movePointRight(2).longValueExact(); }
 private static Instant instant(Object value) { return ((java.sql.Timestamp) value).toInstant(); }

 private Map<String, Object> lockIntent(Long intentId) {
  List<Map<String, Object>> rows = jdbc.queryForList("select * from payment_intents where id=? for update", intentId);
  if (rows.isEmpty()) throw fail(HttpStatus.NOT_FOUND, "Payment not found");
  return rows.get(0);
 }
 private Map<String, Object> intentByOrder(String orderId) {
  List<Map<String, Object>> rows = jdbc.queryForList("select * from payment_intents where provider_order_id=?", orderId);
  return rows.isEmpty() ? null : rows.get(0);
 }
 private Map<String, Object> intentByPayment(String paymentId) {
  List<Map<String, Object>> rows = jdbc.queryForList("select * from payment_intents where provider_payment_id=?", paymentId);
  return rows.isEmpty() ? null : rows.get(0);
 }
 private void authorize(Map<String, Object> intent, AppUser actor) {
  long userId = ((Number) intent.get("user_id")).longValue();
  if (userId != actor.id && actor.role != AppUser.Role.ADMIN)
   throw fail(HttpStatus.FORBIDDEN, "This payment belongs to another user");
 }
 private static IntentView view(Map<String, Object> r) {
  return new IntentView(((Number) r.get("id")).longValue(), (String) r.get("kind"),
   ((Number) r.get("reference_id")).longValue(), ((Number) r.get("amount_paise")).longValue(),
   (String) r.get("mode"), (String) r.get("state"), (String) r.get("provider_order_id"),
   (String) r.get("provider_payment_id"), instant(r.get("created_at")), instant(r.get("updated_at")));
 }
 public IntentView get(Long intentId, AppUser actor) {
  Map<String, Object> row = jdbc.queryForMap("select * from payment_intents where id=?", intentId);
  authorize(row, actor);
  return view(row);
 }
 public List<IntentView> list(AppUser actor) {
  return jdbc.query("select * from payment_intents where user_id=? order by id desc",
   (rs, n) -> new IntentView(rs.getLong("id"), rs.getString("kind"), rs.getLong("reference_id"),
    rs.getLong("amount_paise"), rs.getString("mode"), rs.getString("state"),
    rs.getString("provider_order_id"), rs.getString("provider_payment_id"),
    rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant()), actor.id);
 }

 /** Creates (or reuses) a provider order. The client never supplies the amount. */
 public Order createOrder(String kind, Long referenceId, UUID requestKey, AppUser actor) {
  RazorpayGateway.Mode mode = gateway.mode();
  if (requestKey == null) throw fail(HttpStatus.BAD_REQUEST, "A request key is required");
  Prepared prepared = tx.execute(status -> {
   List<Map<String, Object>> prior = jdbc.queryForList("select * from payment_intents where idempotency_key=?", requestKey.toString());
   if (!prior.isEmpty()) {
    Map<String, Object> row = prior.get(0);
    if (!kind.equals(row.get("kind")) || !referenceId.equals(((Number) row.get("reference_id")).longValue())
      || ((Number) row.get("user_id")).longValue() != actor.id)
     throw fail(HttpStatus.CONFLICT, "Request key was used for a different payment");
    return new Prepared(((Number) row.get("id")).longValue(), ((Number) row.get("amount_paise")).longValue(),
      (String) row.get("receipt"), (String) row.get("provider_order_id"), (String) row.get("state"),
      (String) row.get("mode"), false);
   }
   long amount = payableAmount(kind, referenceId, actor);
   Integer attempt = jdbc.queryForObject("select coalesce(max(attempt_no),0)+1 from payment_intents where kind=? and reference_id=?", Integer.class, kind, referenceId);
   String receipt = "rm_" + kind.toLowerCase() + "_" + referenceId + "_" + attempt;
   jdbc.update("insert into payment_intents(kind,reference_id,user_id,attempt_no,amount_paise,receipt,idempotency_key,mode,state) values(?,?,?,?,?,?,?,?,'CREATING')",
    kind, referenceId, actor.id, attempt, amount, receipt, requestKey.toString(), mode.name());
   Long id = jdbc.queryForObject("select currval(pg_get_serial_sequence('payment_intents','id'))", Long.class);
   return new Prepared(id, amount, receipt, null, "CREATING", mode.name(), true);
  });
  if (prepared == null) throw fail(HttpStatus.CONFLICT, "Could not prepare the payment");
  if (!SETTLED.contains(prepared.state()) && !"READY".equals(prepared.state())
    && !"CREATING".equals(prepared.state()))
   throw fail(HttpStatus.CONFLICT, "This payment needs reconciliation before retrying");
  if (!prepared.create())
   return new Order(prepared.intentId(), prepared.mode(), gateway.keyId(), prepared.providerOrderId(),
     prepared.amount(), "INR", prepared.state());

  Map<?, ?> response;
  try {
   response = gateway.createOrder(prepared.amount(), prepared.receipt(),
     Map.of("kind", kind, "reference_id", String.valueOf(referenceId)));
  } catch (RuntimeException e) {
   log.error("Razorpay order creation failed for intent {}", prepared.intentId(), e);
   jdbc.update("update payment_intents set state='UNKNOWN',updated_at=now() where id=? and state='CREATING'", prepared.intentId());
   throw fail(HttpStatus.CONFLICT, "The provider order outcome is unknown; contact support before retrying");
  }
  String orderId = (String) response.get("id");
  jdbc.update("update payment_intents set state='READY',provider_order_id=?,updated_at=now() where id=? and state='CREATING'",
   orderId, prepared.intentId());
  return new Order(prepared.intentId(), prepared.mode(), gateway.keyId(), orderId, prepared.amount(), "INR", "READY");
 }

 /** Server-side amount and authorization for a new checkout. */
 private long payableAmount(String kind, Long referenceId, AppUser actor) {
  if (RENT_INVOICE.equals(kind)) {
   var inv = invoices.findById(referenceId).orElseThrow(() -> fail(HttpStatus.NOT_FOUND, "Invoice not found"));
   if (inv.tenant.id.longValue() != actor.id) throw fail(HttpStatus.FORBIDDEN, "Only the tenant can pay this invoice");
   BigDecimal balance = inv.amount.subtract(inv.amountPaid);
   if (inv.status.name().equals("VOID") || balance.signum() <= 0)
    throw fail(HttpStatus.BAD_REQUEST, "Invoice has no payable balance");
   return paise(balance);
  }
  if (SHORT_STAY.equals(kind)) {
   Map<String, Object> booking = lockBooking(referenceId);
   if (((Number) booking.get("guest_id")).longValue() != actor.id)
    throw fail(HttpStatus.FORBIDDEN, "Only the guest can pay for this stay");
   if (!validHold(booking)) throw fail(HttpStatus.CONFLICT, "Hold expired or dates are no longer available");
   return paise((BigDecimal) booking.get("total"));
  }
  throw fail(HttpStatus.BAD_REQUEST, "Unknown payment kind");
 }

 private Map<String, Object> lockBooking(Long bookingId) {
  List<Map<String, Object>> rows = jdbc.queryForList("select property_id from short_stay_bookings where id=?", bookingId);
  if (rows.isEmpty()) throw fail(HttpStatus.NOT_FOUND, "Booking not found");
  calendar.lock(((Number) rows.get(0).get("property_id")).longValue());
  return jdbc.queryForMap("select b.*,p.status as listing_status,p.category as listing_category,p.property_type,"
   + "p.available_from,p.available_until,now() as db_now from short_stay_bookings b join properties p on p.id=b.property_id where b.id=?", bookingId);
 }
 private static boolean validHold(Map<String, Object> row) {
  java.sql.Date from = (java.sql.Date) row.get("available_from"), until = (java.sql.Date) row.get("available_until");
  return "HELD".equals(row.get("status"))
   && instant(row.get("hold_expires_at")).isAfter(instant(row.get("db_now")))
   && "ACTIVE".equals(row.get("listing_status")) && "RENT".equals(row.get("listing_category"))
   && !"PLOT".equals(row.get("property_type")) && from != null && until != null
   && !((java.sql.Date) row.get("check_in")).before(from) && !((java.sql.Date) row.get("check_out")).after(until);
 }

 /** Verifies the checkout signature, the provider capture, then settles under the same locks as search. */
 public VerifyResult verify(Long intentId, String orderId, String paymentId, String signature, AppUser actor) {
  gateway.mode();
  Map<String, Object> intent = jdbc.queryForMap("select * from payment_intents where id=?", intentId);
  authorize(intent, actor);
  if (orderId == null || !orderId.equals(intent.get("provider_order_id")))
   throw fail(HttpStatus.BAD_REQUEST, "Order does not match this payment");
  if (paymentId == null || !paymentId.matches("pay_[A-Za-z0-9]+"))
   throw fail(HttpStatus.BAD_REQUEST, "Invalid payment id");
  if (!gateway.validCheckoutSignature(orderId, paymentId, signature))
   throw fail(HttpStatus.BAD_REQUEST, "Invalid payment signature");
  String state = (String) intent.get("state");
  if (SETTLED.contains(state) || "LATE_CAPTURE".equals(state))
   return result(intent, "Payment already recorded");
  if (!"READY".equals(state)) throw fail(HttpStatus.CONFLICT, "Payment requires reconciliation before retrying");
  Map<?, ?> payment = gateway.getPayment(paymentId);
  long amount = ((Number) intent.get("amount_paise")).longValue();
  if (payment == null || !paymentId.equals(payment.get("id")) || !orderId.equals(payment.get("order_id"))
   || !"captured".equals(payment.get("status")) || !"INR".equals(payment.get("currency"))
   || !(payment.get("amount") instanceof Number n) || n.longValue() != amount)
   throw fail(HttpStatus.BAD_REQUEST, "Payment is not captured or does not match this order");
  return settle(intent, paymentId, actor);
 }

 private VerifyResult settle(Map<String, Object> intent, String paymentId, AppUser actor) {
  Long intentId = ((Number) intent.get("id")).longValue();
  String kind = (String) intent.get("kind");
  Long referenceId = ((Number) intent.get("reference_id")).longValue();
  long amount = ((Number) intent.get("amount_paise")).longValue();
  boolean alreadyRecorded = jdbc.queryForObject("select count(*) from payments where provider_payment_id=?", Integer.class, paymentId) > 0;
  boolean free = !alreadyRecorded && (RENT_INVOICE.equals(kind) ? rentStillPayable(referenceId) : validHold(lockBooking(referenceId)));
  return tx.execute(status -> {
   Map<String, Object> current = lockIntent(intentId);
   String state = (String) current.get("state");
   if (SETTLED.contains(state)) return result(current, "Payment already recorded");
   if ("LATE_CAPTURE".equals(state)) return result(current, "Payment captured too late for the dates; refund required");
   if (!"READY".equals(state) && !"UNKNOWN".equals(state))
    throw fail(HttpStatus.CONFLICT, "Payment state changed; reconcile before retrying");
   if (!alreadyRecorded && !free) {
    jdbc.update("update payment_intents set state='LATE_CAPTURE',provider_payment_id=?,updated_at=now() where id=?", paymentId, intentId);
    return result(current, "Payment captured after the dates became unavailable; refund required");
   }
   if (!alreadyRecorded) {
    if (RENT_INVOICE.equals(kind)) {
     billing.payInvoice(referenceId, actor, new BillingService.PayRequest(BigDecimal.valueOf(amount, 2),
      Payment.Method.UPI, paymentId, "Razorpay " + current.get("mode") + " payment " + paymentId,
      (String) current.get("provider_order_id"), paymentId, intentId));
    } else {
     int changed = jdbc.update("update short_stay_bookings set status='CONFIRMED',confirmed_at=now(),commission_status='COLLECTED' where id=? and status='HELD' and hold_expires_at>now()", referenceId);
     if (changed != 1) {
      jdbc.update("update payment_intents set state='LATE_CAPTURE',provider_payment_id=?,updated_at=now() where id=?", paymentId, intentId);
      return result(current, "Payment captured after the hold expired; refund required");
     }
    }
   }
   jdbc.update("update payment_intents set state='CAPTURED',provider_payment_id=?,updated_at=now() where id=?", paymentId, intentId);
   return result(jdbc.queryForMap("select * from payment_intents where id=?", intentId), "Payment captured and recorded");
  });
 }

 private boolean rentStillPayable(Long invoiceId) {
  var inv = invoices.findById(invoiceId).orElseThrow(() -> fail(HttpStatus.NOT_FOUND, "Invoice not found"));
  return !"VOID".equals(inv.status.name()) && inv.amount.subtract(inv.amountPaid).signum() > 0;
 }

 private VerifyResult result(Map<String, Object> row, String message) {
  String kind = (String) row.get("kind");
  return new VerifyResult(((Number) row.get("id")).longValue(), (String) row.get("state"),
   RENT_INVOICE.equals(kind) ? ((Number) row.get("reference_id")).longValue() : null,
   SHORT_STAY.equals(kind) ? ((Number) row.get("reference_id")).longValue() : null,
   ((Number) row.get("amount_paise")).longValue(), message);
 }

 /** Processes a verified provider event. Returns DUPLICATE, IGNORED, PROCESSED or FAILED. */
 public String processWebhook(JsonNode event) {
  String type = event.path("event").asText("");
  JsonNode payment = event.path("payload").path("payment").path("entity");
  JsonNode refund = event.path("payload").path("refund").path("entity");
  String paymentId = payment.path("id").asText(null);
  String orderId = payment.path("order_id").asText(null);
  String refundId = refund.path("id").asText(null);
  String status = payment.path("status").asText(refund.path("status").asText(""));
  String key = type + "|" + (paymentId != null ? paymentId : refundId) + "|" + status;
  if (key.length() > 200) key = key.substring(0, 200);
  String payload = event.toString();
  int inserted = jdbc.update("insert into payment_webhook_events(event_key,event_type,order_id,payment_id,payload,status) values(?,?,?,?,cast(? as jsonb),'RECEIVED') on conflict do nothing",
   key, type, orderId, paymentId, payload);
  if (inserted == 0) {
   String previous = jdbc.queryForObject("select status from payment_webhook_events where event_key=?", String.class, key);
   if (!"FAILED".equals(previous)) return "DUPLICATE";
  }
  try {
   String outcome = applyWebhook(type, payment, refund, paymentId, orderId, refundId);
   jdbc.update("update payment_webhook_events set status=?,processed_at=now(),error=null where event_key=?", outcome, key);
   return outcome;
  } catch (RuntimeException e) {
   jdbc.update("update payment_webhook_events set status='FAILED',error=?,processed_at=now() where event_key=?",
    String.valueOf(e.getMessage()).substring(0, Math.min(500, String.valueOf(e.getMessage()).length())), key);
   return "FAILED";
  }
 }

 private String applyWebhook(String type, JsonNode payment, JsonNode refund, String paymentId,
   String orderId, String refundId) {
  if ("payment.captured".equals(type)) {
   Map<String, Object> intent = orderId == null ? null : intentByOrder(orderId);
   if (intent == null) return "IGNORED";
   long amount = ((Number) intent.get("amount_paise")).longValue();
   if (!"captured".equals(payment.path("status").asText()) || !"INR".equals(payment.path("currency").asText())
    || !payment.path("amount").canConvertToLong() || payment.path("amount").asLong() != amount)
    throw fail(HttpStatus.BAD_REQUEST, "Captured event does not match the intent");
   AppUser actor = users.findById(((Number) intent.get("user_id")).longValue())
    .orElseThrow(() -> fail(HttpStatus.NOT_FOUND, "Payment user not found"));
   settle(intent, paymentId, actor);
   return "PROCESSED";
  }
  if ("payment.failed".equals(type)) {
   Map<String, Object> intent = orderId == null ? null : intentByOrder(orderId);
   if (intent == null) return "IGNORED";
   if ("READY".equals(intent.get("state")))
    jdbc.update("update payment_intents set state='FAILED',provider_payment_id=coalesce(provider_payment_id,?),updated_at=now() where id=?",
     paymentId, intent.get("id"));
   return "PROCESSED";
  }
  if (refundId != null && type.startsWith("refund.")) {
   Integer changed = jdbc.update("update payment_refunds set status='PROCESSED',processed_at=now() where refund_id=? and status<>'PROCESSED'", refundId);
   if (changed == 0) return "IGNORED";
   Long intentId = jdbc.queryForObject("select intent_id from payment_refunds where refund_id=?", Long.class, refundId);
   Integer refunded = jdbc.queryForObject("select count(*) from payment_refunds where intent_id=? and status='PROCESSED'", Integer.class, intentId);
   String state = refunded != null && refunded > 1 ? "PARTIALLY_REFUNDED" : "REFUNDED";
   jdbc.update("update payment_intents set state=?,updated_at=now() where id=?", state, intentId);
   return "PROCESSED";
  }
  return "IGNORED";
 }

 /** Full or policy-based partial refund. The provider idempotency key prevents double refunds. */
 public RefundView refund(Long intentId, AppUser actor, String reason) {
  gateway.mode();
  Map<String, Object> intent = lockIntent(intentId);
  String kind = (String) intent.get("kind");
  String state = (String) intent.get("state");
  if (!SETTLED.contains(state)) throw fail(HttpStatus.CONFLICT, "Only a captured payment can be refunded");
  boolean owner = SHORT_STAY.equals(kind) && jdbc.queryForObject(
   "select count(*) from short_stay_bookings where id=? and owner_id=?", Integer.class,
   intent.get("reference_id"), actor.id) > 0;
  boolean payer = ((Number) intent.get("user_id")).longValue() == actor.id;
  if (!payer && !owner && actor.role != AppUser.Role.ADMIN)
   throw fail(HttpStatus.FORBIDDEN, "Only the payer, the owner or an operator can request this refund");
  long paid = ((Number) intent.get("amount_paise")).longValue();
  Integer refundedCount = jdbc.queryForObject("select count(*) from payment_refunds where intent_id=? and status<>'FAILED'", Integer.class, intentId);
  if (refundedCount != null && refundedCount > 0)
   throw fail(HttpStatus.CONFLICT, "A refund is already in progress for this payment");
  long amount = paid;
  String refundKind = "FULL";
  if (SHORT_STAY.equals(kind) && !owner && actor.role != AppUser.Role.ADMIN) {
   Map<String, Object> row = jdbc.queryForMap("select check_in from short_stay_bookings where id=?", intent.get("reference_id"));
   LocalDate date = ((java.sql.Date) row.get("check_in")).toLocalDate();
   var decision = ShortStayCancellationPolicy.evaluate(date, Instant.now(), BigDecimal.valueOf(paid, 2),
    ShortStayCancellationPolicy.Actor.GUEST);
   if (!decision.allowed()) throw fail(HttpStatus.CONFLICT, "Guest cancellation is unavailable at or after check-in");
   amount = paise(decision.refundAmount());
   refundKind = decision.refundPercent() == 100 ? "FULL" : "PARTIAL";
  }
  if (amount < 100) throw fail(HttpStatus.BAD_REQUEST, "Refund amount is below the provider minimum");
  String idempotencyKey = "rmrefund-" + intentId + "-" + amount + "-" + refundKind;
  Integer exists = jdbc.queryForObject("select count(*) from payment_refunds where idempotency_key=?", Integer.class, idempotencyKey);
  if (exists != null && exists > 0) {
   Map<String, Object> prior = jdbc.queryForMap("select * from payment_refunds where idempotency_key=?", idempotencyKey);
   return new RefundView(((Number) prior.get("id")).longValue(), intentId, amount, refundKind,
    (String) prior.get("status"), (String) prior.get("refund_id"));
  }
  jdbc.update("insert into payment_refunds(intent_id,payment_id,idempotency_key,amount_paise,reason,kind,status,requested_by) values(?,?,?,?,?,?, 'PENDING',?)",
   intentId, intent.get("provider_payment_id"), idempotencyKey, amount,
   reason == null || reason.isBlank() ? " rentmove-" + refundKind.toLowerCase() : reason, refundKind, actor.id);
  Long refundRow = jdbc.queryForObject("select currval(pg_get_serial_sequence('payment_refunds','id'))", Long.class);
  Map<?, ?> response;
  try {
   response = gateway.createRefund((String) intent.get("provider_payment_id"), amount,
    reason == null || reason.isBlank() ? "RentMove " + refundKind.toLowerCase() + " refund" : reason, idempotencyKey);
  } catch (RuntimeException e) {
   jdbc.update("update payment_refunds set status='FAILED' where id=?", refundRow);
   throw e;
  }
  String refundId = (String) response.get("id");
  String providerStatus = String.valueOf(response.get("status"));
  String localStatus = "processed".equalsIgnoreCase(providerStatus) ? "PROCESSED" : "PENDING";
  jdbc.update("update payment_refunds set refund_id=?,status=?,processed_at=case when ?='PROCESSED' then now() else null end where id=?",
   refundId, localStatus, localStatus, refundRow);
  jdbc.update("update payment_intents set state=?,updated_at=now() where id=?", "FULL".equals(refundKind) ? "REFUNDED" : "PARTIALLY_REFUNDED", intentId);
  if (SHORT_STAY.equals(kind)) {
   jdbc.update("update short_stay_bookings set status='CANCELLED',cancelled_at=now(),cancelled_by=?,commission_status='REFUNDED',payout_status='WITHHELD' where id=? and status='CONFIRMED'",
    actor.id, intent.get("reference_id"));
  }
  return new RefundView(refundRow, intentId, amount, refundKind, localStatus, refundId);
 }

 public RefundView refundBooking(Long bookingId, AppUser actor, String reason) {
  List<Map<String, Object>> rows = jdbc.queryForList("select id from payment_intents where kind=? and reference_id=? and state in ('CAPTURED','PARTIALLY_REFUNDED','REFUNDED') order by id desc limit 1",
   SHORT_STAY, bookingId);
  if (rows.isEmpty()) throw fail(HttpStatus.NOT_FOUND, "No provider payment is linked to this booking");
  return refund(((Number) rows.get(0).get("id")).longValue(), actor, reason);
 }

 public List<LiveBooking> bookings(AppUser actor) {
  return jdbc.query("""
   select b.id as booking_id,b.property_id,p.title,u.name as guest_name,b.check_in,b.check_out,b.total,
          b.status as booking_status,i.state as payment_state,i.id as intent_id,o.receipt
   from payment_intents i
   join short_stay_bookings b on b.id=i.reference_id and i.kind='SHORT_STAY'
   join properties p on p.id=b.property_id join app_users u on u.id=b.guest_id
   left join short_stay_test_orders o on o.booking_id=b.id
   where (b.guest_id=? or b.owner_id=?) and i.state in ('CAPTURED','LATE_CAPTURE','PARTIALLY_REFUNDED','REFUNDED')
   order by b.check_in desc,b.id desc
   """,(rs,n)->new LiveBooking(rs.getLong("booking_id"),rs.getLong("property_id"),rs.getString("title"),
    rs.getString("guest_name"),rs.getDate("check_in").toLocalDate(),rs.getDate("check_out").toLocalDate(),
    rs.getBigDecimal("total"),rs.getString("booking_status"),rs.getString("payment_state"),rs.getLong("intent_id"),
    rs.getString("receipt")),actor.id,actor.id);
 }

 public List<IntentView> stuck() {
  return jdbc.query("select * from payment_intents where state in ('CREATING','UNKNOWN','READY','LATE_CAPTURE') and updated_at < now() - interval '10 minutes' order by updated_at",
   (rs, n) -> new IntentView(rs.getLong("id"), rs.getString("kind"), rs.getLong("reference_id"),
    rs.getLong("amount_paise"), rs.getString("mode"), rs.getString("state"),
    rs.getString("provider_order_id"), rs.getString("provider_payment_id"),
    rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant()));
 }

 /** Operator-assisted reconciliation; only advances intents with an unambiguous provider capture. */
 public ReconcileResult reconcile(Long intentId, AppUser actor) {
  if (actor.role != AppUser.Role.ADMIN) throw fail(HttpStatus.FORBIDDEN, "Operator access required");
  Map<String, Object> intent = jdbc.queryForMap("select * from payment_intents where id=?", intentId);
  String previous = (String) intent.get("state");
  if (!List.of("READY", "LATE_CAPTURE", "UNKNOWN").contains(previous))
   throw fail(HttpStatus.CONFLICT, "This payment does not need reconciliation");
  String paymentId = (String) intent.get("provider_payment_id");
  if (paymentId == null && intent.get("provider_order_id") != null) {
   paymentId = gateway.firstCapturedPayment((String) intent.get("provider_order_id"));
  }
  if (paymentId == null) throw fail(HttpStatus.CONFLICT, "No captured provider payment found; reconcile manually in the provider dashboard");
  Map<?, ?> payment = gateway.getPayment(paymentId);
  if (payment == null || !"captured".equals(payment.get("status")) || !"INR".equals(payment.get("currency"))
   || !(payment.get("amount") instanceof Number n) || n.longValue() != ((Number) intent.get("amount_paise")).longValue())
   throw fail(HttpStatus.CONFLICT, "Provider payment does not match this intent");
  String newState = "LATE_CAPTURE".equals(previous) ? "LATE_CAPTURE" : "CAPTURED";
  if ("CAPTURED".equals(newState)) {
   AppUser payer = users.findById(((Number) intent.get("user_id")).longValue())
    .orElseThrow(() -> fail(HttpStatus.NOT_FOUND, "Payment user not found"));
   settle(intent, paymentId, payer);
   newState = (String) jdbc.queryForObject("select state from payment_intents where id=?", String.class, intentId);
  } else {
   jdbc.update("update payment_intents set provider_payment_id=?,updated_at=now() where id=?", paymentId, intentId);
  }
  return new ReconcileResult(intentId, previous, newState, "Provider capture verified; no duplicate payment was created");
 }
}
