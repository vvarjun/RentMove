package in.rentmove.api.web;

import in.rentmove.api.model.AppUser;
import in.rentmove.api.repo.UserRepository;
import in.rentmove.api.service.IndianMobile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;

/** The signed-in user's phone number and SMS/WhatsApp reminder opt-ins. */
@RestController @RequestMapping("/api/account")
public class AccountController {
 private final UserRepository users;
 private final boolean smsAvailable, whatsappAvailable;

 public AccountController(UserRepository users,
                          @Value("${app.reminders.sms-enabled:false}") boolean smsAvailable,
                          @Value("${app.reminders.whatsapp-enabled:false}") boolean whatsappAvailable) {
  this.users = users; this.smsAvailable = smsAvailable; this.whatsappAvailable = whatsappAvailable;
 }

 /** smsAvailable/whatsappAvailable say whether this deployment sends that channel at all. */
 public record Messaging(String phone, boolean sms, boolean whatsapp, Instant consentAt,
                         boolean smsAvailable, boolean whatsappAvailable) {}
 public record MessagingUpdate(String phone, boolean sms, boolean whatsapp) {}

 @GetMapping("/messaging")
 public Messaging get(Authentication a) { return view(current(a)); }

 @PutMapping("/messaging") @Transactional
 public Messaging update(@RequestBody MessagingUpdate r, Authentication a) {
  if (r == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing settings");
  String phone = null;
  if (r.phone() != null && !r.phone().isBlank())
   phone = IndianMobile.normalise(r.phone()).orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
     "Enter a 10-digit Indian mobile number, for example 98765 43210"));
  if ((r.sms() || r.whatsapp()) && phone == null)
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add a mobile number to get SMS or WhatsApp reminders");
  if (r.sms() && !smsAvailable)
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SMS reminders are not available yet");
  if (r.whatsapp() && !whatsappAvailable)
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "WhatsApp reminders are not available yet");
  AppUser u = current(a);  // after validation, so bad input never touches the database
  boolean newConsent = (r.sms() && !u.smsReminders) || (r.whatsapp() && !u.whatsappReminders)
    || ((r.sms() || r.whatsapp()) && phone != null && !phone.equals(u.phone));
  u.phone = phone; u.smsReminders = r.sms(); u.whatsappReminders = r.whatsapp();
  if (newConsent) u.messagingConsentAt = Instant.now();
  if (!u.smsReminders && !u.whatsappReminders) u.messagingConsentAt = null;
  return view(users.save(u));
 }

 private Messaging view(AppUser u) {
  return new Messaging(IndianMobile.pretty(u.phone), u.smsReminders, u.whatsappReminders, u.messagingConsentAt,
    smsAvailable, whatsappAvailable);
 }
 private AppUser current(Authentication a) {
  return users.findByEmail(a.getName()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
 }
}
