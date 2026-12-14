package in.rentmove.api.service;

import in.rentmove.api.model.*;
import in.rentmove.api.repo.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Optional demo dataset for local development and product walkthroughs.
 * Run with DEMO_DATA=true (or app.demo-data=true). Seeding is skipped when the demo owner already exists.
 *
 * Demo accounts (password: password123):
 *   demo.owner@rentmove.local   OWNER
 *   demo.tenant@rentmove.local  USER
 *   demo.tenant2@rentmove.local USER
 */
@Component
@ConditionalOnProperty(name="app.demo-data",havingValue="true")
@Transactional
public class DemoDataSeeder implements ApplicationRunner {
 private static final Logger log=LoggerFactory.getLogger(DemoDataSeeder.class);
 public static final String OWNER_EMAIL="demo.owner@rentmove.local";
 public static final String TENANT_EMAIL="demo.tenant@rentmove.local";
 public static final String TENANT2_EMAIL="demo.tenant2@rentmove.local";
 private static final String PASSWORD="password123";

 private final UserRepository users;
 private final PropertyRepository properties;
 private final EnquiryRepository enquiries;
 private final PasswordEncoder passwords;
 private final AgreementService agreements;
 private final BillingService billing;
 private final SubscriptionService subscriptions;
 private final DepositService deposits;
 private final InspectionService inspections;
 private final MaintenanceService maintenance;

 public DemoDataSeeder(UserRepository users,PropertyRepository properties,EnquiryRepository enquiries,PasswordEncoder passwords,
                       AgreementService agreements,BillingService billing,SubscriptionService subscriptions,
                       DepositService deposits,InspectionService inspections,MaintenanceService maintenance){
  this.users=users;this.properties=properties;this.enquiries=enquiries;this.passwords=passwords;
  this.agreements=agreements;this.billing=billing;this.subscriptions=subscriptions;
  this.deposits=deposits;this.inspections=inspections;this.maintenance=maintenance;
 }

