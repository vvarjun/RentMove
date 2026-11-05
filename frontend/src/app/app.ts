import { Component, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient, HttpInterceptorFn } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { Router, RouterLink, RouterLinkActive, RouterOutlet, ActivatedRoute, Routes } from '@angular/router';
import { RentalsComponent, InvoicesComponent, BillsComponent, PaymentsComponent, PremiumComponent, Agreement, Invoice, Bill } from './rental';
export interface Listing { id:number;title:string;description:string;city:string;locality:string;state:string;category:string;propertyType:string;price:number;areaSqft:number;imageUrl:string;images:string[];status:string;ownerName:string;stayType:string;availableFrom:string|null;availableUntil:string|null; }
export const authInterceptor:HttpInterceptorFn=(req,next)=>{const t=localStorage.getItem('rentmove_token');return next(t?req.clone({setHeaders:{Authorization:`Bearer ${t}`}}):req)};
const api='/api';
@Component({selector:'app-root',standalone:true,imports:[RouterLink,RouterLinkActive,RouterOutlet,CommonModule],template:`
<header class="site-header"><div class="header-inner"><a class="logo" [routerLink]="role?'/dashboard':'/'" aria-label="RentMove home"><span class="logo-mark">r<span>m</span></span><span>rent<span>move</span></span></a>
<nav aria-label="Main navigation"><ng-container *ngIf="role; else guestNav">
<a routerLink="/dashboard" routerLinkActive="nav-active">Home</a><a routerLink="/" [routerLinkActiveOptions]="{exact:true}" routerLinkActive="nav-active">Explore</a><a routerLink="/rentals" routerLinkActive="nav-active">Agreements</a><a routerLink="/invoices" routerLinkActive="nav-active">Rent & bills</a><a routerLink="/messages" routerLinkActive="nav-active">Messages</a><a *ngIf="role==='OWNER'" routerLink="/premium" routerLinkActive="nav-active">Premium</a><button class="nav-logout" (click)="logout()">Log out</button>
</ng-container><ng-template #guestNav><a routerLink="/" [routerLinkActiveOptions]="{exact:true}" routerLinkActive="nav-active">Explore</a><a class="nav-signin" routerLink="/login">Log in / Sign up</a></ng-template></nav></div></header>
<router-outlet></router-outlet><footer><div class="footer-inner"><strong>rent<span>move</span></strong><span>Thoughtful rentals, made simpler. Built for Kerala.</span></div></footer>`})
export class AppComponent {role=localStorage.getItem('rentmove_role')||'';logout(){localStorage.removeItem('rentmove_token');localStorage.removeItem('rentmove_role');location.href='/';}}
@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`<section class="hero"><div class="wrap"><p class="eyebrow">SHORT STAYS · LONG-TERM RENTALS · KERALA FIRST</p><h1>Find your next <em>place.</em></h1><p>Clear agreements, rent invoices, utility bills and a payment trail — without the runaround.</p><div class="search"><input placeholder="City e.g. Kochi" [(ngModel)]="city"><select [(ngModel)]="category"><option value="">Rent or buy</option><option>RENT</option><option>SALE</option></select><select [(ngModel)]="type" aria-label="Property type"><option value="">All property types</option><option>APARTMENT</option><option>HOUSE</option><option>ROOM</option><option>PLOT</option></select><select [(ngModel)]="stayType" aria-label="Stay type"><option value="">Any stay length</option><option value="SHORT_TERM">Short-term stay</option><option value="LONG_TERM">Long-term stay</option></select><label class="search-date">From<input type="date" [(ngModel)]="startDate" aria-label="Available from"></label><label class="search-date">Through<input type="date" [(ngModel)]="endDate" aria-label="Available through"></label><button (click)="load()">Search</button></div></div></section><main class="wrap"><div class="section-head"><h2>Explore properties</h2><span>{{items.length}} listings</span></div><p *ngIf="error" class="error">{{error}}</p><div class="grid"><a class="card" *ngFor="let p of items" [routerLink]="['/property',p.id]"><div class="photo" [style.backgroundImage]="p.imageUrl?'url('+p.imageUrl+')':''"><span class="badge">{{p.category==='RENT'?'For rent':'For sale'}}</span></div><div class="card-body"><h3>{{p.title}}</h3><p>📍 {{p.locality ? p.locality+', ':''}}{{p.city}}</p><strong>₹{{p.price | number:'1.0-0'}} <small>{{p.category==='RENT'?'/ month':''}}</small></strong><p>{{p.propertyType}} · {{p.areaSqft || '—'}} sq ft</p></div></a></div><p class="muted search-hint">Date search checks owner availability, confirmed agreements, calendar blocks and unexpired holds. Dates are inclusive; confirm terms with the owner before booking.</p><p *ngIf="!items.length&&!error">No matching listings. Try changing your filters or dates.</p></main>`})
export class HomeComponent {http=inject(HttpClient);items:Listing[]=[];city='';category='';type='';stayType='';startDate='';endDate='';error='';constructor(){this.load()}load(){const q=new URLSearchParams();if(this.city)q.set('city',this.city);if(this.category)q.set('category',this.category);if(this.type)q.set('type',this.type);if((this.startDate&&!this.endDate)||(!this.startDate&&this.endDate)||this.startDate&&this.endDate&&this.startDate>this.endDate){this.error='Enter a valid start and end date.';return;}if(this.stayType)q.set('stayType',this.stayType);if(this.startDate){q.set('startDate',this.startDate);q.set('endDate',this.endDate)}this.http.get<Listing[]>(`${api}/properties?${q}`).subscribe({next:x=>{this.items=x;this.error=''},error:e=>this.error=e.error?.detail||'Could not load listings. Is the backend running?'})}}
@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`<main class="wrap detail" *ngIf="p"><a routerLink="/">← All properties</a><div class="detail-photo" [style.backgroundImage]="p.imageUrl?'url('+p.imageUrl+')':''"><span class="badge" *ngIf="gallery.length">{{gallery.length}} photo{{gallery.length>1?'s':''}}</span></div><div class="thumb-row" *ngIf="gallery.length>1"><button class="thumb" *ngFor="let img of gallery" [class.active]="img===p.imageUrl" (click)="select(img)"><img [src]="img" alt="Property photo"></button></div><div class="columns"><article><span class="eyebrow">{{p.category}} · {{p.propertyType}}</span><h1>{{p.title}}</h1><p>📍 {{p.locality}}, {{p.city}}, {{p.state}}</p><p>{{p.description}}</p><p>Area: {{p.areaSqft||'Not specified'}} sq ft</p><p *ngIf="p.category==='RENT'">Stay type: {{p.stayType==='BOTH'?'Short & long term':p.stayType==='SHORT_TERM'?'Short term':p.stayType==='LONG_TERM'?'Long term':'Not specified'}}<br>Owner availability: {{p.availableFrom || 'Not specified'}} to {{p.availableUntil || 'Not specified'}}</p><p>Listed by {{p.ownerName}}</p></article><aside class="panel"><h2>₹{{p.price|number:'1.0-0'}} {{p.category==='RENT'?'/ month':''}}</h2><h3>Contact owner</h3><textarea [(ngModel)]="message" placeholder="Hi, I am interested in this property..."></textarea><button (click)="send()">Send enquiry</button><p>{{notice}}</p></aside></div></main>`})
export class DetailComponent {http=inject(HttpClient);route=inject(ActivatedRoute);p?:Listing;message='';notice='';constructor(){this.http.get<Listing>(`${api}/properties/${this.route.snapshot.paramMap.get('id')}`).subscribe(x=>this.p=x)}get gallery():string[]{return this.p?.images?.length?this.p.images:(this.p?.imageUrl?[this.p.imageUrl]:[])}select(url:string){if(this.p)this.p.imageUrl=url}send(){if(!this.p)return;this.http.post(`${api}/enquiries`,{propertyId:this.p.id,message:this.message}).subscribe({next:()=>{this.notice='Enquiry sent!';this.message=''},error:e=>this.notice=e.error?.detail||'Please log in and enter a message.'})}}
@Component({standalone:true,imports:[CommonModule,FormsModule],template:`<main class="wrap narrow"><div class="panel"><h1>{{register?'Create account':'Welcome back'}}</h1><form (ngSubmit)="submit()"><input *ngIf="register" name="name" [(ngModel)]="name" placeholder="Full name" required><input name="email" type="email" [(ngModel)]="email" placeholder="Email" required><input name="password" type="password" [(ngModel)]="password" placeholder="Password (8+ characters)" required><select *ngIf="register" name="role" [(ngModel)]="role"><option value="USER">Looking for a property</option><option value="OWNER">Property owner / agent</option></select><button>{{register?'Register':'Log in'}}</button></form><p class="error">{{error}}</p><a (click)="register=!register">{{register?'Already registered? Log in':'New here? Sign up'}}</a></div></main>`})
export class AuthComponent {http=inject(HttpClient);router=inject(Router);register=false;name='';email='';password='';role='USER';error='';submit(){const body=this.register?{name:this.name,email:this.email,password:this.password,role:this.role}:{email:this.email,password:this.password};this.http.post<{token:string;role:string}>(`${api}/auth/${this.register?'register':'login'}`,body).subscribe({next:x=>{localStorage.setItem('rentmove_token',x.token);localStorage.setItem('rentmove_role',x.role);location.href='/dashboard';},error:e=>this.error=e.error?.detail||e.error?.message||'Could not authenticate. Check your details.'})}}
interface OwnerTotals {propertyCount:number;occupiedProperties:number;activeAgreements:number;monthlyRentRoll:number;collectedThisMonth:number;rentOutstanding:number;rentOverdue:number;billsCollectedThisMonth:number;billsOutstanding:number;depositHeld:number;commissionDue:number}
interface PropertyOutlook {propertyId:number;title:string;city:string;listingStatus:string;occupied:boolean;tenantName?:string;tenantEmail?:string;monthlyRent:number;collectedThisMonth:number;rentOutstanding:number;billsOutstanding:number;nextDueDate?:string;occupancyStatus:string;upcomingStartDate?:string;upcomingRent?:number}
interface OwnerDash {premium:boolean;premiumPricePerMonth:number;commissionPercent:number;freeCommissionPercent:number;premiumCommissionPercent:number;totals:OwnerTotals;outlook:PropertyOutlook[];upsell?:string}
interface TenantTotals {activeRentals:number;monthlyRent:number;depositHeld:number;rentDue:number;rentOverdue:number;billsDue:number;billsOverdue:number;nextRentDue?:string;openInvoices:number;openBills:number}
interface TenantDash {totals:TenantTotals;agreements:Agreement[];invoices:Invoice[];bills:Bill[]}
@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`
<main class="wrap">
 <div class="section-head dashboard-heading"><div><p class="eyebrow">{{role==='OWNER'?'YOUR OWNER WORKSPACE':'YOUR RENTMOVE HOME'}}</p><h1>{{role==='OWNER'?'Your properties, at a glance.':'Everything for your rental, in one place.'}}</h1><p class="muted">{{role==='OWNER'?'Keep track of your listings, tenancies and collections.':'See what needs your attention and manage your tenancy.'}}</p></div><div class="actions" *ngIf="role==='OWNER'"><a class="btn secondary" routerLink="/rentals">Agreements</a><a class="btn" routerLink="/new">+ Add property</a></div></div>
 <p class="error">{{error}}</p>

 <ng-container *ngIf="role==='OWNER' && owner as o">
  <div class="quick-links"><a routerLink="/messages"><span>01</span><strong>Messages</strong><small>Review enquiries →</small></a><a routerLink="/rentals"><span>02</span><strong>Agreements</strong><small>Manage tenancies →</small></a><a routerLink="/invoices"><span>03</span><strong>Rent & bills</strong><small>View collections →</small></a></div>
  <div class="stat-grid">
   <div class="stat"><span>Monthly rent roll</span><strong>₹{{o.totals.monthlyRentRoll|number:'1.0-0'}}</strong><small>{{o.totals.activeAgreements}} active · {{o.totals.occupiedProperties}}/{{o.totals.propertyCount}} occupied</small></div>
   <div class="stat"><span>Collected this month</span><strong class="ok">₹{{o.totals.collectedThisMonth|number:'1.0-0'}}</strong></div>
   <div class="stat"><span>Rent outstanding</span><strong>₹{{o.totals.rentOutstanding|number:'1.0-0'}}</strong><small class="warn" *ngIf="o.totals.rentOverdue>0">₹{{o.totals.rentOverdue|number:'1.0-0'}} overdue</small></div>
   <div class="stat"><span>Utility bills due</span><strong>₹{{o.totals.billsOutstanding|number:'1.0-0'}}</strong></div>
   <div class="stat"><span>Deposits held</span><strong>₹{{o.totals.depositHeld|number:'1.0-0'}}</strong></div>
   <div class="stat"><span>Commission due</span><strong>₹{{o.totals.commissionDue|number:'1.0-0'}}</strong><small>{{o.commissionPercent}}% rate</small></div>
  </div>

  <div class="panel pad" *ngIf="o.premium">
   <h2>Property outlook <span class="chip PREMIUM">Premium</span></h2>
   <p class="muted">Occupancy and current rent reflect today. Scheduled tenancies show their start date; outstanding rent can include future invoices.</p>
   <div style="overflow:auto"><table class="data"><thead><tr><th>Property</th><th>Occupancy</th><th>Current rent</th><th>Collected this month</th><th>Rent outstanding</th><th>Bills due</th><th>Next due</th></tr></thead>
   <tbody><tr *ngFor="let row of o.outlook">
    <td><strong>{{row.title}}</strong><br><small>{{row.city}} · listing {{row.listingStatus}}</small></td>
    <td><span class="chip" [ngClass]="row.occupancyStatus==='OCCUPIED'?'ACTIVE':row.occupancyStatus==='SCHEDULED'?'PENDING':'DRAFT'">{{row.occupancyStatus==='OCCUPIED'?'Occupied':row.occupancyStatus==='SCHEDULED'?'Scheduled':'Vacant'}}</span><br><small *ngIf="row.tenantName">{{row.tenantName}}</small><br *ngIf="row.upcomingStartDate && !row.occupied"><small *ngIf="row.upcomingStartDate && !row.occupied">Starts {{row.upcomingStartDate}}</small></td>
    <td>₹{{row.monthlyRent|number:'1.0-0'}}<br><small *ngIf="row.upcomingStartDate && !row.occupied">₹{{row.upcomingRent|number:'1.0-0'}}/mo from {{row.upcomingStartDate}}</small></td>
    <td>₹{{row.collectedThisMonth|number:'1.0-0'}}</td>
    <td [ngClass]="row.rentOutstanding>0?'warn':''">₹{{row.rentOutstanding|number:'1.0-0'}}</td>
    <td [ngClass]="row.billsOutstanding>0?'warn':''">₹{{row.billsOutstanding|number:'1.0-0'}}</td>
    <td><small>{{row.nextDueDate || '—'}}</small></td>
   </tr></tbody></table></div>
   <p class="muted" *ngIf="!o.outlook.length">Add a property and activate an agreement to see its outlook.</p>
  </div>

  <div class="panel pad" *ngIf="!o.premium">
   <div class="split"><div><p class="eyebrow">PREMIUM</p><h2>See each property, not just the total.</h2><p>{{o.upsell}}</p></div><div><a class="btn" routerLink="/premium">Explore Premium · ₹{{o.premiumPricePerMonth|number:'1.0-0'}}/mo</a><p class="muted">Commission drops from {{o.freeCommissionPercent}}% to {{o.premiumCommissionPercent}}% on every signed agreement.</p></div></div>
  </div>

  <h2 style="margin-top:26px">My listings</h2>
  <p class="muted" *ngIf="!items.length">No listings yet. Add your first rental property.</p>
  <div class="grid"><div class="card" *ngFor="let p of items"><div class="card-body"><h3>{{p.title}}</h3><p>{{p.city}} · {{p.category}}</p><strong>₹{{p.price|number}}</strong><p>Status: {{p.status}}</p><div class="actions"><button (click)="toggle(p)">{{p.status==='ACTIVE'?'Close listing':'Reactivate'}}</button><a class="btn secondary" [routerLink]="['/edit',p.id]">Edit listing & photos</a><a class="btn secondary" [routerLink]="['/calendar',p.id]">Calendar</a><a class="btn secondary" routerLink="/rentals">Agreement</a></div></div></div></div>
 </ng-container>

 <ng-container *ngIf="role!=='OWNER' && tenant as t">
  <div class="attention-banner" *ngIf="pendingAgreements.length"><div><strong>{{pendingAgreements.length}} agreement invitation{{pendingAgreements.length===1?'':'s'}} awaiting your review</strong><p>Review the terms before you accept or decline.</p></div><a class="btn" routerLink="/rentals">Review agreements →</a></div>
  <div class="quick-links"><a routerLink="/rentals"><span>01</span><strong>Agreements</strong><small>Review your terms →</small></a><a routerLink="/invoices"><span>02</span><strong>Rent & bills</strong><small>See what’s due →</small></a><a routerLink="/messages"><span>03</span><strong>Messages</strong><small>View your enquiries →</small></a></div>
  <p class="muted" *ngIf="!t.totals.activeRentals">You do not have an active tenancy yet. <a routerLink="/"><strong>Explore rentals →</strong></a></p>
  <div class="stat-grid">
   <div class="stat"><span>Monthly rent</span><strong>₹{{t.totals.monthlyRent|number:'1.0-0'}}</strong><small>{{t.totals.activeRentals}} active tenancy</small></div>
   <div class="stat"><span>Rent due</span><strong>₹{{t.totals.rentDue|number:'1.0-0'}}</strong><small class="warn" *ngIf="t.totals.rentOverdue>0">₹{{t.totals.rentOverdue|number:'1.0-0'}} overdue</small></div>
   <div class="stat"><span>Bills due</span><strong>₹{{t.totals.billsDue|number:'1.0-0'}}</strong><small class="warn" *ngIf="t.totals.billsOverdue>0">₹{{t.totals.billsOverdue|number:'1.0-0'}} overdue</small></div>
   <div class="stat"><span>Next rent due</span><strong>{{t.totals.nextRentDue || '—'}}</strong></div>
   <div class="stat"><span>Deposit</span><strong>₹{{t.totals.depositHeld|number:'1.0-0'}}</strong></div>
  </div>

  <div class="split">
   <div class="panel pad">
     <div class="section-head"><h2>Confirmed agreements</h2><a class="btn secondary" routerLink="/rentals">Manage</a></div>
    <div class="list-row" *ngFor="let a of activeRentals"><div><strong>{{a.propertyTitle}}</strong><p class="muted">{{a.city}} · {{a.ownerName}}</p><small>₹{{a.rentAmount|number:'1.0-0'}}/month · {{a.startDate}} → {{a.endDate || 'open'}}</small></div><span class="chip" [ngClass]="a.status">{{a.status}}</span></div>
    <p class="muted" *ngIf="!activeRentals.length">No active agreement yet. An owner sends you an invitation; review it under Agreements.</p>
   </div>
   <div class="panel pad">
    <div class="section-head"><h2>Outstanding</h2><a class="btn secondary" routerLink="/invoices">Pay</a></div>
    <div class="list-row" *ngFor="let i of openInvoices"><div><strong>{{i.propertyTitle}}</strong><p class="muted">{{i.invoiceNumber}} · due {{i.dueDate}}</p></div><strong>₹{{i.balance|number:'1.0-0'}}</strong></div>
    <div class="list-row" *ngFor="let b of openBills"><div><strong>{{b.billType}} bill</strong><p class="muted">{{b.propertyTitle}} · due {{b.dueDate}}</p></div><strong>₹{{b.amount|number:'1.0-0'}}</strong></div>
    <p class="muted" *ngIf="!openInvoices.length && !openBills.length">Everything is settled. Nice.</p>
   </div>
  </div>
 </ng-container>
</main>`})
export class DashboardComponent {
 http=inject(HttpClient);role=localStorage.getItem('rentmove_role')||'';items:Listing[]=[];owner?:OwnerDash;tenant?:TenantDash;error='';
 constructor(){this.load();}
 load(){
  if(this.role==='OWNER'){
   this.http.get<Listing[]>(`${api}/properties/mine`).subscribe({next:x=>this.items=x,error:()=>this.error='Log in with an OWNER account.'});
   this.http.get<OwnerDash>(`${api}/dashboard/owner`).subscribe({next:x=>{this.owner=x;this.error=''},error:e=>this.error=e.error?.detail||'Could not load your dashboard.'});
  }else{
   this.http.get<TenantDash>(`${api}/dashboard/tenant`).subscribe({next:x=>{this.tenant=x;this.error=''},error:e=>this.error=e.error?.detail||'Please log in.'});
  }
 }
 get pendingAgreements():Agreement[]{return this.tenant?.agreements.filter(a=>a.status==='PENDING_TENANT')||[]}
 get activeRentals():Agreement[]{return this.tenant?.agreements.filter(a=>a.status==='ACTIVE')||[]}
 get openInvoices():Invoice[]{return this.tenant?.invoices.filter(i=>i.balance>0&&i.status!=='VOID')||[]}
 get openBills():Bill[]{return this.tenant?.bills.filter(b=>b.status==='UNPAID')||[]}
 toggle(p:Listing){this.http.patch(`${api}/properties/${p.id}/status`,{status:p.status==='ACTIVE'?'CLOSED':'ACTIVE'}).subscribe(()=>this.load())}
}
@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`<main class="wrap narrow"><a routerLink="/dashboard">← Dashboard</a><h1>{{id ? 'Edit property' : 'List a property'}}</h1><form class="panel form" (ngSubmit)="save()"><input name="title" [(ngModel)]="p.title" placeholder="Property title" required><textarea name="description" [(ngModel)]="p.description" placeholder="Description" required></textarea><input name="city" [(ngModel)]="p.city" placeholder="City" required><input name="locality" [(ngModel)]="p.locality" placeholder="Locality"><input name="state" [(ngModel)]="p.state" placeholder="State"><select name="category" [(ngModel)]="p.category"><option>RENT</option><option>SALE</option></select><select name="propertyType" [(ngModel)]="p.propertyType"><option>APARTMENT</option><option>HOUSE</option><option>ROOM</option><option>PLOT</option></select><input name="price" [(ngModel)]="p.price" type="number" min="1" placeholder="Price in INR" required><input name="areaSqft" [(ngModel)]="p.areaSqft" type="number" placeholder="Area (sq ft)">
<div *ngIf="p.category==='RENT'" class="availability-fields"><label class="field-label" for="stayType">Stay type</label><select id="stayType" name="stayType" [(ngModel)]="p.stayType"><option value="UNSPECIFIED">Not specified</option><option value="SHORT_TERM">Short-term stays</option><option value="LONG_TERM">Long-term stays</option><option value="BOTH">Short and long term</option></select><div class="form-grid"><div><label class="field-label" for="availableFrom">Available from</label><input id="availableFrom" name="availableFrom" type="date" [(ngModel)]="p.availableFrom"></div><div><label class="field-label" for="availableUntil">Available through (inclusive)</label><input id="availableUntil" name="availableUntil" type="date" [(ngModel)]="p.availableUntil"></div></div><p class="muted">Set both dates to appear in date-filtered searches. Availability is indicative and subject to agreement status.</p></div>
<label class="field-label">Property photos</label>
<div class="upload-box"><input type="file" accept="image/jpeg,image/png,image/webp,image/gif" multiple (change)="onFiles($event)" [disabled]="uploading"><p class="muted">Upload up to 10 photos (JPG, PNG, WebP or GIF, max 8 MB each). The first photo becomes the cover.</p><p *ngIf="uploading" class="notice">Uploading photos…</p><p *ngIf="uploadError" class="error">{{uploadError}}</p><div class="thumb-row" *ngIf="imageUrls.length"><div *ngFor="let img of imageUrls; let i=index"><img [src]="img" alt="Property photo" width="96" height="68" style="object-fit:cover"><div><button type="button" (click)="cover(i)" [disabled]="i===0">{{i===0 ? 'Cover' : 'Set cover'}}</button><button type="button" (click)="remove(i)">Remove</button></div></div></div></div>
<label class="field-label">Or paste an image URL</label><input name="imageUrl" [(ngModel)]="p.imageUrl" placeholder="https://... (optional if you uploaded photos)">
<button [disabled]="uploading || loading">{{id ? 'Save changes' : 'Publish listing'}}</button><p class="error">{{error}}</p></form></main>`})
export class NewPropertyComponent {
 http=inject(HttpClient);router=inject(Router);route=inject(ActivatedRoute);id=this.route.snapshot.paramMap.get('id');loading=false;error='';uploadError='';uploading=false;imageUrls:string[]=[];
 p={title:'',description:'',city:'',locality:'',state:'Kerala',category:'RENT',propertyType:'APARTMENT',price:0,areaSqft:0,imageUrl:'',stayType:'UNSPECIFIED',availableFrom:'',availableUntil:''};
 constructor(){if(this.id){this.loading=true;this.http.get<Listing>(`${api}/properties/mine/${this.id}`).subscribe({next:x=>{this.p={title:x.title,description:x.description,city:x.city,locality:x.locality||'',state:x.state,category:x.category,propertyType:x.propertyType,price:x.price,areaSqft:x.areaSqft,imageUrl:'',stayType:x.stayType||'UNSPECIFIED',availableFrom:x.availableFrom||'',availableUntil:x.availableUntil||''};this.imageUrls=x.images?.length?[...x.images]:(x.imageUrl?[x.imageUrl]:[]);this.loading=false},error:e=>{this.error=e.error?.detail||'Could not load listing.';this.loading=false}})}}
 cover(index:number){const [img]=this.imageUrls.splice(index,1);this.imageUrls.unshift(img)}
 async onFiles(event:Event){
  const input=event.target as HTMLInputElement;const files=Array.from(input.files||[]);input.value='';
  if(!files.length)return;
  if(files.length+this.imageUrls.length>10){this.uploadError='A property can have at most 10 photos.';return;}
  this.uploading=true;this.uploadError='';
  try{for(const file of files){const form=new FormData();form.append('file',file);const r=await firstValueFrom(this.http.post<{url:string}>(`${api}/uploads/images`,form));this.imageUrls.push(r.url);}}
  catch(e:any){this.uploadError=e.error?.detail||'Could not upload that photo.';}
  finally{this.uploading=false;}
 }
 remove(index:number){this.imageUrls.splice(index,1);}
 save(){
  if(this.uploading){this.error='Please wait for the photo uploads to finish.';return;}
  const urls=[...this.imageUrls];if(this.p.imageUrl.trim())urls.push(this.p.imageUrl.trim());if(urls.length>10){this.error='A property can have at most 10 photos.';return;}
  const body={...this.p,imageUrls:urls,availableFrom:this.p.category==='RENT'?(this.p.availableFrom||null):null,availableUntil:this.p.category==='RENT'?(this.p.availableUntil||null):null,stayType:this.p.category==='RENT'?this.p.stayType:'UNSPECIFIED'};
  (this.id?this.http.put(`${api}/properties/${this.id}`,body):this.http.post(`${api}/properties`,body)).subscribe({
   next:()=>this.router.navigateByUrl('/dashboard'),
   error:e=>this.error=e.error?.detail||'Could not publish. Log in as OWNER and check required fields.'
  });
 }
}
interface CalendarEntry {id:number;kind:string;agreementId:number|null;startDate:string;endDate:string|null;expiresAt:string|null;status:string}
@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`
<main class="wrap narrow"><a routerLink="/dashboard">← Home</a><div class="page-intro"><p class="eyebrow">OWNER CALENDAR</p><h1>{{property?.title || 'Property calendar'}}</h1><p class="muted">Manage blocked dates and temporary holds. All start and end dates are inclusive.</p></div><p class="error" *ngIf="error" role="alert">{{error}}</p><p class="notice" *ngIf="notice">{{notice}}</p>
<div class="split"><section class="panel pad"><h2>Block dates</h2><p class="muted">Use for maintenance, personal use or other unavailable dates.</p><form class="form" (ngSubmit)="block()"><label for="blockStart">From</label><input id="blockStart" name="blockStart" type="date" [(ngModel)]="start" required><label for="blockEnd">Through (inclusive)</label><input id="blockEnd" name="blockEnd" type="date" [(ngModel)]="end" required><button [disabled]="busy">Block dates</button></form></section>
<section class="panel pad"><h2>Hold dates for an agreement</h2><p class="muted">Temporarily reserve the dates of a draft or pending agreement. A hold requires an end date and expires automatically.</p><form class="form" (ngSubmit)="hold()"><label for="agreement">Agreement</label><select id="agreement" name="agreement" [(ngModel)]="agreementId" required><option [ngValue]="null">Choose an agreement</option><option *ngFor="let a of holdable" [ngValue]="a.id">{{a.tenantName}} · {{a.startDate}} – {{a.endDate}} · {{a.status}}</option></select><label for="hours">Hold for (hours; 1–168)</label><input id="hours" name="hours" type="number" min="1" max="168" [(ngModel)]="hours" required><button [disabled]="busy || !agreementId">Create hold</button></form><p class="muted" *ngIf="!holdable.length">Create a dated draft agreement first.</p></section></div>
<section class="panel pad calendar-entries"><h2>Calendar entries</h2><p class="muted">Confirmed agreements and owner blocks are shown alongside holds, including expired and cancelled entries.</p><div class="list-row" *ngFor="let e of entries"><div><strong>{{e.kind==='AGREEMENT'?'Confirmed agreement':e.kind==='BLOCK'?'Owner block':'Temporary hold'}}</strong> <span class="chip" [ngClass]="e.status">{{e.status}}</span><p>{{e.startDate}} → {{e.endDate || 'Open-ended'}} <span *ngIf="e.agreementId">· Agreement #{{e.agreementId}}</span></p><small *ngIf="e.expiresAt">Expires {{e.expiresAt|date:'medium'}}</small></div><button *ngIf="e.kind!=='AGREEMENT' && e.status==='ACTIVE'" class="secondary" (click)="cancel(e)" [disabled]="busy">Remove</button></div><p class="muted" *ngIf="!entries.length">No entries for this property.</p></section></main>`})
export class CalendarComponent {
 http=inject(HttpClient);route=inject(ActivatedRoute);id=this.route.snapshot.paramMap.get('id');property?:Listing;entries:CalendarEntry[]=[];agreements:Agreement[]=[];start='';end='';agreementId:number|null=null;hours=24;busy=false;error='';notice='';
 constructor(){this.load()}
 get holdable(){return this.agreements.filter(a=>a.propertyId===Number(this.id)&&(a.status==='DRAFT'||a.status==='PENDING_TENANT')&&a.endDate)}
 load(){this.http.get<Listing>(`${api}/properties/mine/${this.id}`).subscribe({next:p=>this.property=p,error:e=>this.error=e.error?.detail||'Unable to load property.'});this.http.get<CalendarEntry[]>(`${api}/properties/${this.id}/calendar`).subscribe({next:x=>this.entries=x,error:e=>this.error=e.error?.detail||'Unable to load calendar.'});this.http.get<Agreement[]>(`${api}/agreements`).subscribe({next:x=>this.agreements=x,error:e=>this.error=e.error?.detail||'Unable to load agreements.'})}
 block(){if(!this.start||!this.end||this.end<this.start){this.error='Choose a valid start and end date.';return}this.action(`${api}/properties/${this.id}/calendar/blocks`,{startDate:this.start,endDate:this.end},'Dates blocked.')}
 hold(){if(!this.agreementId||this.hours<1||this.hours>168){this.error='Choose an agreement and a hold length from 1 to 168 hours.';return}this.action(`${api}/properties/${this.id}/calendar/holds`,{agreementId:this.agreementId,hours:this.hours},'Temporary hold created.')}
 action(url:string,body:object,notice:string){this.busy=true;this.http.post(url,body).subscribe({next:()=>{this.busy=false;this.error='';this.notice=notice;this.load()},error:e=>{this.busy=false;this.error=e.error?.detail||'Could not update calendar.'}})}
 cancel(e:CalendarEntry){this.busy=true;this.http.delete(`${api}/properties/${this.id}/calendar/blocks/${e.id}`).subscribe({next:()=>{this.busy=false;this.error='';this.notice='Calendar entry removed.';this.load()},error:err=>{this.busy=false;this.error=err.error?.detail||'Could not remove calendar entry.'}})}
}
interface Enquiry {id:number;propertyId:number;propertyTitle:string;propertyCategory:string;propertyStatus:string;senderName:string;senderEmail:string;message:string;createdAt:string}
interface ConversationMessage {id:number;senderName:string;body:string;createdAt:string;mine:boolean}
@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`
<main class="wrap messages-page"><div class="page-intro"><p class="eyebrow">YOUR CONVERSATIONS</p><h1>Messages</h1><p class="muted">Discuss availability and terms before preparing an agreement.</p></div>
<p class="error" *ngIf="error" role="alert">{{error}}</p>
<div class="message-layout panel"><aside class="conversation-list" aria-label="Conversations"><h2>{{role==='OWNER'?'Received enquiries':'Sent enquiries'}}</h2><p class="muted" *ngIf="!items.length">No enquiries yet. {{role==='OWNER'?'New enquiries will appear here.':'Explore a listing and send an enquiry to get started.'}}</p>
<button type="button" class="conversation-item" *ngFor="let e of items" [class.selected]="selected?.id===e.id" (click)="select(e)" [attr.aria-pressed]="selected?.id===e.id"><strong>{{e.propertyTitle}}</strong><small>{{role==='OWNER'?e.senderName:'Your enquiry'}} · {{e.createdAt|date:'mediumDate'}}</small><span>{{e.message}}</span></button></aside>
<section class="conversation" *ngIf="selected as e; else chooseConversation"><div class="conversation-header"><div><p class="eyebrow">PROPERTY ENQUIRY</p><h2>{{e.propertyTitle}}</h2><p class="muted">{{role==='OWNER'?'Conversation with '+e.senderName:'Conversation with the property owner'}}</p></div><div class="actions"><button type="button" class="secondary" (click)="refresh()" [disabled]="loading">Refresh</button><a *ngIf="role==='OWNER' && e.propertyCategory==='RENT' && e.propertyStatus==='ACTIVE'" class="btn" routerLink="/rentals" [queryParams]="{enquiryId:e.id}">Prepare agreement</a></div></div>
<p class="muted" *ngIf="role==='OWNER' && (e.propertyCategory!=='RENT' || e.propertyStatus!=='ACTIVE')">Agreements require an active rental listing.</p>
<div class="message-history" aria-live="polite"><div class="message-bubble" [class.mine]="role!=='OWNER'"><small>{{e.senderName}} · {{e.createdAt|date:'medium'}}</small><p>{{e.message}}</p></div><div class="message-bubble" *ngFor="let m of messages" [class.mine]="m.mine"><small>{{m.mine?'You':m.senderName}} · {{m.createdAt|date:'medium'}}</small><p>{{m.body}}</p></div><p *ngIf="loading" class="muted">Loading conversation…</p></div>
<form class="message-compose" (ngSubmit)="send()"><label for="reply">Your message</label><textarea id="reply" name="reply" [(ngModel)]="reply" maxlength="2000" placeholder="Ask about rent, deposit, dates or other terms…" required></textarea><div class="compose-actions"><small class="muted">Messages do not change agreement terms or create a binding agreement.</small><button type="submit" [disabled]="sending || !reply.trim()">{{sending?'Sending…':'Send message'}}</button></div></form></section>
<ng-template #chooseConversation><section class="conversation empty-conversation"><h2>Choose a conversation</h2><p class="muted">Select an enquiry to read and discuss the details.</p></section></ng-template></div></main>`})
export class EnquiriesComponent {
 http=inject(HttpClient);role=localStorage.getItem('rentmove_role');items:Enquiry[]=[];selected?:Enquiry;messages:ConversationMessage[]=[];reply='';error='';loading=false;sending=false;
 constructor(){this.http.get<Enquiry[]>(`${api}/enquiries/${this.role==='OWNER'?'received':'sent'}`).subscribe({next:x=>this.items=x,error:e=>this.error=e.error?.detail||'Please log in.'})}
 select(e:Enquiry){this.selected=e;this.messages=[];this.reply='';this.error='';this.refresh()}
 refresh(){if(!this.selected)return;const id=this.selected.id;this.loading=true;this.http.get<ConversationMessage[]>(`${api}/enquiries/${id}/messages`).subscribe({next:x=>{if(this.selected?.id===id){this.messages=x;this.loading=false}},error:e=>{if(this.selected?.id===id){this.error=e.error?.detail||'Could not load messages.';this.loading=false}}})}
 send(){if(!this.selected||!this.reply.trim()||this.sending)return;const id=this.selected.id;const body=this.reply.trim();this.sending=true;this.error='';this.http.post<ConversationMessage>(`${api}/enquiries/${id}/messages`,{body}).subscribe({next:()=>{this.sending=false;if(this.selected?.id===id){this.reply='';this.refresh()}},error:e=>{this.sending=false;this.error=e.error?.detail||'Could not send your message.'}})}
}
export const routes:Routes=[{path:'',component:HomeComponent},{path:'property/:id',component:DetailComponent},{path:'login',component:AuthComponent},{path:'dashboard',component:DashboardComponent},{path:'new',component:NewPropertyComponent},{path:'edit/:id',component:NewPropertyComponent},{path:'calendar/:id',component:CalendarComponent},{path:'rentals',component:RentalsComponent},{path:'invoices',component:InvoicesComponent},{path:'bills',component:BillsComponent},{path:'payments',component:PaymentsComponent},{path:'premium',component:PremiumComponent},{path:'messages',component:EnquiriesComponent},{path:'enquiries',redirectTo:'messages',pathMatch:'full'},{path:'**',redirectTo:''}];
