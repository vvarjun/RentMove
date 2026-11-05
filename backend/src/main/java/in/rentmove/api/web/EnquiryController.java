package in.rentmove.api.web;
import in.rentmove.api.model.*;import in.rentmove.api.repo.*;import jakarta.validation.Valid;import jakarta.validation.constraints.*;
import org.springframework.http.*;import org.springframework.security.core.Authentication;import org.springframework.web.bind.annotation.*;import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;import java.util.List;
@RestController @RequestMapping("/api/enquiries") public class EnquiryController {
 private final EnquiryRepository enquiries;private final PropertyRepository properties;private final UserRepository users;private final EnquiryMessageRepository messages;
 public EnquiryController(EnquiryRepository e,PropertyRepository p,UserRepository u,EnquiryMessageRepository m){enquiries=e;properties=p;users=u;messages=m;}
 public record NewEnquiry(@NotNull Long propertyId,@NotBlank @Size(max=2000) String message){}
 public record View(Long id,Long propertyId,String propertyTitle,String propertyCategory,String propertyStatus,String senderName,String senderEmail,String message,Instant createdAt){}
 public record MessageRequest(@NotBlank @Size(max=2000) String body){}
 public record MessageView(Long id,String senderName,String body,Instant createdAt,boolean mine){}
 private AppUser current(Authentication a){return users.findByEmail(a.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
 private View view(Enquiry e){return new View(e.id,e.property.id,e.property.title,e.property.category.name(),e.property.status.name(),e.sender.name,e.sender.email,e.message,e.createdAt);}
 private Enquiry thread(Long id,AppUser user){Enquiry e=enquiries.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Conversation not found"));if(!e.sender.id.equals(user.id)&&!e.property.owner.id.equals(user.id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You are not part of this conversation");return e;}
 private MessageView messageView(EnquiryMessage m,AppUser user){return new MessageView(m.id,m.sender.name,m.body,m.createdAt,m.sender.id.equals(user.id));}
 @PostMapping @ResponseStatus(HttpStatus.CREATED) public View send(@Valid @RequestBody NewEnquiry r,Authentication a){Property p=properties.findById(r.propertyId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));if(p.status!=Property.Status.ACTIVE)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Listing unavailable");AppUser u=current(a);if(p.owner.id.equals(u.id))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Cannot enquire about own listing");Enquiry e=new Enquiry();e.property=p;e.sender=u;e.message=r.message();return view(enquiries.saveAndFlush(e));}
 @GetMapping("/received") public List<View> received(Authentication a){return enquiries.findByPropertyOwnerIdOrderByIdDesc(current(a).id).stream().map(this::view).toList();}
 @GetMapping("/sent") public List<View> sent(Authentication a){return enquiries.findBySenderIdOrderByIdDesc(current(a).id).stream().map(this::view).toList();}
 @GetMapping("/{id}/messages") public List<MessageView> conversation(@PathVariable Long id,Authentication a){AppUser u=current(a);thread(id,u);return messages.findByEnquiryIdOrderByCreatedAtAscIdAsc(id).stream().map(m->messageView(m,u)).toList();}
 @PostMapping("/{id}/messages") @ResponseStatus(HttpStatus.CREATED) public MessageView reply(@PathVariable Long id,@Valid @RequestBody MessageRequest r,Authentication a){AppUser u=current(a);Enquiry e=thread(id,u);EnquiryMessage m=new EnquiryMessage();m.enquiry=e;m.sender=u;m.body=r.body().trim();return messageView(messages.saveAndFlush(m),u);}
}