 @Override public void run(ApplicationArguments args){
  if(users.existsByEmail(OWNER_EMAIL)){
   log.info("Demo data already present — skipping seed");
   return;
  }

  AppUser owner=user("Meera Nair",OWNER_EMAIL,AppUser.Role.OWNER);
  AppUser tenant=user("Arun Menon",TENANT_EMAIL,AppUser.Role.USER);
  AppUser tenant2=user("Divya Pillai",TENANT2_EMAIL,AppUser.Role.USER);

  Property kochi=property(owner,"Marine Drive 2BHK with backwater view",
    "Bright two-bedroom apartment a short walk from Marine Drive. Covered parking, lift, power backup and a balcony facing the backwaters.",
    "Kochi","Marine Drive",Property.Category.RENT,Property.PropertyType.APARTMENT,new BigDecimal("22000"),new BigDecimal("1150"),
    "https://picsum.photos/seed/rentmove-kochi-1/1200/800",
    "https://picsum.photos/seed/rentmove-kochi-2/1200/800",
    "https://picsum.photos/seed/rentmove-kochi-3/1200/800");

  Property fortKochi=property(owner,"Heritage house near Fort Kochi beach",
    "Restored Kerala-style house with courtyard, three bedrooms and a large veranda. Five minutes from the beach and cafés.",
    "Kochi","Fort Kochi",Property.Category.RENT,Property.PropertyType.HOUSE,new BigDecimal("35000"),new BigDecimal("1800"),
    "https://picsum.photos/seed/rentmove-fortkochi-1/1200/800",
    "https://picsum.photos/seed/rentmove-fortkochi-2/1200/800");

  Property alleppey=property(owner,"Backwater cottage with private jetty",
    "Two-bedroom cottage on the Punnamada backwaters. Private jetty, canoe, outdoor dining deck and caretaker included.",
    "Alappuzha","Punnamada",Property.Category.RENT,Property.PropertyType.HOUSE,new BigDecimal("28000"),new BigDecimal("950"),
    "https://picsum.photos/seed/rentmove-alleppey-1/1200/800",
    "https://picsum.photos/seed/rentmove-alleppey-2/1200/800");

  Property munnar=property(owner,"Tea estate cottage in Munnar",
    "Cosy one-bedroom cottage inside a working tea estate. Morning valley views, fireplace and breakfast on request.",
    "Munnar","Chithirapuram",Property.Category.RENT,Property.PropertyType.HOUSE,new BigDecimal("18000"),new BigDecimal("700"),
    "https://picsum.photos/seed/rentmove-munnar-1/1200/800",
    "https://picsum.photos/seed/rentmove-munnar-2/1200/800");

  Property trivandrumPlot=property(owner,"Residential plot in Kazhakkoottam",
    "Clear-title 11-cent residential plot near Technopark, with road frontage, water connection and electricity nearby.",
    "Thiruvananthapuram","Kazhakkoottam",Property.Category.SALE,Property.PropertyType.PLOT,new BigDecimal("4500000"),new BigDecimal("4800"),
    "https://picsum.photos/seed/rentmove-plot-1/1200/800");

  Property kochiRoom=property(owner,"Furnished room for working professionals",
    "Single furnished room with attached bath in a quiet Panampilly Nagar home. Wi-Fi, housekeeping and kitchen access included.",
    "Kochi","Panampilly Nagar",Property.Category.RENT,Property.PropertyType.ROOM,new BigDecimal("9500"),new BigDecimal("350"),
    "https://picsum.photos/seed/rentmove-room-1/1200/800");

  LocalDate today=LocalDate.now();

  // Long-term tenancy with a payment history and an outstanding balance.
  AgreementService.View longTerm=agreements.create(owner,new AgreementService.CreateRequest(
    kochi.id,TENANT_EMAIL,new BigDecimal("22000"),new BigDecimal("44000"),5,
    today.minusMonths(2).withDayOfMonth(1),today.minusMonths(2).withDayOfMonth(1).plusMonths(11).minusDays(1),Agreement.TermType.LONG_TERM,
    "11-month tenancy. Rent due on the 5th. Water and electricity billed separately."));
  agreements.send(longTerm.id(),owner);
  agreements.activateDemo(longTerm.id(),tenant);

  List<BillingService.InvoiceView> rent=billing.listInvoices(tenant).stream()
    .filter(i->i.agreementId().equals(longTerm.id())).toList();
  if(rent.size()>=2){
   BillingService.InvoiceView oldest=rent.get(rent.size()-1);
   billing.payInvoice(oldest.id(),tenant,new BillingService.PayRequest(null,Payment.Method.UPI,"DEMO-RENT-001","Demo UPI rent payment"));
   BillingService.InvoiceView next=rent.get(rent.size()-2);
   billing.payInvoice(next.id(),tenant,new BillingService.PayRequest(
     next.amount().multiply(new BigDecimal("0.60")).setScale(2,java.math.RoundingMode.HALF_UP),
     Payment.Method.UPI,"DEMO-RENT-002","Partial rent payment"));
  }

  BillingService.BillView electricity=billing.createBill(owner,new BillingService.NewBill(
    longTerm.id(),UtilityBill.BillType.ELECTRICITY,"KSEB","KSEB-DEMO-2401",
    today.minusMonths(1).withDayOfMonth(1),today.minusDays(4),today.minusDays(2),
    new BigDecimal("1850"),"Meter reading 4821 to 4967 units."));
  billing.payBill(electricity.id(),tenant,new BillingService.PayRequest(null,Payment.Method.UPI,"DEMO-BILL-001","Electricity paid by tenant"));

  billing.createBill(owner,new BillingService.NewBill(
    longTerm.id(),UtilityBill.BillType.WATER,"Kerala Water Authority","KWA-DEMO-1180",
    today.minusMonths(1).withDayOfMonth(1),today.minusDays(2),today.plusDays(7),
    new BigDecimal("640"),"Common water charge for the month."));

  agreements.enableMandate(longTerm.id(),tenant,new AgreementService.MandateRequest(
    DebitMandate.Method.UPI_AUTOPAY,new BigDecimal("30000")));

  // Deposit received at the start, and a move-in inspection the owner submitted for the tenant to check.
  deposits.recordReceipt(longTerm.id(),owner,new DepositService.Receipt(new BigDecimal("44000"),
    today.minusMonths(2).withDayOfMonth(1),Payment.Method.BANK_TRANSFER,"DEMO-DEP-001"));
  InspectionService.View moveIn=inspections.create(owner,new InspectionService.Create(longTerm.id(),Inspection.Kind.MOVE_IN,
    today.minusMonths(2).withDayOfMonth(1)));
  java.util.List<InspectionService.ItemInput> rows=new java.util.ArrayList<>();
  for(InspectionService.ItemView it:moveIn.items()){
   boolean scuffed=it.area().equals("Bedroom")&&it.item().equals("Walls and paint");
   rows.add(new InspectionService.ItemInput(it.area(),it.item(),scuffed?InspectionItem.Condition.FAIR:InspectionItem.Condition.GOOD,
     scuffed?"Small scuff near the window, existing before move-in.":null,java.util.List.of()));
  }
  inspections.save(moveIn.id(),owner,new InspectionService.Save(null,"Electricity 4821 units, water 1203 kL",
    "Keys handed over: 2 main door, 1 bedroom.",rows));
  inspections.submit(moveIn.id(),owner);

  // A monsoon leak the tenant raised, which the owner has started on.
  MaintenanceService.View leak=maintenance.create(tenant,new MaintenanceService.NewRequest(longTerm.id(),
    "Water seeping through the bedroom wall",
    "Since the heavy rain this week there is a damp patch spreading below the bedroom window, and water drips in the evening.",
    MaintenanceRequest.Category.LEAK_DAMP,MaintenanceRequest.Priority.HIGH,java.util.List.of()));
  maintenance.change(leak.id(),owner,new MaintenanceService.Change(MaintenanceRequest.Status.IN_PROGRESS,
    "Thanks for flagging it. A waterproofing contractor will check the outer wall.",
    "Joseph Waterproofing","+91 98470 12345",today.plusDays(2),null,null));

  // Short-term stay with a pro-rated first invoice and a settled commission.
  AgreementService.View shortTerm=agreements.create(owner,new AgreementService.CreateRequest(
    fortKochi.id,TENANT2_EMAIL,new BigDecimal("35000"),new BigDecimal("20000"),10,
    today.minusDays(20),today.plusDays(10),Agreement.TermType.SHORT_TERM,
    "Short stay for a family visiting from Bengaluru. Deposit refundable after checkout."));
  agreements.send(shortTerm.id(),owner);
  agreements.accept(shortTerm.id(),tenant2);

  List<BillingService.InvoiceView> shortRent=billing.listInvoices(tenant2).stream()
    .filter(i->i.agreementId().equals(shortTerm.id())).toList();
  if(!shortRent.isEmpty()){
   billing.payInvoice(shortRent.get(shortRent.size()-1).id(),tenant2,
     new BillingService.PayRequest(null,Payment.Method.CARD,"DEMO-SHORT-001","Short-stay rent paid by card"));
  }
  agreements.settleCommission(shortTerm.id(),owner);

  // A live enquiry for the owner inbox.
  Enquiry enquiry=new Enquiry();
  enquiry.property=munnar;enquiry.sender=tenant;
  enquiry.message="Hi Meera, is the Munnar cottage available for the first week of next month? We are two adults and would like to bring a small dog.";
  enquiries.save(enquiry);

  subscriptions.subscribe(owner,new SubscriptionService.SubscribeRequest("PREMIUM"));

  log.info("Demo data ready. Login with {} / {} or {} / {} (password: {})",
    OWNER_EMAIL,PASSWORD,TENANT_EMAIL,PASSWORD,PASSWORD);
  log.info("Properties: {}, active agreements: 2, premium owner enabled",properties.findByOwnerIdOrderByIdDesc(owner.id).size());
 }

