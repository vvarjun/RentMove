package in.rentmove.api.web;
import in.rentmove.api.model.*; import in.rentmove.api.repo.*; import jakarta.validation.Valid; import jakarta.validation.constraints.*;
import org.springframework.http.*; import org.springframework.security.core.Authentication; import org.springframework.web.bind.annotation.*; import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal; import java.time.Instant; import java.time.LocalDate; import java.util.ArrayList; import java.util.List; import java.util.Set; import java.util.HashSet;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.Map; import java.util.stream.Collectors;
@RestController @RequestMapping("/api/properties") public class PropertyController {
 private static final int MAX_IMAGES=10;
 private final PropertyRepository props;private final UserRepository users;private final in.rentmove.api.service.CalendarService calendar;private final JdbcTemplate jdbc;private final in.rentmove.api.service.PricingService pricing;private final in.rentmove.api.service.ListingFilters filters;
 public PropertyController(PropertyRepository props,UserRepository users,in.rentmove.api.service.CalendarService calendar,JdbcTemplate jdbc,in.rentmove.api.service.PricingService pricing,in.rentmove.api.service.ListingFilters filters){this.props=props;this.users=users;this.calendar=calendar;this.jdbc=jdbc;this.pricing=pricing;this.filters=filters;}
 public record Listing(Long id,String title,String description,String city,String locality,String state,String category,String propertyType,BigDecimal price,BigDecimal areaSqft,String imageUrl,List<String> images,String status,Instant createdAt,String ownerName,Property.StayType stayType,LocalDate availableFrom,LocalDate availableUntil,BigDecimal securityDeposit,String rentalConditions,BigDecimal nightlyRate,LocalDate nextAvailableDate,boolean premiumOwner,
   boolean verifiedOwner,Double latitude,Double longitude,boolean locationPinned,Double distanceKm){}
 public record Create(@NotBlank String title,@NotBlank String description,@NotBlank String city,String locality,String state,@NotNull Property.Category category,@NotNull Property.PropertyType propertyType,@NotNull @DecimalMin("1") BigDecimal price,BigDecimal areaSqft,String imageUrl,List<String> imageUrls,Property.StayType stayType,LocalDate availableFrom,LocalDate availableUntil,@DecimalMin("0") BigDecimal securityDeposit,@Size(max=2000) String rentalConditions,@DecimalMin("0.01") BigDecimal nightlyRate,
   @DecimalMin("6") @DecimalMax("37") Double latitude,@DecimalMin("68") @DecimalMax("98") Double longitude){}
 public record ChangeStatus(@NotNull Property.Status status){}
 public record ImageRequest(@NotBlank @Size(max=1000) String url){}
 Listing dto(Property p){return dto(p,null);}
 Listing dto(Property p,LocalDate next){return dto(p,next,null);}
 Listing dto(Property p,LocalDate next,Double distanceKm){return new Listing(p.id,p.title,p.description,p.city,p.locality,p.state,p.category.name(),p.propertyType.name(),p.price,p.areaSqft,p.imageUrl,
   p.images.stream().map(i->i.url).toList(),p.status.name(),p.createdAt,p.owner.name,p.stayType,p.availableFrom,p.availableUntil,p.securityDeposit,p.rentalConditions,p.nightlyRate,next,pricing.isPremium(p.owner.id),
   p.owner.verifiedAt!=null,p.latitude,p.longitude,p.locationPinned,distanceKm);}
 private AppUser current(Authentication auth){return users.findByEmail(auth.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED));}
 private Property owned(Long id,Authentication auth){Property p=props.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Property not found"));if(!p.owner.id.equals(current(auth).id))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This property belongs to another owner");return p;}
 @GetMapping public ResponseEntity<List<Listing>> search(@RequestParam(required=false) String city,@RequestParam(required=false) Property.Category category,@RequestParam(required=false) Property.PropertyType type,@RequestParam(required=false) BigDecimal maxPrice,@RequestParam(required=false) Property.StayType stayType,@RequestParam(required=false) LocalDate startDate,@RequestParam(required=false) LocalDate endDate,
   @RequestParam(required=false) String near,@RequestParam(required=false) Double lat,@RequestParam(required=false) Double lng,@RequestParam(required=false) Integer radiusKm,
   @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="24") int size){
  if((startDate==null)!=(endDate==null)||startDate!=null&&endDate.isBefore(startDate))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Provide a valid start and end date");
  if(stayType!=null&&stayType!=Property.StayType.SHORT_TERM&&stayType!=Property.StayType.LONG_TERM)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose short-term or long-term");
  if(page<0||page>10000||size<1||size>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Page must be 0–10000 and size must be 1–100");
  boolean longBrowse=stayType==Property.StayType.LONG_TERM&&startDate==null;
  StringBuilder sql=new StringBuilder(longBrowse?"""
   select p.id, availability.next_date from properties p
   cross join lateral (
    select min(c.day) as next_date from (
     select greatest(p.available_from,(now() at time zone 'Asia/Kolkata')::date) as day
     union select a.end_date + 1 from agreements a where a.property_id=p.id and a.status='ACTIVE' and a.end_date is not null
     union select b.end_date + 1 from calendar_blocks b where b.property_id=p.id and b.cancelled_at is null and (b.kind='BLOCK' or b.expires_at>now())
     union select s.check_out + 1 from short_stay_bookings s where s.property_id=p.id and (s.status='CONFIRMED' or (s.status='HELD' and s.hold_expires_at>now()))
    ) c where p.available_from is not null and c.day>=greatest(p.available_from,(now() at time zone 'Asia/Kolkata')::date)
     and (p.available_until is null or c.day<=p.available_until)
     and not exists (select 1 from agreements a where a.property_id=p.id and a.status='ACTIVE' and a.start_date<=c.day and (a.end_date is null or a.end_date>=c.day))
     and not exists (select 1 from calendar_blocks b where b.property_id=p.id and b.cancelled_at is null and (b.kind='BLOCK' or b.expires_at>now()) and b.start_date<=c.day and b.end_date>=c.day)
     and not exists (select 1 from short_stay_bookings s where s.property_id=p.id and (s.status='CONFIRMED' or (s.status='HELD' and s.hold_expires_at>now())) and s.check_in<=c.day and s.check_out>=c.day)
   ) availability where p.status='ACTIVE' and p.moderation_status='APPROVED' and availability.next_date is not null
   """:"select p.id from properties p where p.status='ACTIVE' and p.moderation_status='APPROVED'");List<Object> args=new ArrayList<>();
  in.rentmove.api.service.ListingFilters.Point point=filters.point(near,lat,lng,radiusKm);
  in.rentmove.api.service.ListingFilters.apply(sql,args,new in.rentmove.api.service.ListingFilters.Criteria(city,category,type,maxPrice,stayType,near,radiusKm),point);
  if(startDate!=null)sql.append(" and p.category='RENT'");
  if(startDate!=null){
   sql.append(" and p.available_from<=? and p.available_until>=? and not exists (select 1 from agreements a where a.property_id=p.id and a.status='ACTIVE' and a.start_date<=? and (a.end_date is null or a.end_date>=?)) and not exists (select 1 from calendar_blocks b where b.property_id=p.id and b.cancelled_at is null and (b.kind='BLOCK' or b.expires_at>now()) and b.start_date<=? and b.end_date>=?) and not exists (select 1 from short_stay_bookings s where s.property_id=p.id and (s.status='CONFIRMED' or (s.status='HELD' and s.hold_expires_at>now())) and s.check_in<=? and s.check_out>=?)");
   args.add(startDate);args.add(endDate);args.add(endDate);args.add(startDate);args.add(endDate);args.add(startDate);args.add(endDate);args.add(startDate);
  }
  // Near a place: closest first. Otherwise Premium hosts, then listing quality, then newest.
  sql.append(" order by ");
  if(point!=null)sql.append(in.rentmove.api.service.ListingFilters.distance(args,point)).append(",");
  sql.append(" (select count(*) from subscriptions s where s.owner_id=p.owner_id and s.plan='PREMIUM' and s.status='ACTIVE' and (s.expires_at is null or s.expires_at>now())) desc, listing_quality_score(p.id) desc, p.created_at desc, p.id desc limit ? offset ?");args.add(size+1);args.add((long)page*size);
  Map<Long,LocalDate> availableDates=new java.util.HashMap<>();
  List<Long> ids=jdbc.query(sql.toString(),(rs,n)->{long id=rs.getLong("id");if(longBrowse)availableDates.put(id,rs.getObject("next_date",LocalDate.class));return id;},args.toArray());boolean hasMore=ids.size()>size;
  if(hasMore)ids=ids.subList(0,size);
  Map<Long,Property> found=props.findAllById(ids).stream().collect(Collectors.toMap(p->p.id,p->p));
  Map<Long,Double> distances=new java.util.HashMap<>();
  if(point!=null&&!ids.isEmpty()){
   List<Object> dargs=new ArrayList<>();String d=in.rentmove.api.service.ListingFilters.distance(dargs,point);dargs.add(ids.toArray(Long[]::new));
   jdbc.query("select p.id, "+d+" / 1000.0 from properties p where p.id = any(?)",rs->{distances.put(rs.getLong(1),Math.round(rs.getDouble(2)*10)/10.0);},dargs.toArray());
  }
  List<Listing> result=ids.stream().filter(found::containsKey).map(id->dto(found.get(id),availableDates.get(id),distances.get(id))).toList();
  return ResponseEntity.ok().header("X-Has-More",Boolean.toString(hasMore)).body(result);
 }
 private void availability(Property p,Create r){
  if(r.availableFrom()!=null&&r.availableUntil()!=null&&r.availableUntil().isBefore(r.availableFrom()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Available until must be on or after available from");
  p.stayType=r.stayType()==null?Property.StayType.UNSPECIFIED:r.stayType();p.availableFrom=r.availableFrom();p.availableUntil=r.availableUntil();
  p.securityDeposit=r.securityDeposit();p.rentalConditions=r.rentalConditions()==null?null:r.rentalConditions().trim();
  p.nightlyRate=r.nightlyRate();
  // A pin needs both coordinates; without one the database places the listing at its locality or city.
  if((r.latitude()==null)!=(r.longitude()==null))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Give both latitude and longitude, or neither");
  p.latitude=r.latitude();p.longitude=r.longitude();p.locationPinned=r.latitude()!=null;
 }
 @GetMapping("/{id}") public Listing get(@PathVariable Long id){Property p=props.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));if(p.status!=Property.Status.ACTIVE)throw new ResponseStatusException(HttpStatus.NOT_FOUND);if("FLAGGED".equals(jdbc.queryForObject("select moderation_status from properties where id=?",String.class,id)))throw new ResponseStatusException(HttpStatus.NOT_FOUND);return dto(p);}
 @GetMapping("/mine") public List<Listing> mine(Authentication a){return props.findByOwnerIdOrderByIdDesc(current(a).id).stream().map(this::dto).toList();}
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
