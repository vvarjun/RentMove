package in.rentmove.api.web;
import in.rentmove.api.model.*; import in.rentmove.api.repo.*; import jakarta.validation.Valid; import jakarta.validation.constraints.*;
import org.springframework.http.*; import org.springframework.security.core.Authentication; import org.springframework.web.bind.annotation.*; import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal; import java.time.Instant; import java.time.LocalDate; import java.util.ArrayList; import java.util.List; import java.util.Set; import java.util.HashSet;
@RestController @RequestMapping("/api/properties") public class PropertyController {
 private static final int MAX_IMAGES=10;
 private final PropertyRepository props;private final UserRepository users;private final in.rentmove.api.service.CalendarService calendar;
 public PropertyController(PropertyRepository props,UserRepository users,in.rentmove.api.service.CalendarService calendar){this.props=props;this.users=users;this.calendar=calendar;}
 public record Listing(Long id,String title,String description,String city,String locality,String state,String category,String propertyType,BigDecimal price,BigDecimal areaSqft,String imageUrl,List<String> images,String status,Instant createdAt,String ownerName,Property.StayType stayType,LocalDate availableFrom,LocalDate availableUntil){}
 public record Create(@NotBlank String title,@NotBlank String description,@NotBlank String city,String locality,String state,@NotNull Property.Category category,@NotNull Property.PropertyType propertyType,@NotNull @DecimalMin("1") BigDecimal price,BigDecimal areaSqft,String imageUrl,List<String> imageUrls,Property.StayType stayType,LocalDate availableFrom,LocalDate availableUntil){}
 public record ChangeStatus(@NotNull Property.Status status){}
 public record ImageRequest(@NotBlank @Size(max=1000) String url){}
 static Listing dto(Property p){return new Listing(p.id,p.title,p.description,p.city,p.locality,p.state,p.category.name(),p.propertyType.name(),p.price,p.areaSqft,p.imageUrl,
   p.images.stream().map(i->i.url).toList(),p.status.name(),p.createdAt,p.owner.name,p.stayType,p.availableFrom,p.availableUntil);}
 private AppUser current(Authentication auth){return users.findByEmail(auth.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
 private Property owned(Long id,Authentication auth){Property p=props.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Property not found"));if(!p.owner.id.equals(current(auth).id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This property belongs to another owner");return p;}
 @GetMapping public List<Listing> search(@RequestParam(required=false) String city,@RequestParam(required=false) Property.Category category,@RequestParam(required=false) Property.PropertyType type,@RequestParam(required=false) BigDecimal maxPrice,@RequestParam(required=false) Property.StayType stayType,@RequestParam(required=false) LocalDate startDate,@RequestParam(required=false) LocalDate endDate){
  if((startDate==null)!=(endDate==null)||startDate!=null&&endDate.isBefore(startDate))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Provide a valid start and end date");
  if(stayType!=null&&stayType!=Property.StayType.SHORT_TERM&&stayType!=Property.StayType.LONG_TERM)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose short-term or long-term");
  boolean filtered=stayType!=null||startDate!=null;
  Set<Long> blocked=startDate==null?Set.of():calendar.unavailable(startDate,endDate);
  return props.search(city==null||city.isBlank()?null:city,category,type,maxPrice).stream()
   .filter(p->!filtered||p.category==Property.Category.RENT)
   .filter(p->stayType==null||p.stayType==stayType||p.stayType==Property.StayType.BOTH)
   .filter(p->startDate==null||p.availableFrom!=null&&p.availableUntil!=null&&!startDate.isBefore(p.availableFrom)&&!endDate.isAfter(p.availableUntil)&&!blocked.contains(p.id))
   .map(PropertyController::dto).toList();
 }
 private void availability(Property p,Create r){
  if(r.availableFrom()!=null&&r.availableUntil()!=null&&r.availableUntil().isBefore(r.availableFrom()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Available until must be on or after available from");
  p.stayType=r.stayType()==null?Property.StayType.UNSPECIFIED:r.stayType();p.availableFrom=r.availableFrom();p.availableUntil=r.availableUntil();
 }
 @GetMapping("/{id}") public Listing get(@PathVariable Long id){Property p=props.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));if(p.status!=Property.Status.ACTIVE)throw new ResponseStatusException(HttpStatus.NOT_FOUND);return dto(p);}
 @GetMapping("/mine") public List<Listing> mine(Authentication a){return props.findByOwnerIdOrderByIdDesc(current(a).id).stream().map(PropertyController::dto).toList();}
 @GetMapping("/mine/{id}") public Listing mineOne(@PathVariable Long id,Authentication a){return dto(owned(id,a));}
 @PutMapping("/{id}") @org.springframework.transaction.annotation.Transactional public Listing update(@PathVariable Long id,@Valid @RequestBody Create r,Authentication a){
  calendar.lock(id);Property p=owned(id,a);List<String> urls=new ArrayList<>();
  if(r.imageUrls()!=null)for(String url:r.imageUrls())if(url!=null&&!url.isBlank()){
   String trimmed=url.trim();if(trimmed.length()>1000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Image URL is too long");urls.add(trimmed);
  }
  if(urls.size()>MAX_IMAGES)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A property can have at most "+MAX_IMAGES+" images");
  p.title=r.title();p.description=r.description();p.city=r.city();p.locality=r.locality();p.state=r.state()==null||r.state().isBlank()?"Kerala":r.state();p.category=r.category();p.propertyType=r.propertyType();p.price=r.price();p.areaSqft=r.areaSqft();
  availability(p,r);
  p.images.clear();
  for(int i=0;i<urls.size();i++){PropertyImage img=new PropertyImage();img.property=p;img.url=urls.get(i);img.sortOrder=i;p.images.add(img);}
  p.imageUrl=urls.isEmpty()?null:urls.get(0);return dto(props.saveAndFlush(p));
 }
 @PostMapping @ResponseStatus(HttpStatus.CREATED) public Listing create(@Valid @RequestBody Create r,Authentication a){
  List<String> urls=new ArrayList<>();
  if(r.imageUrls()!=null)for(String url:r.imageUrls())if(url!=null&&!url.isBlank())urls.add(url.trim());
  if(urls.isEmpty()&&r.imageUrl()!=null&&!r.imageUrl().isBlank())urls.add(r.imageUrl().trim());
  if(urls.size()>MAX_IMAGES)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A property can have at most "+MAX_IMAGES+" images");
  Property p=new Property();p.owner=current(a);p.title=r.title();p.description=r.description();p.city=r.city();p.locality=r.locality();p.state=r.state()==null||r.state().isBlank()?"Kerala":r.state();p.category=r.category();p.propertyType=r.propertyType();p.price=r.price();p.areaSqft=r.areaSqft();
  availability(p,r);
  p.imageUrl=urls.isEmpty()?null:urls.get(0);
  for(int i=0;i<urls.size();i++){PropertyImage img=new PropertyImage();img.property=p;img.url=urls.get(i);img.sortOrder=i;p.images.add(img);}
  return dto(props.saveAndFlush(p));
 }
 @PostMapping("/{id}/images") @ResponseStatus(HttpStatus.CREATED) public Listing addImage(@PathVariable Long id,@Valid @RequestBody ImageRequest r,Authentication a){
  Property p=owned(id,a);
  if(p.images.size()>=MAX_IMAGES)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A property can have at most "+MAX_IMAGES+" images");
  String url=r.url().trim();
  if(p.images.stream().noneMatch(i->i.url.equals(url))){PropertyImage img=new PropertyImage();img.property=p;img.url=url;img.sortOrder=p.images.size();p.images.add(img);}
  if(p.imageUrl==null||p.imageUrl.isBlank())p.imageUrl=p.images.isEmpty()?null:p.images.get(0).url;
  return dto(props.saveAndFlush(p));
 }
 @DeleteMapping("/{id}/images/{imageId}") public Listing removeImage(@PathVariable Long id,@PathVariable Long imageId,Authentication a){
  Property p=owned(id,a);
  p.images.removeIf(i->i.id.equals(imageId));
  for(int i=0;i<p.images.size();i++)p.images.get(i).sortOrder=i;
  p.imageUrl=p.images.isEmpty()?null:p.images.get(0).url;
  return dto(props.saveAndFlush(p));
 }
 @PatchMapping("/{id}/status") @org.springframework.transaction.annotation.Transactional public Listing status(@PathVariable Long id,@RequestBody @Valid ChangeStatus r,Authentication a){calendar.lock(id);Property p=owned(id,a);p.status=r.status();return dto(props.save(p));}
}