 private AppUser user(String name,String email,AppUser.Role role){
  AppUser u=new AppUser();u.name=name;u.email=email;u.passwordHash=passwords.encode(PASSWORD);u.role=role;
  return users.saveAndFlush(u);
 }

 private Property property(AppUser owner,String title,String description,String city,String locality,Property.Category category,
                           Property.PropertyType type,BigDecimal price,BigDecimal area,String... images){
  Property p=new Property();p.owner=owner;p.title=title;p.description=description;p.city=city;p.locality=locality;
  p.state="Kerala";p.category=category;p.propertyType=type;p.price=price;p.areaSqft=area;
  if(category==Property.Category.RENT){
   p.stayType=title.contains("cottage")||title.contains("Heritage")?Property.StayType.SHORT_TERM:Property.StayType.LONG_TERM;
   if(p.stayType==Property.StayType.SHORT_TERM)p.nightlyRate=new BigDecimal("1800.00");
   p.availableFrom=LocalDate.now().minusMonths(3);p.availableUntil=LocalDate.now().plusYears(1);
   p.securityDeposit=price.multiply(new BigDecimal("2"));
   p.rentalConditions="Please discuss pets and occupancy with the owner. Utilities are billed separately.";
  }
  p.imageUrl=images.length==0?null:images[0];
  for(int i=0;i<images.length;i++){PropertyImage img=new PropertyImage();img.property=p;img.url=images[i];img.sortOrder=i;p.images.add(img);}
  return properties.saveAndFlush(p);
 }
}
