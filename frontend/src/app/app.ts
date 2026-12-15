import { Component, inject, signal, NgZone, OnDestroy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient, HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { firstValueFrom, timeout, catchError, from, switchMap, throwError } from 'rxjs';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet, ActivatedRoute, Routes } from '@angular/router';
import { RentalsComponent, InvoicesComponent, BillsComponent, PaymentsComponent, PremiumComponent, Agreement, Invoice, Bill } from './rental';
import { VerifyComponent } from './verify';
import { InsightsComponent, trackEvent } from './insights';
import { AdminComponent } from './admin';
import { DepositsComponent } from './deposits';
import { ReportsComponent } from './reports';
import { DocumentsComponent } from './documents';
import { MaintenanceComponent } from './maintenance';
import { getToken, getRole, getName, getEmail, getProvider, saveSession, clearSession, endSession, refreshSession, touch, startSessionWatch, idleLimitMs } from './session';
declare const Razorpay:any;
/** A listing photo's 480px thumbnail when RentMove stores it; Unsplash photos are asked for at card size. */
export function thumbUrl(url:string):string{
 const m=/^\/api\/uploads\/files\/([a-f0-9]{32})\.(jpg|png|webp|gif)$/.exec(url||'');
 if(m)return `/api/uploads/files/${m[1]}-w480.jpg`;
 if(/^https:\/\/images\.unsplash\.com\//.test(url||''))return url.replace(/([?&])w=\d+/,'$1w=640').replace(/^([^?]*)$/,'$1?w=640&q=70&auto=format');
 return url;
}
export interface Listing { id:number;title:string;description:string;city:string;locality:string;state:string;category:string;propertyType:string;price:number;areaSqft:number;imageUrl:string;images:string[];status:string;ownerName:string;stayType:string;availableFrom:string|null;availableUntil:string|null;securityDeposit:number|null;rentalConditions:string|null;nightlyRate:number|null;verifiedOwner?:boolean;distanceKm?:number|null;latitude?:number|null;longitude?:number|null;locationPinned?:boolean;nextAvailableDate?:string|null;premiumOwner?:boolean; }
export const authInterceptor:HttpInterceptorFn=(req,next)=>{
 const path=req.url.split('?')[0];
 const publicRequest=path.startsWith('/api/auth/')||(req.method==='GET'&&(path==='/api/properties'||/^\/api\/properties\/\d+$/.test(path)||path.startsWith('/api/verify/')));
 const t=getToken();
 if(!t||publicRequest)return next(req);
 const withToken=(token:string)=>req.clone({setHeaders:{Authorization:`Bearer ${token}`}});
 // Access tokens last 15 minutes. On a 401, get a new one with the refresh cookie and retry once.
 return next(withToken(t)).pipe(catchError((e:HttpErrorResponse)=>{
  if(e.status!==401)return throwError(()=>e);
  return from(refreshSession()).pipe(switchMap(fresh=>{
   if(fresh)return next(withToken(fresh));
   clearSession();location.assign('/login?reason=expired');
   return throwError(()=>e);
  }));
 }));
};
const api='/api';
@Component({selector:'app-root',standalone:true,imports:[RouterLink,RouterLinkActive,RouterOutlet,CommonModule,FormsModule],template:`
<header class="site-header"><div class="header-inner"><a class="logo" [routerLink]="role?'/dashboard':'/'" aria-label="RentMove home"><span class="logo-mark" aria-hidden="true">R</span><span>RentMove</span></a>
<nav aria-label="Main navigation"><ng-container *ngIf="role; else guestNav">
<a routerLink="/dashboard" routerLinkActive="nav-active">Home</a><a routerLink="/" [routerLinkActiveOptions]="{exact:true}" routerLinkActive="nav-active">Explore</a><a routerLink="/rentals" routerLinkActive="nav-active">Agreements</a><a routerLink="/invoices" routerLinkActive="nav-active">Rent & bills</a><a routerLink="/deposits" routerLinkActive="nav-active">Deposits</a><a routerLink="/maintenance" routerLinkActive="nav-active">Repairs</a><a routerLink="/messages" routerLinkActive="nav-active">Messages</a><a *ngIf="role==='OWNER'||role==='USER'" routerLink="/reports" routerLinkActive="nav-active">Reports</a><a *ngIf="role==='ADMIN'" routerLink="/admin" routerLinkActive="nav-active">Admin</a><a *ngIf="role==='OWNER'" routerLink="/insights" routerLinkActive="nav-active">Insights</a><a *ngIf="role==='OWNER'" routerLink="/premium" routerLinkActive="nav-active">Premium</a>
</ng-container><ng-template #guestNav><a routerLink="/" [routerLinkActiveOptions]="{exact:true}" routerLinkActive="nav-active">Find a home</a><a href="/#how-it-works">How it works</a><a href="/#owners">For owners</a><a routerLink="/login">Log in</a><a class="nav-signin" routerLink="/login">List your property</a></ng-template></nav><div class="header-actions" *ngIf="role"><div class="bell" *ngIf="role">
  <button type="button" class="bell-trigger" (click)="toggleBell()" [attr.aria-expanded]="bellOpen" [attr.aria-label]="unread ? unread+' unread notifications' : 'Notifications'">
   <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true"><path fill="currentColor" d="M12 22a2.5 2.5 0 0 0 2.45-2h-4.9A2.5 2.5 0 0 0 12 22Zm7-6V11a7 7 0 0 0-5.5-6.84V3.5a1.5 1.5 0 0 0-3 0v.66A7 7 0 0 0 5 11v5l-2 2v1h18v-1l-2-2Z"/></svg>
   <span class="bell-count" *ngIf="unread">{{unread>9?'9+':unread}}</span>
  </button>
  <div class="bell-panel" *ngIf="bellOpen" role="dialog" aria-label="Notifications">
   <div class="bell-head"><strong>Notifications</strong><button type="button" class="link" *ngIf="unread" (click)="readAll()">Mark all as read</button></div>
   <p class="muted bell-empty" *ngIf="!bellItems.length">Nothing yet. Rent, repairs, deposits and agreement updates appear here.</p>
   <button type="button" class="bell-item" *ngFor="let n of bellItems" [class.unread]="!n.read" (click)="openNotification(n)">
    <strong>{{n.title}}</strong><span>{{n.body}}</span><small>{{n.createdAt|date:'d MMM, h:mm a'}}</small>
   </button>
  </div>
 </div><div class="account-menu" *ngIf="role">
  <button type="button" class="account-trigger" (click)="menuOpen=!menuOpen;bellOpen=false" [attr.aria-expanded]="menuOpen" aria-haspopup="true" [attr.aria-label]="'Account menu for '+displayName">
   <span class="account-avatar">{{initials}}</span><span class="account-name">{{displayName}}</span><span class="account-caret" aria-hidden="true">⌄</span>
  </button>
  <div class="account-dropdown" *ngIf="menuOpen" role="menu">
   <div class="account-dropdown-head"><span class="account-avatar large">{{initials}}</span><div><strong>{{displayName}}</strong><small>{{userEmail}}</small><span class="chip">{{role==='OWNER'?'Owner':role==='ADMIN'?'Admin':'Tenant'}}</span></div></div>
   <button type="button" role="menuitem" (click)="openAccount()"><span aria-hidden="true">◉</span> Account details</button>
   <button type="button" role="menuitem" (click)="openSettings()"><span aria-hidden="true">⚙</span> Settings</button>
   <a role="menuitem" routerLink="/dashboard" (click)="menuOpen=false"><span aria-hidden="true">⌂</span> Dashboard</a>
   <a role="menuitem" routerLink="/documents" (click)="menuOpen=false" *ngIf="role!=='ADMIN'"><span aria-hidden="true">▤</span> Documents</a>
   <div class="account-dropdown-divider"></div>
   <button type="button" role="menuitem" class="menu-logout" (click)="logout()"><span aria-hidden="true">↪</span> Log out</button>
  </div>
 </div>
</div></div></header>
<router-outlet></router-outlet><footer><div class="footer-inner"><strong>RentMove</strong><span>Rentals, short stays and 11-month agreements in Kerala.</span></div></footer>
<div class="session-guard" *ngIf="showIdleWarning" role="alertdialog" aria-modal="true" aria-labelledby="session-title">
 <div class="session-guard-card"><h2 id="session-title">Still there?</h2>
  <p class="muted">You'll be signed out in <strong>{{secondsLeft}}s</strong> of inactivity to keep this demo account private.</p>
  <div class="actions"><button (click)="stay()">Stay signed in</button><button class="secondary" (click)="logout()">Log out</button></div>
 </div>
</div>

<div class="modal-backdrop" *ngIf="modal" (click)="modal=''" role="presentation">
  <div class="modal-card" (click)="$event.stopPropagation()" role="dialog" aria-modal="true" [attr.aria-label]="modal==='account'?'Account details':'Settings'">
   <div class="modal-head"><div><h2>{{modal==='account'?'Account details':'Settings'}}</h2></div><button type="button" class="modal-close" (click)="modal=''" aria-label="Close">×</button></div>
   <ng-container *ngIf="modal==='account'">
    <div class="account-profile"><span class="account-avatar xl">{{initials}}</span><div><h3>{{displayName}}</h3><p class="muted">{{userEmail}}</p><span class="chip">{{role==='OWNER'?'Owner':role==='ADMIN'?'Admin':'Tenant'}}</span></div></div>
    <div class="detail-rows"><div><span>Signed in with</span><strong>{{providerLabel}}</strong></div><div><span>Account role</span><strong>{{role==='OWNER'?'Property owner':role==='ADMIN'?'Administrator':'Tenant'}}</strong></div><div><span>Session</span><strong>Active on this device</strong></div></div>
    <div class="settings-field"><button type="button" class="secondary" (click)="signOutEverywhere()">Sign out on all devices</button><p class="muted">Ends every session, including this one. Use it if you signed in on a shared or lost device.</p><p class="error" *ngIf="settingsNotice">{{settingsNotice}}</p></div>
    <p class="muted">This is a demo account. Personal data here is sample data only.</p>
   </ng-container>
   <ng-container *ngIf="modal==='settings'">
    <div class="settings-field"><label for="idleMinutes">Auto-logout after inactivity</label><div class="settings-row"><input id="idleMinutes" type="number" min="1" max="480" [(ngModel)]="idleMinutes"><span>minutes</span><button type="button" class="secondary" (click)="saveSettings()">Save</button></div><p class="muted">You'll see a warning 2 minutes before sign-out. Default: 30 minutes.</p></div>
    <div class="settings-field" *ngIf="messaging">
     <label for="mobile">Rent reminders by SMS or WhatsApp</label>
     <p class="muted" *ngIf="!messaging.smsAvailable && !messaging.whatsappAvailable">Not available yet. Rent reminders are sent by email for now.</p>
     <ng-container *ngIf="messaging.smsAvailable || messaging.whatsappAvailable">
      <input id="mobile" type="tel" inputmode="tel" autocomplete="tel" placeholder="98765 43210" [(ngModel)]="mobile" style="width:100%;max-width:240px;margin-bottom:6px">
      <label *ngIf="messaging.smsAvailable" style="display:flex;gap:8px;align-items:center;font-weight:normal"><input type="checkbox" style="width:auto" [(ngModel)]="wantSms"> SMS</label>
      <label *ngIf="messaging.whatsappAvailable" style="display:flex;gap:8px;align-items:center;font-weight:normal"><input type="checkbox" style="width:auto" [(ngModel)]="wantWhatsapp"> WhatsApp</label>
      <p class="muted">By turning these on you agree that RentMove may send rent due and overdue reminders to this number. Turn them off here at any time. Email reminders continue either way.</p>
      <button type="button" class="secondary" (click)="saveMessaging()">Save reminder settings</button>
     </ng-container>
    </div>
    <div class="detail-rows"><div><span>Showed as</span><strong>{{displayName}}</strong></div><div><span>Signed in with</span><strong>{{providerLabel}}</strong></div></div>
   </ng-container>
   <p class="notice" *ngIf="settingsNotice">{{settingsNotice}}</p>
  </div>
 </div>`})
export class AppComponent implements OnDestroy {
 role=getRole()||'';showIdleWarning=false;secondsLeft=0;private stopWatch?:()=>void;
 menuOpen=false;modal='';settingsNotice='';
 idleMinutes=Math.round(idleLimitMs()/60000);
 get displayName(){return getName()||this.emailFromToken()||this.role.charAt(0)+this.role.slice(1).toLowerCase();}
 get userEmail(){return getEmail()||'demo.account@rentmove.local';}
 get providerLabel(){return getProvider()==='GOOGLE'?'Google':'Email & password';}
 get initials(){return this.displayName.split(/[\s._-]+/).filter(Boolean).slice(0,2).map((x:string)=>x[0].toUpperCase()).join('')||'RM';}
 private emailFromToken(){const t=getToken();try{return JSON.parse(atob(t.split('.')[1]).replace(/-/g,'+').replace(/_/g,'/'))?.sub||'';}catch{return '';}}
 constructor(){if(getToken())this.stopWatch=startSessionWatch(()=>this.expire(),s=>{this.showIdleWarning=true;this.secondsLeft=s;},()=>{if(this.showIdleWarning)this.showIdleWarning=false;});}
 ngOnDestroy(){this.stopWatch?.();clearInterval(this.bellTimer);}
 // Notification bell: refreshed on each page change and every minute while signed in.
 private router=inject(Router);
 unread=0;bellOpen=false;bellItems:{id:number;title:string;body?:string;link?:string;createdAt:string;read:boolean}[]=[];
 private bellTimer:any=getToken()?setInterval(()=>this.refreshBell(),60000):undefined;
 private bellSub=this.router.events.subscribe(e=>{if(e instanceof NavigationEnd){this.bellOpen=false;this.refreshBell();}});
 refreshBell(){if(!getToken()||!this.role)return;this.http.get<{unread:number}>('/api/notifications/unread').subscribe({next:x=>this.unread=x.unread,error:()=>{}});}
 toggleBell(){this.bellOpen=!this.bellOpen;this.menuOpen=false;if(this.bellOpen)this.http.get<{unread:number;items:any[]}>('/api/notifications?limit=15').subscribe({next:x=>{this.unread=x.unread;this.bellItems=x.items;},error:()=>{}});}
 openNotification(n:{id:number;link?:string;read:boolean}){if(!n.read){n.read=true;this.unread=Math.max(0,this.unread-1);this.http.post(`/api/notifications/${n.id}/read`,{}).subscribe({error:()=>{}});}this.bellOpen=false;if(n.link)this.router.navigateByUrl(n.link);}
 readAll(){this.http.post('/api/notifications/read-all',{}).subscribe({next:()=>{this.unread=0;this.bellItems.forEach(i=>i.read=true);},error:()=>{}});}
 private expire(){this.stopWatch?.();endSession();this.role='';this.menuOpen=false;location.assign('/login?reason=idle');}
 stay(){touch();this.showIdleWarning=false;}
 openAccount(){this.menuOpen=false;this.modal='account';this.settingsNotice='';}
 private http=inject(HttpClient);
 messaging:{phone?:string;sms:boolean;whatsapp:boolean;smsAvailable:boolean;whatsappAvailable:boolean}|null=null;
 mobile='';wantSms=false;wantWhatsapp=false;
 openSettings(){this.menuOpen=false;this.modal='settings';this.settingsNotice='';if(getToken())this.loadMessaging();}
 private loadMessaging(){this.http.get<any>('/api/account/messaging').subscribe({next:m=>{this.messaging=m;this.mobile=m.phone||'';this.wantSms=m.sms;this.wantWhatsapp=m.whatsapp;},error:()=>this.messaging=null});}
 saveMessaging(){this.http.put<any>('/api/account/messaging',{phone:this.mobile,sms:this.wantSms,whatsapp:this.wantWhatsapp}).subscribe({next:m=>{this.messaging=m;this.mobile=m.phone||'';this.wantSms=m.sms;this.wantWhatsapp=m.whatsapp;this.settingsNotice=(m.sms||m.whatsapp)?`Saved. Rent reminders will also go to ${m.phone}.`:'Saved. Rent reminders will come by email only.';},error:e=>this.settingsNotice=e?.error?.detail||e?.error?.message||'Could not save reminder settings.'});}
 saveSettings(){const n=Math.min(480,Math.max(1,Number(this.idleMinutes)||30));localStorage.setItem('rentmove_idle_minutes',String(n));this.settingsNotice=`Saved. You'll be warned 2 minutes before ${n} minutes of inactivity.`;}
 logout(){this.stopWatch?.();endSession();this.role='';this.menuOpen=false;location.href='/';}
 signOutEverywhere(){this.http.post(`${api}/account/sign-out-everywhere`,{}).subscribe({next:()=>{this.stopWatch?.();clearSession();location.assign('/login?reason=everywhere');},error:()=>this.settingsNotice='Could not sign out other devices. Try again.'});}
}
@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],templateUrl:'./home.html'})
export class HomeComponent {
 http=inject(HttpClient);owner=getRole()==='OWNER';items:Listing[]=[];plots:Listing[]=[];plotsLoading=true;city='';category='';type='';stayType='';startDate='';endDate='';appliedStartDate='';appliedEndDate='';appliedStayType='';error='';dateError='';page=0;hasMore=false;loading=true;private searchSequence=0;
 constructor(){this.load();this.loadPlots();this.http.get<{name:string}[]>(`${api}/places`).subscribe({next:x=>this.places=x.map(p=>p.name),error:()=>{}});if(this.signedIn)this.loadSaved();}
 // ---- distance search and saved searches
 places:string[]=[];radius:number|null=null;geo:{lat:number;lng:number}|null=null;searchNote='';signedIn=!!getToken();
 saved:{id:number;name:string;alerts:boolean;criteria:any}[]=[];
 thumb=thumbUrl;
 private place(){const c=this.city.trim().toLowerCase();return this.places.find(p=>p.toLowerCase()===c)||null;}
 nearMe(){
  if(this.geo){this.geo=null;this.load();return;}
  if(!navigator.geolocation){this.searchNote='Your browser cannot share its location. Type a place instead.';return;}
  this.searchNote='Finding you…';
  navigator.geolocation.getCurrentPosition(pos=>{this.geo={lat:+pos.coords.latitude.toFixed(4),lng:+pos.coords.longitude.toFixed(4)};this.city='';this.searchNote='';this.load();},
   ()=>this.searchNote='Location was not shared. Type a place instead, such as Kakkanad.',{timeout:10000,maximumAge:600000});
 }
 private criteria(){const near=this.radius?this.place():null;
  return {city:near?null:(this.city.trim()||null),near,radiusKm:near?this.radius:null,category:this.category||null,type:this.type||null,stayType:this.stayType||null};}
 loadSaved(){this.http.get<any[]>(`${api}/saved-searches`).subscribe({next:x=>this.saved=x,error:()=>this.saved=[]});}
 saveSearch(){
  if(this.radius&&!this.place()){this.searchNote='Choose a place from the list to save a distance search.';return;}
  this.http.post<any>(`${api}/saved-searches`,{criteria:this.criteria(),alerts:true}).subscribe({next:s=>{this.saved=[s,...this.saved];this.searchNote=`Saved. We'll email you when new listings match "${s.name}".`;},error:e=>this.searchNote=e.error?.detail||'Could not save the search.'});
 }
 applySaved(s:any){const c=s.criteria;this.geo=null;this.city=c.near||c.city||'';this.radius=c.radiusKm||null;this.category=c.category||'';this.type=c.type||'';this.stayType=c.stayType||'';this.startDate='';this.endDate='';this.load();}
 toggleAlerts(s:any){const on=!s.alerts;this.http.patch(`${api}/saved-searches/${s.id}`,{alerts:on}).subscribe({next:()=>s.alerts=on,error:()=>{}});}
 deleteSaved(s:any){this.http.delete(`${api}/saved-searches/${s.id}`).subscribe({next:()=>this.saved=this.saved.filter(x=>x.id!==s.id),error:()=>{}});}
 loadPlots(){const q=new URLSearchParams({type:'PLOT',page:'0'});this.http.get<Listing[]>(`${api}/properties?${q}`).subscribe({next:x=>{this.plots=x;this.plotsLoading=false},error:()=>{this.plots=[];this.plotsLoading=false}})}
 browsePlots(){this.category='';this.type='PLOT';this.stayType='';this.startDate='';this.endDate='';this.dateError='';this.changeStayType();document.getElementById('homes')?.scrollIntoView({behavior:'smooth',block:'start'});}
 changeStayType(){if(this.stayType){this.category='RENT';}if(this.stayType==='LONG_TERM'){this.startDate='';this.endDate='';this.dateError='';}this.load();}
 load(page=0){
  const sequence=++this.searchSequence;this.dateError='';this.loading=true;
  if(this.startDate&&!this.endDate){this.dateError='Choose a Through date as well as a From date.';this.loading=false;return;}
  if(!this.startDate&&this.endDate){this.dateError='Choose a From date as well as a Through date.';this.loading=false;return;}
  if(this.startDate&&this.endDate&&this.startDate>this.endDate){this.dateError='The Through date must be on or after the From date.';this.loading=false;return;}
  const q=new URLSearchParams();q.set('page',String(page));
  if(this.geo){q.set('lat',String(this.geo.lat));q.set('lng',String(this.geo.lng));q.set('radiusKm',String(this.radius||10));}
  else if(this.radius){const near=this.place();if(!near){this.searchNote='Choose a place from the list to search by distance, such as Kakkanad.';this.loading=false;return;}q.set('near',near);q.set('radiusKm',String(this.radius));}
  else if(this.city)q.set('city',this.city);
  this.searchNote='';if(this.category)q.set('category',this.category);if(this.type)q.set('type',this.type);if(this.stayType)q.set('stayType',this.stayType);
  const appliedStart=this.startDate,appliedEnd=this.endDate,appliedStay=this.stayType;
  if(appliedStart&&appliedEnd){q.set('startDate',appliedStart);q.set('endDate',appliedEnd)}
  this.http.get<Listing[]>(`${api}/properties?${q}`,{observe:'response'}).subscribe({next:x=>{if(sequence!==this.searchSequence)return;this.items=x.body||[];this.page=page;this.appliedStartDate=appliedStart;this.appliedEndDate=appliedEnd;this.appliedStayType=appliedStay;this.hasMore=x.headers.get('X-Has-More')==='true';this.loading=false;this.error=''},error:e=>{if(sequence===this.searchSequence){this.loading=false;this.error=e.error?.detail||'Could not load listings. Is the backend running?'}}});
 }
}
@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`
<main class="wrap detail" *ngIf="p"><a routerLink="/">← All properties</a><div class="detail-photo" [style.backgroundImage]="p.imageUrl?'url('+p.imageUrl+')':''"><span class="badge" *ngIf="gallery.length">{{gallery.length}} photo{{gallery.length>1?'s':''}}</span></div><div class="thumb-row" *ngIf="gallery.length>1"><button class="thumb" *ngFor="let img of gallery" [class.active]="img===p.imageUrl" (click)="select(img)"><img [src]="img" alt="Property photo"></button></div>
<div class="columns"><article><p class="muted">{{p.category==='RENT'?'For rent':'For sale'}} · {{p.propertyType | titlecase}}</p><h1>{{p.title}}</h1><p class="muted">{{p.locality}}, {{p.city}}, {{p.state}}</p><p>{{p.description}}</p><p>Area: {{p.areaSqft||'Not specified'}} sq ft</p><p *ngIf="p.category==='RENT'">Stay type: {{p.stayType==='BOTH'?'Short & long term':p.stayType==='SHORT_TERM'?'Short term':p.stayType==='LONG_TERM'?'Long term':'Not specified'}}<br>Owner availability: {{p.availableFrom || 'Not specified'}} to {{p.availableUntil || 'Not specified'}}</p><div *ngIf="p.category==='RENT' && p.propertyType!=='PLOT'" class="owner-terms"><h3>Stay details</h3><ng-container *ngIf="p.stayType!=='LONG_TERM' && selectedStayType!=='LONG_TERM'"><p>Short-stay rate: <strong>{{p.nightlyRate == null?'Not specified':('₹'+(p.nightlyRate|number:'1.0-2')+' / night')}}</strong><br>Check-in: 2 PM IST<br>Checkout day is blocked for cleaning.<br>No short-stay deposit.</p><p class="muted">Intended policy: guest cancellations receive a full refund at least 24 hours before check-in, otherwise 50% before check-in; owner cancellations receive a full refund. Razorpay test refunds are not automated yet.</p></ng-container><ng-container *ngIf="p.stayType!=='SHORT_TERM' && selectedStayType!=='SHORT_TERM'"><p>Monthly rent: <strong>₹{{p.price|number:'1.0-2'}}</strong><br>Long-term security deposit: <strong>{{p.securityDeposit == null?'Not specified':('₹'+(p.securityDeposit|number:'1.0-2'))}}</strong></p></ng-container><h3>Owner's conditions</h3><p class="preserve-lines">{{p.rentalConditions || 'No additional conditions listed.'}}</p></div><p>Listed by {{p.ownerName}} <span class="chip PREMIUM" *ngIf="p.premiumOwner">Premium host</span></p></article>
<aside class="panel"><h2 *ngIf="p.category==='RENT' && p.propertyType!=='PLOT' && (p.stayType==='SHORT_TERM'||selectedStayType==='SHORT_TERM'); else normalPrice">{{p.nightlyRate == null?'Nightly rate not set':('₹'+(p.nightlyRate|number:'1.0-0')+' / night')}}</h2><ng-template #normalPrice><h2>₹{{p.price|number:'1.0-0'}} {{p.category==='RENT'?'/ month':''}}</h2></ng-template>
<div *ngIf="p.category==='RENT' && p.propertyType!=='PLOT' && selectedStayType!=='LONG_TERM' && (p.stayType==='SHORT_TERM'||p.stayType==='BOTH')" class="short-booking"><h3>Short-stay booking</h3><p *ngIf="!p.nightlyRate" class="notice">The owner must add a nightly rate before short-stay checkout is available.</p><ng-container *ngIf="p.nightlyRate"><p>₹{{p.nightlyRate|number:'1.0-2'}} per night</p><label for="quoteIn">Check-in</label><input id="quoteIn" type="date" [min]="minCheckIn" [(ngModel)]="quoteIn" (ngModelChange)="clearQuote()" [disabled]="bookingBusy || checkoutUncertain"><label for="quoteOut">Check-out</label><p class="muted">Check-in is 2 PM IST. Dates before {{minCheckIn}} cannot be booked.</p><input id="quoteOut" type="date" [min]="nextDay(quoteIn || minCheckIn)" [(ngModel)]="quoteOut" (ngModelChange)="clearQuote()" [disabled]="bookingBusy || checkoutUncertain"><button *ngIf="role" type="button" (click)="getQuote()" [disabled]="bookingBusy || checkoutUncertain">Check availability</button><p *ngIf="!role"><a class="btn" routerLink="/login" [queryParams]="{returnUrl:returnToProperty}">Log in to check availability</a></p><div *ngIf="quote"><div class="price-breakdown"><div><span>{{quote.nights}} night(s) × ₹{{quote.nightlyRate|number:'1.0-2'}}</span><strong>₹{{quote.total|number:'1.0-2'}}</strong></div><div><span>Platform commission (retained from owner payout)</span><strong>₹{{quote.platformCommission|number:'1.0-2'}} · {{quote.platformCommissionPercent}}%</strong></div><div><span>Owner receives</span><strong>₹{{quote.ownerPayout|number:'1.0-2'}}</strong></div></div><p class="muted">You pay no service fee on top. Check-in: 2 PM IST. Checkout date is blocked for cleaning.</p><p>{{quote.cancellationPolicy}}</p><p class="notice">{{payMode==='LIVE'?'Secure payment via Razorpay. The cancellation terms above apply, and refunds are processed to the original payment method.':'Razorpay TEST checkout only. No real money is transferred. Test refunds and owner payouts are not automatic.'}}</p><label class="terms-check"><input type="checkbox" [(ngModel)]="acceptShortTerms" [disabled]="bookingBusy || checkoutUncertain"> I accept the cancellation terms above.</label><button *ngIf="role==='USER'" type="button" [disabled]="!acceptShortTerms || !payAvailable || bookingBusy || checkoutUncertain" (click)="testRazorpayBooking()">{{bookingBusy?(checkoutStatus||'Processing payment…'):(payMode==='LIVE'?'Pay securely with Razorpay':'Pay with Razorpay test checkout')}}</button><p *ngIf="role==='OWNER'" class="muted">Use a tenant account to book.</p></div></ng-container><div *ngIf="confirmed" id="booking-confirmed" class="confirmation-card"><h3>{{confirmed.title}}</h3><p><strong>Booking #{{confirmed.id}}</strong> · {{confirmed.checkIn}} → {{confirmed.checkOut}} · {{confirmed.nights}} night(s)</p><p>{{payMode==='LIVE'?'Paid':'Total paid in test mode'}}: <strong>₹{{confirmed.total|number:'1.0-2'}}</strong></p><p class="notice">{{confirmed.message}}</p><p><a class="btn" routerLink="/dashboard">View my bookings</a></p></div><p *ngIf="quoteNotice && !confirmed" class="notice">{{quoteNotice}} <a routerLink="/dashboard">View bookings</a></p><p *ngIf="quoteError" class="error">{{quoteError}}</p></div>
<ng-container *ngIf="p.category==='RENT' && p.propertyType!=='PLOT' && selectedStayType!=='SHORT_TERM' && (p.stayType==='LONG_TERM'||p.stayType==='BOTH'||p.stayType==='UNSPECIFIED')"><h3>Long-term enquiry</h3><p class="muted">This listing is advertised for long-term stays. Send the owner your preferred dates and questions. An enquiry does not reserve dates or create an agreement — the terms are agreed separately.</p><p class="notice" *ngIf="p.securityDeposit == null || p.stayType==='UNSPECIFIED'">The owner has not completed the long-term details yet. Ask about the deposit and availability in your message.</p><p *ngIf="!role"><a class="btn" routerLink="/login" [queryParams]="{returnUrl:returnToProperty}">Log in to enquire</a></p><p class="muted" *ngIf="role==='OWNER'">Use a tenant account to enquire about a listing.</p><button type="button" class="secondary" *ngIf="role==='USER'" (click)="focusEnquiry()">Ask the owner about this home</button></ng-container>

<ng-container *ngIf="p.propertyType==='PLOT'"><h3>Land plot enquiry</h3><p class="muted">This plot is an advertisement only. RentMove does not verify ownership, title, land-use approvals, boundaries or price, and takes no booking or payment. Use the enquiry below to ask the owner about documents, approvals and terms.</p><button type="button" class="secondary" *ngIf="role==='USER'" (click)="focusEnquiry()">Ask the owner about this plot</button></ng-container>
<div class="contact-owner"><h3>Ask a question</h3><textarea id="enquiryMessage" [(ngModel)]="message" placeholder="Hi, I am interested in this property..."></textarea><button class="secondary" (click)="send()">Send enquiry</button><p>{{notice}}</p></div></aside></div></main>`})
export class DetailComponent {
 http=inject(HttpClient);zone=inject(NgZone);route=inject(ActivatedRoute);router=inject(Router);role=getRole()||'';p?:Listing;message='';notice='';term='LONG_TERM';selectedStayType='';startDate='';endDate='';tenantRequests='';acceptTerms=false;requesting=false;requested=false;requestError='';quoteIn='';quoteOut='';quote?:{nights:number;total:number;nightlyRate:number;platformCommissionPercent:number;platformCommission:number;ownerPayout:number;cancellationPolicy:string};quoteError='';quoteNotice='';acceptShortTerms=false;bookingBusy=false;checkoutStatus='';checkoutUncertain=false;confirmed?:{id:number;title:string;checkIn:string;checkOut:string;nights:number;total:number;message:string};payMode='TEST';payAvailable=true;private holdKey='';private holdId?:number;
 constructor(){const q=this.route.snapshot.queryParamMap;const from=q.get('startDate')||'',through=q.get('endDate')||'',stay=q.get('stayType')||'';this.selectedStayType=stay==='SHORT_TERM'||stay==='LONG_TERM'?stay:'';this.quoteIn=this.startDate=/^\d{4}-\d{2}-\d{2}$/.test(from)?from:'';this.quoteOut=this.endDate=/^\d{4}-\d{2}-\d{2}$/.test(through)?through:'';this.http.get<Listing>(`${api}/properties/${this.route.snapshot.paramMap.get('id')}`).subscribe(x=>{this.p=x;trackEvent(this.http,'VIEW',x.id)});if(this.role==='USER')this.http.get<{mode:string;available:boolean}>(`${api}/payments/checkout/config`).subscribe({next:c=>{this.payMode=c.mode;this.payAvailable=c.available},error:()=>this.payAvailable=false})}
 get maxEndDate():string{return this.startDate?this.elevenMonthEnd(this.startDate):'';}
 onStartChange(){if(this.endDate&&this.maxEndDate&&this.endDate>this.maxEndDate)this.endDate='';this.requestError='';}
 elevenMonthEnd(startIso:string):string{
  const [y,m,d]=startIso.split('-').map(Number);if(!y||!m||!d)return '';
  let year=y;let month=m-1+11;year+=Math.floor(month/12);month=month%12;
  const last=new Date(Date.UTC(year,month+1,0)).getUTCDate();
  const end=new Date(Date.UTC(year,month,Math.min(d,last)));
  end.setUTCDate(end.getUTCDate()-1);
  return end.toISOString().slice(0,10);
 }
 get minCheckIn():string{
  const parts=new Intl.DateTimeFormat('en-GB',{timeZone:'Asia/Kolkata',year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hour12:false}).formatToParts(new Date());
  const v=(t:string)=>parts.find(x=>x.type===t)?.value||'';
  const day=`${v('year')}-${v('month')}-${v('day')}`;
  return Number(v('hour'))>=14 ? this.nextDay(day) : day;
 }
 nextDay(iso:string):string{const d=new Date(iso+'T00:00:00Z');if(isNaN(d.getTime()))return iso;d.setUTCDate(d.getUTCDate()+1);return d.toISOString().slice(0,10);}
 get returnToProperty():string{return this.router.serializeUrl(this.router.createUrlTree(['/property',this.p?.id],{queryParams:{startDate:this.quoteIn||this.startDate||null,endDate:this.quoteOut||this.endDate||null,stayType:this.selectedStayType||null}}));}
 get gallery():string[]{return this.p?.images?.length?this.p.images:(this.p?.imageUrl?[this.p.imageUrl]:[])}select(url:string){if(this.p)this.p.imageUrl=url}
 send(){if(!this.p)return;this.http.post(`${api}/enquiries`,{propertyId:this.p.id,message:this.message}).subscribe({next:()=>{this.notice='Enquiry sent!';this.message=''},error:e=>this.notice=e.error?.detail||'Please log in and enter a message.'})}
 focusEnquiry(){const el=document.getElementById('enquiryMessage') as HTMLTextAreaElement|null;if(el){el.focus();el.scrollIntoView({behavior:'smooth',block:'center'});}}
 clearQuote(){this.quote=undefined;this.acceptShortTerms=false;this.holdKey='';this.holdId=undefined;this.quoteError='';this.quoteNotice='';this.confirmed=undefined;}
 getQuote(){if(!this.p||!this.quoteIn||!this.quoteOut){this.quoteError='Choose check-in and check-out dates.';return;}if(this.quoteIn<this.minCheckIn){this.quoteError='Check-in is at 2 PM IST and that time has already passed for this date. Choose '+this.minCheckIn+' or later.';return;}if(this.quoteOut<=this.quoteIn){this.quoteError='Check-out must be after check-in.';return;}this.clearQuote();const from=this.quoteIn,through=this.quoteOut;const q=new URLSearchParams({propertyId:String(this.p.id),checkIn:from,checkOut:through});this.http.get<{nights:number;total:number;nightlyRate:number;platformCommissionPercent:number;platformCommission:number;ownerPayout:number;cancellationPolicy:string}>(`${api}/short-stays/quote?${q}`).subscribe({next:x=>{if(this.quoteIn===from&&this.quoteOut===through)this.quote=x},error:e=>this.quoteError=e.status===401?'Log in to check an estimate.':e.error?.detail||'Could not estimate these dates.'})}
 async testRazorpayBooking(){
  if(!this.p||!this.quote||!this.acceptShortTerms||!this.payAvailable||this.bookingBusy||this.checkoutUncertain)return;
  const live=this.payMode==='LIVE';this.bookingBusy=true;this.checkoutStatus=live?'Opening secure checkout…':'Opening Razorpay test checkout…';this.quoteError='';
  try{
   if(typeof Razorpay==='undefined')await new Promise<void>((resolve,reject)=>{const script=document.createElement('script');script.src='https://checkout.razorpay.com/v1/checkout.js';script.onload=()=>resolve();script.onerror=()=>reject(new Error('Could not load Razorpay Checkout.'));document.head.appendChild(script);});
   if(!this.holdKey)this.holdKey=crypto.randomUUID();
   if(!this.holdId){const hold=await firstValueFrom(this.http.post<{id:number;status:string}>(`${api}/short-stays/holds`,{propertyId:this.p.id,checkIn:this.quoteIn,checkOut:this.quoteOut,expectedNightlyRate:this.quote.nightlyRate,requestKey:this.holdKey,acceptCancellationTerms:true}));if(hold.status!=='HELD')throw new Error('The hold expired. Check availability again.');this.holdId=hold.id;}
   const holdId=this.holdId;
   this.checkoutStatus=live?'Creating payment order…':'Creating Razorpay test order…';
   const order=await firstValueFrom(this.http.post<{intentId:number;keyId:string;orderId:string;amount:number;currency:string}>(`${api}/payments/checkout/orders`,{kind:'SHORT_STAY',referenceId:holdId,requestKey:crypto.randomUUID()}));
   let handled=false;
   const checkout=new Razorpay({key:order.keyId,amount:order.amount,currency:order.currency,order_id:order.orderId,name:live?'RentMove':'RentMove — TEST mode',description:`Short-stay booking #${holdId}`,
    handler:(r:any)=>{this.zone.run(async()=>{
     handled=true;this.checkoutStatus=live?'Confirming payment…':'Confirming test payment…';this.quoteError='';
     try{
      const verified=this.quote;
      const result=await firstValueFrom(this.http.post<{state:string;bookingId:number;message:string}>(`${api}/payments/checkout/verify`,{intentId:order.intentId,orderId:r.razorpay_order_id,paymentId:r.razorpay_payment_id,signature:r.razorpay_signature}).pipe(timeout(20000)));
      if(result.state==='CAPTURED'){
       this.confirmed={id:result.bookingId,title:this.p?.title||'Short stay',checkIn:this.quoteIn,checkOut:this.quoteOut,nights:verified?.nights||0,total:verified?.total||0,message:result.message};
       this.quote=undefined;this.checkoutUncertain=false;this.quoteNotice=result.message;this.holdId=undefined;this.holdKey='';
      }else{this.checkoutUncertain=true;this.quoteError=result.message;}
     }catch(e:any){this.checkoutUncertain=true;this.quoteError=e.name==='TimeoutError'?'Payment confirmation timed out. Do not retry; contact support with your receipt.':(e.error?.detail||'Payment verification failed. Do not retry; contact support.');}
     finally{this.bookingBusy=false;this.checkoutStatus='';}
    });},
    modal:{ondismiss:()=>{this.zone.run(()=>{if(!handled){this.bookingBusy=false;this.checkoutStatus='';this.checkoutUncertain=true;this.quoteError=(live?'Checkout was closed. Payment may still be pending; contact support with your receipt before retrying.':'Test checkout was closed. Payment may still be pending; reconcile in the Razorpay test dashboard before retrying.');}})}}});
   checkout.on('payment.failed',()=>{this.zone.run(()=>{this.quoteError=(live?'Payment failed.':'Test payment failed.')+' You can retry inside the checkout window, or close it and contact support.';});});
   checkout.open();
  }catch(e:any){this.bookingBusy=false;this.checkoutStatus='';if(e.status===502||e.status===409)this.checkoutUncertain=true;this.quoteError=e.error?.detail||e.message||(live?'Could not open checkout.':'Could not open Razorpay test checkout.');}
 }
 // Retained for the later long-term release; long-term listings currently use enquiries only.
 requestStay(){if(!this.p||!this.acceptTerms||this.requesting)return;if(this.term==='LONG_TERM'&&!this.endDate){this.requestError='Choose an end date. Long-term stays are fixed terms of up to 11 months.';return;}if(this.term==='LONG_TERM'&&this.endDate&&this.maxEndDate&&this.endDate>this.maxEndDate){this.requestError='The latest selectable end date is '+this.maxEndDate+'. Choose an earlier date.';return;}this.requesting=true;this.requestError='';this.http.post(`${api}/agreements/requests`,{propertyId:this.p.id,startDate:this.startDate,endDate:this.endDate||null,termType:this.term,tenantRequests:this.tenantRequests,acceptOwnerTerms:this.acceptTerms,expectedRent:this.p.price,expectedDeposit:this.p.securityDeposit,expectedConditions:this.p.rentalConditions||''}).subscribe({next:()=>{this.requesting=false;this.requested=true},error:e=>{this.requesting=false;this.requestError=e.error?.detail||'Could not submit the request. Check your dates and try again.'}})}
}
@Component({standalone:true,imports:[CommonModule,FormsModule],template:`<main class="auth-page"><div class="auth-shell"><div class="auth-card"><h1>{{register?'Create an account':'Log in'}}</h1><p>{{register?'Owners list properties; tenants search and sign agreements.':'Use the email you registered with.'}}</p><p class="notice" *ngIf="idleNotice">{{idleNotice}}</p>
<section class="demo-accounts" *ngIf="demo?.enabled && !register" aria-labelledby="demo-title"><h2 id="demo-title">Try the live demo</h2><p class="muted">Sign in as one of the sample accounts. The demo resets every night, so feel free to click anything.</p>
<button type="button" class="demo-account" *ngFor="let a of demo!.accounts" (click)="tryDemo(a)" [disabled]="demoBusy"><strong>{{a.role}}</strong><span>{{a.name}}</span><small>{{a.shows}}</small></button>
<p class="muted demo-password">Or sign in below with any of these emails and the password <code>{{demo!.password}}</code>.</p></section>
<form (ngSubmit)="submit()"><label *ngIf="register">Full name<input name="name" [(ngModel)]="name" placeholder="Your name" required></label><label>Email address<input name="email" type="email" [(ngModel)]="email" placeholder="you@example.com" required></label><label>Password<input name="password" type="password" [(ngModel)]="password" placeholder="Password (8+ characters)" required></label><label *ngIf="register">I am<select name="role" [(ngModel)]="role"><option value="USER">Looking for a property</option><option value="OWNER">Property owner / agent</option></select></label><button>{{register?'Create account':'Log in'}}</button></form>
<div class="auth-divider" *ngIf="googleEnabled||googleDemo"><span>or</span></div>
<div id="google-signin-button" *ngIf="googleEnabled"></div>
<div class="google-demo" *ngIf="googleDemo && !googleEnabled">
  <button type="button" class="google-btn" (click)="googleDemoSignIn()"><span class="google-g" aria-hidden="true">G</span> Continue with Google <small>(demo)</small></button>
  <label class="google-demo-role">Demo Google account type
   <select [(ngModel)]="googleDemoRole"><option value="USER">Tenant</option><option value="OWNER">Property owner</option></select>
  </label>
  <p class="muted">No Google account needed. The button signs in a clearly labelled sample account.</p>
 </div>
 <p class="error" *ngIf="error">{{error}}</p><p class="auth-switch">{{register?'Already have an account?':'New to RentMove?'}} <button type="button" (click)="register=!register;error=''">{{register?'Log in':'Create an account'}}</button></p></div></div></main>`})
export class AuthComponent {
 http=inject(HttpClient);route=inject(ActivatedRoute);zone=inject(NgZone);register=false;name='';email='';password='';role='USER';error='';
 googleEnabled=false;googleDemo=false;googleDemoRole='USER';clientId='';
 demo:{enabled:boolean;password:string;accounts:{email:string;name:string;role:string;shows:string}[]}|null=null;demoBusy=false;
 tryDemo(a:{email:string;role:string}){
  this.demoBusy=true;this.error='';this.email=a.email;this.password=this.demo!.password;
  this.http.post<{token:string;role:string;name:string;email:string}>(`${api}/auth/login`,{email:a.email,password:this.demo!.password}).subscribe({
   next:x=>{saveSession(x.token,x.role,x.name,x.email);window.location.assign(x.role==='ADMIN'?'/admin':'/dashboard');},
   error:e=>{this.demoBusy=false;this.error=e.error?.detail||'Could not sign in to the demo. Try again in a minute.';}});
 }
 idleNotice=({idle:'Your session ended after a period of inactivity. Log in again to continue.',expired:'Your session has ended. Log in again to continue.',everywhere:'You have been signed out on all devices.'} as Record<string,string>)[new URLSearchParams(location.search).get('reason')||'']||'';
 constructor(){
  this.http.get<any>(`${api}/auth/demo`).subscribe({next:d=>this.demo=d,error:()=>{}});
  this.http.get<{clientId:string;enabled:boolean;demoEnabled:boolean}>(`${api}/auth/google/config`).subscribe({next:c=>{
   this.googleEnabled=c.enabled;this.googleDemo=c.demoEnabled;this.clientId=c.clientId;
   if(this.googleEnabled)this.renderGoogleButton();
  },error:()=>{}});
 }
 private renderGoogleButton(){
  const start=()=>{
   const g=(window as any).google;
   if(!g?.accounts?.id)return;
   g.accounts.id.initialize({client_id:this.clientId,callback:(r:any)=>this.googleCredential(r?.credential),ux_mode:'popup'});
   const el=document.getElementById('google-signin-button');
   if(el)g.accounts.id.renderButton(el,{theme:'outline',size:'large',shape:'pill',width:320,text:'signin_with'});
  };
  if((window as any).google?.accounts?.id){start();return;}
  const script=document.createElement('script');script.src='https://accounts.google.com/gsi/client';script.async=true;script.defer=true;script.onload=start;document.head.appendChild(script);
 }
 googleCredential(credential:string){
  if(!credential)return;
  this.http.post<{token:string;role:string;name:string;email:string;provider:string}>(`${api}/auth/google`,{credential}).subscribe({next:x=>{saveSession(x.token,x.role,x.name,x.email,x.provider||'GOOGLE');window.location.assign(this.destination());},error:e=>this.zone.run(()=>this.error=e.error?.detail||'Google sign-in failed.')});
 }
 googleDemoSignIn(){
  this.http.post<{token:string;role:string;name:string;email:string;provider:string}>(`${api}/auth/google`,{email:'demo.google@rentmove.local',name:'Demo Google User',role:this.googleDemoRole}).subscribe({next:x=>{saveSession(x.token,x.role,x.name,x.email,x.provider||'GOOGLE');window.location.assign(this.destination());},error:e=>this.error=e.error?.detail||'Demo Google sign-in failed.'});
 }
 private destination():string{
  try{const target=new URL(this.route.snapshot.queryParamMap.get('returnUrl')||'/dashboard',window.location.origin);if(target.origin===window.location.origin&&/^\/property\/\d+$/.test(target.pathname))return target.pathname+target.search+target.hash;}catch{}
  return '/dashboard';
 }
 submit(){const body=this.register?{name:this.name,email:this.email,password:this.password,role:this.role}:{email:this.email,password:this.password};this.http.post<{token:string;role:string;name?:string;email?:string}>(`${api}/auth/${this.register?'register':'login'}`,body).subscribe({next:x=>{saveSession(x.token,x.role,x.name||this.name||'',x.email||this.email||'');window.location.assign(this.destination());},error:e=>this.error=e.error?.detail||e.error?.message||'Could not authenticate. Check your details.'})}
}
interface OwnerTotals {propertyCount:number;occupiedProperties:number;activeAgreements:number;monthlyRentRoll:number;collectedThisMonth:number;rentOutstanding:number;rentOverdue:number;billsCollectedThisMonth:number;billsOutstanding:number;depositHeld:number;commissionDue:number}
interface PropertyOutlook {propertyId:number;title:string;city:string;listingStatus:string;occupied:boolean;tenantName?:string;tenantEmail?:string;monthlyRent:number;collectedThisMonth:number;rentOutstanding:number;billsOutstanding:number;nextDueDate?:string;occupancyStatus:string;upcomingStartDate?:string;upcomingRent?:number}
interface OwnerDash {premium:boolean;premiumPricePerMonth:number;commissionPercent:number;freeCommissionPercent:number;premiumCommissionPercent:number;totals:OwnerTotals;outlook:PropertyOutlook[];upsell?:string;stayCommissionPercent:number;stayGross:number;stayCommission:number;stayPayoutPending:number;confirmedStays:number;analytics:{month:string;rent:number;stays:number}[]}
interface StaySettlement {bookingId:number;propertyId:number;propertyTitle:string;guestName:string;checkIn:string;checkOut:string;nights:number;total:number;commissionPercent:number;commission:number;ownerPayout:number;commissionStatus:string;payoutStatus:string;receipt?:string}
interface TenantTotals {activeRentals:number;monthlyRent:number;depositHeld:number;rentDue:number;rentOverdue:number;billsDue:number;billsOverdue:number;nextRentDue?:string;openInvoices:number;openBills:number}
interface TenantDash {totals:TenantTotals;agreements:Agreement[];invoices:Invoice[];bills:Bill[]}
interface SimulatedBooking {id:number;propertyId:number;propertyTitle:string;guestName:string;checkIn:string;checkOut:string;total:number;status:string;simulatedRefundAmount:number|null;notice:string}
interface RazorpayTestBooking {id:number;propertyTitle:string;guestName:string;checkIn:string;checkOut:string;total:number;status:string;notice:string}
interface LiveBooking {bookingId:number;propertyId:number;propertyTitle:string;guestName:string;checkIn:string;checkOut:string;total:number;bookingStatus:string;paymentState:string;intentId:number;receipt:string|null}
interface PendingPayout {bookingId:number;propertyId:number;propertyTitle:string;checkIn:string;checkOut:string;gross:number;commission:number;net:number;receipt:string|null}
@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`
<main class="wrap">
 <div class="section-head dashboard-heading"><div><h1>{{role==='OWNER'?'Overview':'Your tenancy'}}</h1></div><div class="actions" *ngIf="role==='OWNER'"><a class="btn secondary" routerLink="/rentals">Agreements</a><a class="btn" routerLink="/new">Add property</a></div></div>
 <p class="error">{{error}}</p>
 <section class="panel pad demo-bookings" *ngIf="testBookings.length"><div class="section-head"><div><h2>Razorpay test bookings</h2></div></div><p class="muted">Captured test payments appear here. No real funds move; cancellation and provider refunds are manual.</p><div class="list-row" *ngFor="let b of testBookings"><div><strong>#{{b.id}} · {{b.propertyTitle}}</strong><p class="muted">{{role==='OWNER'?'Guest: '+b.guestName:'Your stay'}} · {{b.checkIn}} → {{b.checkOut}}</p><small>₹{{b.total|number:'1.0-2'}} · {{b.status}}</small><p class="notice" *ngIf="b.notice">{{b.notice}}</p></div></div></section>
 <section class="panel pad demo-bookings" *ngIf="bookings.length"><div class="section-head"><div><h2>Simulated short-stay bookings</h2></div></div><p class="muted">Simulated checkout and refunds only. No Razorpay transaction or real money is involved.</p><div class="list-row" *ngFor="let b of bookings"><div><strong>{{b.propertyTitle}}</strong><p class="muted">{{role==='OWNER'?'Guest: '+b.guestName:'Your stay'}} · {{b.checkIn}} → {{b.checkOut}}</p><small>₹{{b.total|number:'1.0-2'}} · {{b.status}}<span *ngIf="b.simulatedRefundAmount != null"> · simulated refund ₹{{b.simulatedRefundAmount|number:'1.0-2'}}</span></small></div><button *ngIf="b.status==='CONFIRMED'" class="secondary" (click)="cancelBooking(b)">Cancel booking</button></div><p *ngIf="bookingNotice" class="notice">{{bookingNotice}}</p><p *ngIf="bookingError" class="error">{{bookingError}}</p></section>

 <section class="panel pad demo-bookings" *ngIf="liveBookings.length"><div class="section-head"><div><h2>Paid short-stay bookings</h2></div></div><p class="muted">Provider payments and refunds. Cancellations refund the original payment method under the displayed policy.</p><div class="list-row" *ngFor="let b of liveBookings"><div><strong>#{{b.bookingId}} · {{b.propertyTitle}}</strong><p class="muted">{{role==='OWNER'?'Guest: '+b.guestName:'Your stay'}} · {{b.checkIn}} → {{b.checkOut}}</p><small>₹{{b.total|number:'1.0-2'}} · {{b.bookingStatus}} · payment {{b.paymentState}}</small></div><button *ngIf="b.bookingStatus==='CONFIRMED' && b.paymentState==='CAPTURED'" class="secondary" (click)="cancelLive(b)">Cancel & refund</button></div><p class="notice" *ngIf="bookingNotice">{{bookingNotice}}</p><p class="error" *ngIf="bookingError">{{bookingError}}</p></section>
 <section class="panel pad demo-bookings" *ngIf="role==='OWNER' && pendingPayouts.length"><div class="section-head"><div><h2>Settlement due to you</h2></div></div><p class="muted">Amounts below are net of platform commission. An operator records the bank transfer; nothing is paid automatically.</p><div class="list-row" *ngFor="let p of pendingPayouts"><div><strong>#{{p.bookingId}} · {{p.propertyTitle}}</strong><p class="muted">{{p.checkIn}} → {{p.checkOut}} · gross ₹{{p.gross|number:'1.0-2'}} · commission ₹{{p.commission|number:'1.0-2'}}</p></div><strong>₹{{p.net|number:'1.0-2'}}</strong></div></section>
  <ng-container *ngIf="role==='OWNER' && owner as o">
  <div class="attention-banner" *ngIf="ownerRequests.length"><div><strong>{{ownerRequests.length}} stay request{{ownerRequests.length===1?'':'s'}} awaiting your decision</strong><p>Review requested dates and the listed terms before approving.</p></div><a class="btn" routerLink="/rentals">Review requests</a></div>
    <div class="stat-grid">
   <div class="stat"><span>Monthly rent roll</span><strong>₹{{o.totals.monthlyRentRoll|number:'1.0-0'}}</strong><small>{{o.totals.activeAgreements}} active · {{o.totals.occupiedProperties}}/{{o.totals.propertyCount}} occupied</small></div>
   <div class="stat"><span>Collected this month</span><strong class="ok">₹{{o.totals.collectedThisMonth|number:'1.0-0'}}</strong></div>
   <div class="stat"><span>Rent outstanding</span><strong>₹{{o.totals.rentOutstanding|number:'1.0-0'}}</strong><small class="warn" *ngIf="o.totals.rentOverdue>0">₹{{o.totals.rentOverdue|number:'1.0-0'}} overdue</small></div>
   <div class="stat"><span>Utility bills due</span><strong>₹{{o.totals.billsOutstanding|number:'1.0-0'}}</strong></div>
   <div class="stat"><span>Deposits held</span><strong>₹{{o.totals.depositHeld|number:'1.0-0'}}</strong></div>
   <div class="stat"><span>Commission due</span><strong>₹{{o.totals.commissionDue|number:'1.0-0'}}</strong><small>{{o.commissionPercent}}% rate</small></div>
   <div class="stat"><span>Stay commission</span><strong>₹{{o.stayCommission|number:'1.0-0'}}</strong><small>{{o.stayCommissionPercent}}% retained · {{o.confirmedStays}} confirmed stay{{o.confirmedStays===1?'':'s'}}</small></div>
   <div class="stat"><span>Stay payouts due</span><strong>₹{{o.stayPayoutPending|number:'1.0-0'}}</strong><small>Owner payout · not automated yet</small></div>
  </div>

  <div class="panel pad" *ngIf="o.premium">
   <h2>Property outlook <span class="chip PREMIUM">Premium</span></h2>
   <p class="muted">Occupancy and current rent reflect today. Scheduled tenancies show their start date; outstanding rent can include future invoices.</p>
   <div style="overflow:auto"><table class="data"><thead><tr><th>Property</th><th>Occupancy</th><th>Current rent</th><th>Collected this month</th><th>Rent outstanding</th><th>Bills due</th><th>Next due</th></tr></thead>
   <tbody><tr *ngFor="let row of o.outlook">
    <td><strong>{{row.title}}</strong><br><small>{{row.city}}{{row.listingStatus==='ACTIVE'?'':' · listing '+(row.listingStatus|lowercase)}}</small></td>
    <td><span class="chip" [ngClass]="row.occupancyStatus==='OCCUPIED'?'ACTIVE':row.occupancyStatus==='SCHEDULED'?'PENDING':row.occupancyStatus==='FOR_SALE'?'':'DRAFT'">{{row.occupancyStatus==='OCCUPIED'?'Occupied':row.occupancyStatus==='SCHEDULED'?'Scheduled':row.occupancyStatus==='FOR_SALE'?'For sale':'Vacant'}}</span><br><small *ngIf="row.tenantName">{{row.tenantName}}</small><br *ngIf="row.upcomingStartDate && !row.occupied"><small *ngIf="row.upcomingStartDate && !row.occupied">Starts {{row.upcomingStartDate}}</small></td>
    <ng-container *ngIf="row.occupancyStatus!=='FOR_SALE'; else saleCells">
    <td>₹{{row.monthlyRent|number:'1.0-0'}}<br><small *ngIf="row.upcomingStartDate && !row.occupied">₹{{row.upcomingRent|number:'1.0-0'}}/mo from {{row.upcomingStartDate}}</small></td>
    <td>₹{{row.collectedThisMonth|number:'1.0-0'}}</td>
    <td [ngClass]="row.rentOutstanding>0?'warn':''">₹{{row.rentOutstanding|number:'1.0-0'}}</td>
    <td [ngClass]="row.billsOutstanding>0?'warn':''">₹{{row.billsOutstanding|number:'1.0-0'}}</td>
    <td><small>{{row.nextDueDate || '—'}}</small></td>
    </ng-container>
    <ng-template #saleCells><td class="muted">—</td><td class="muted">—</td><td class="muted">—</td><td class="muted">—</td><td class="muted">—</td></ng-template>
   </tr></tbody></table></div>
   <p class="muted" *ngIf="!o.outlook.length">Add a property and activate an agreement to see its outlook.</p>
  </div>

  <div class="panel pad" *ngIf="o.premium">
   <h2>Collections trend <span class="chip PREMIUM">Premium</span></h2>
   <div class="chart-legend"><span><i class="legend-rent"></i>Rent collected</span><span><i class="legend-stay"></i>Stay revenue</span><small>Last 6 months</small></div>
   <div class="mini-chart"><div class="mini-col" *ngFor="let a of o.analytics"><div class="mini-bars"><span class="bar rent" [style.height.%]="barPct(a.rent)" [attr.title]="'Rent ₹'+a.rent"></span><span class="bar stay" [style.height.%]="barPct(a.stays)" [attr.title]="'Stays ₹'+a.stays"></span></div><small>{{a.month}}</small></div></div>
  </div>

  <div class="panel pad" *ngIf="o.premium">
   <h2>Short-stay payouts <span class="chip PREMIUM">Premium</span></h2>
   <p class="muted">Gross stay value {{o.stayGross|currency:'INR':'symbol':'1.0-0'}} · commission retained {{o.stayCommission|currency:'INR':'symbol':'1.0-0'}} at {{o.stayCommissionPercent}}%. Payouts are recorded but not transferred automatically in this build.</p>
   <div style="overflow:auto"><table class="data"><thead><tr><th>Stay</th><th>Guest</th><th>Nights</th><th>Gross</th><th>Commission</th><th>Your payout</th><th>Payout</th></tr></thead>
   <tbody><tr *ngFor="let s of stayRows">
    <td><strong>{{s.propertyTitle}}</strong><br><small>{{s.checkIn}} → {{s.checkOut}} · #{{s.bookingId}}</small></td>
    <td>{{s.guestName}}</td><td>{{s.nights}}</td>
    <td>₹{{s.total|number:'1.0-2'}}</td>
    <td>₹{{s.commission|number:'1.0-2'}}<br><small>{{s.commissionPercent}}%</small></td>
    <td><strong>₹{{s.ownerPayout|number:'1.0-2'}}</strong></td>
    <td><span class="chip" [ngClass]="s.payoutStatus==='PAID'?'ACTIVE':'PENDING'">{{s.payoutStatus}}</span></td>
   </tr></tbody></table></div>
   <p class="muted" *ngIf="!stayRows.length">No confirmed short stays yet.</p>
  </div>

  <div class="panel pad" *ngIf="!o.premium">
   <div class="split"><div><h2>See each property, not just the total.</h2><p>{{o.upsell}}</p></div><div><a class="btn" routerLink="/premium">Explore Premium · ₹{{o.premiumPricePerMonth|number:'1.0-0'}}/mo</a><p class="muted">Commission drops from {{o.freeCommissionPercent}}% to {{o.premiumCommissionPercent}}% on every signed agreement.</p></div></div>
  </div>

  <h2 style="margin-top:26px">My listings</h2>
  <p class="muted" *ngIf="!items.length">No listings yet. Add your first rental property.</p>
  <div class="grid"><div class="card" *ngFor="let p of items"><div class="card-body"><h3>{{p.title}}</h3><p>{{p.city}} · {{p.category==='RENT'?'For rent':'For sale'}} <span class="chip" [ngClass]="p.status==='ACTIVE'?'ACTIVE':'DRAFT'">{{p.status}}</span></p><strong>₹{{p.price|number}}<small *ngIf="p.category==='RENT'"> / month</small></strong><div class="actions"><button class="secondary" (click)="toggle(p)">{{p.status==='ACTIVE'?'Close listing':'Reactivate'}}</button><a class="btn secondary" [routerLink]="['/edit',p.id]">Edit listing & photos</a><a class="btn secondary" [routerLink]="['/calendar',p.id]">Calendar</a><a class="btn secondary" routerLink="/rentals">Agreement</a></div></div></div></div>
 </ng-container>

 <ng-container *ngIf="role!=='OWNER' && tenant as t">
  <div class="attention-banner" *ngIf="pendingAgreements.length"><div><strong>{{pendingAgreements.length}} agreement invitation{{pendingAgreements.length===1?'':'s'}} awaiting your review</strong><p>Review the terms before you accept or decline.</p></div><a class="btn" routerLink="/rentals">Review agreements</a></div>
    <p class="muted" *ngIf="!t.totals.activeRentals">You do not have an active tenancy yet. <a routerLink="/"><strong>Explore rentals</strong></a></p>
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
    <div class="list-row" *ngFor="let b of openBills"><div><strong>{{b.billType | titlecase}} bill</strong><p class="muted">{{b.propertyTitle}} · due {{b.dueDate}}</p></div><strong>₹{{b.amount|number:'1.0-0'}}</strong></div>
    <p class="muted" *ngIf="!openInvoices.length && !openBills.length">Everything is settled. Nice.</p>
   </div>
  </div>
 </ng-container>
</main>`})
export class DashboardComponent {
 http=inject(HttpClient);role=getRole()||'';items:Listing[]=[];owner?:OwnerDash;tenant?:TenantDash;ownerAgreements:Agreement[]=[];error='';bookings:SimulatedBooking[]=[];testBookings:RazorpayTestBooking[]=[];liveBookings:LiveBooking[]=[];pendingPayouts:PendingPayout[]=[];bookingNotice='';bookingError='';stayRows:StaySettlement[]=[];
 constructor(){this.load();}
 load(){
  this.http.get<SimulatedBooking[]>(`${api}/short-stays/simulated/bookings`).subscribe({next:x=>this.bookings=x,error:()=>this.bookings=[]});
  this.http.get<RazorpayTestBooking[]>(`${api}/sandbox/razorpay/short-stays/bookings`).subscribe({next:x=>this.testBookings=x,error:()=>this.testBookings=[]});
  this.http.get<LiveBooking[]>(`${api}/payments/bookings`).subscribe({next:x=>this.liveBookings=x,error:()=>this.liveBookings=[]});
  if(this.role==='OWNER'){
    this.http.get<PendingPayout[]>(`${api}/payouts/pending`).subscribe({next:x=>this.pendingPayouts=x,error:()=>this.pendingPayouts=[]});
    this.http.get<Listing[]>(`${api}/properties/mine`).subscribe({next:x=>this.items=x,error:()=>this.error='Log in with an OWNER account.'});
    this.http.get<Agreement[]>(`${api}/agreements`).subscribe({next:x=>this.ownerAgreements=x,error:()=>this.error='Could not load agreement requests.'});
   this.http.get<OwnerDash>(`${api}/dashboard/owner`).subscribe({next:x=>{this.owner=x;this.error='';if(x.premium)this.http.get<StaySettlement[]>(`${api}/dashboard/owner/stays`).subscribe({next:r=>this.stayRows=r,error:()=>this.stayRows=[]});},error:e=>this.error=e.error?.detail||'Could not load your dashboard.'});
  }else{
   this.http.get<TenantDash>(`${api}/dashboard/tenant`).subscribe({next:x=>{this.tenant=x;this.error=''},error:e=>this.error=e.error?.detail||'Please log in.'});
  }
 }
 cancelLive(b:LiveBooking){
  const owner=this.role==='OWNER';
  const message=owner?'Cancel this booking and refund the guest in full?':'Cancel your stay? The refund follows the cancellation terms you accepted.';
  if(!window.confirm(message))return;
  this.http.post<{amountPaise:number;kind:string;status:string}>(`${api}/short-stays/${b.bookingId}/cancel`,{reason:owner?'Owner cancellation':'Guest cancellation'}).subscribe({
   next:r=>{this.bookingNotice=`Refund requested: ₹${(r.amountPaise/100).toFixed(2)} (${r.kind}, ${r.status.toLowerCase()}). It will appear on the original payment method after the provider processes it.`;this.bookingError='';this.load()},
   error:e=>this.bookingError=e.error?.detail||'Could not request the refund.'});
 }
 cancelBooking(b:SimulatedBooking){if(!window.confirm('Cancel this simulated booking? The refund is simulated; no money will be transferred.'))return;this.http.post<SimulatedBooking>(`${api}/short-stays/simulated/bookings/${b.id}/cancel`,{}).subscribe({next:r=>{this.bookingNotice=`Booking cancelled. Simulated refund: ₹${r.simulatedRefundAmount ?? 0}. No money was transferred.`;this.bookingError='';this.load()},error:e=>this.bookingError=e.error?.detail||'Could not cancel this booking.'});}
 get pendingAgreements():Agreement[]{return this.tenant?.agreements.filter(a=>a.status==='PENDING_TENANT')||[]}
 get ownerRequests():Agreement[]{return this.ownerAgreements.filter(a=>a.status==='PENDING_OWNER')}
 get activeRentals():Agreement[]{return this.tenant?.agreements.filter(a=>a.status==='ACTIVE')||[]}
 get openInvoices():Invoice[]{return this.tenant?.invoices.filter(i=>i.balance>0&&i.status!=='VOID')||[]}
 get openBills():Bill[]{return this.tenant?.bills.filter(b=>b.status==='UNPAID')||[]}
 barPct(value:number):number{const values=(this.owner?.analytics||[]).flatMap(a=>[a.rent,a.stays]);const max=Math.max(1,...values);return Math.max(3,Math.round((value/max)*100));}
 toggle(p:Listing){this.http.patch(`${api}/properties/${p.id}/status`,{status:p.status==='ACTIVE'?'CLOSED':'ACTIVE'}).subscribe(()=>this.load())}
}
@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`<main class="wrap narrow"><a routerLink="/dashboard">← Dashboard</a><h1>{{id ? 'Edit property' : 'List a property'}}</h1><form class="panel form" (ngSubmit)="save()"><input name="title" [(ngModel)]="p.title" placeholder="Property title" required><textarea name="description" [(ngModel)]="p.description" placeholder="Description" required></textarea><input name="city" [(ngModel)]="p.city" placeholder="City" required><input name="locality" [(ngModel)]="p.locality" placeholder="Locality"><input name="state" [(ngModel)]="p.state" placeholder="State"><select name="category" [(ngModel)]="p.category"><option>RENT</option><option>SALE</option></select><select name="propertyType" [(ngModel)]="p.propertyType"><option>APARTMENT</option><option>HOUSE</option><option>ROOM</option><option>PLOT</option></select><input name="price" [(ngModel)]="p.price" type="number" min="1" placeholder="Price in INR" required><input name="areaSqft" [(ngModel)]="p.areaSqft" type="number" placeholder="Area (sq ft)">
<div *ngIf="p.category==='RENT'" class="availability-fields"><label class="field-label" for="stayType">Stay type</label><select id="stayType" name="stayType" [(ngModel)]="p.stayType"><option value="UNSPECIFIED">Not specified</option><option value="SHORT_TERM">Short-term stays</option><option value="LONG_TERM">Long-term stays</option><option value="BOTH">Short and long term</option></select><label class="field-label" for="securityDeposit">Security deposit (₹)</label><input id="securityDeposit" name="securityDeposit" type="number" min="0" step="0.01" [(ngModel)]="p.securityDeposit" placeholder="Enter 0 if no deposit"><label class="field-label" for="rentalConditions">Owner conditions</label><textarea id="rentalConditions" name="rentalConditions" [(ngModel)]="p.rentalConditions" maxlength="2000" placeholder="Pets, occupancy, maintenance and other conditions"></textarea><div class="form-grid"><div><label class="field-label" for="availableFrom">Available from</label><input id="availableFrom" name="availableFrom" type="date" [(ngModel)]="p.availableFrom"></div><div><label class="field-label" for="availableUntil">Available through (inclusive)</label><input id="availableUntil" name="availableUntil" type="date" [(ngModel)]="p.availableUntil"></div></div><p class="muted">Set stay type and deposit to accept direct requests. Set both dates to appear in date-filtered searches.</p></div>
<div *ngIf="p.category==='RENT' && p.propertyType!=='PLOT' && (p.stayType==='SHORT_TERM' || p.stayType==='BOTH')"><label class="field-label" for="nightlyRate">Short-stay nightly rate (₹)</label><input id="nightlyRate" name="nightlyRate" type="number" min="0.01" step="0.01" [(ngModel)]="p.nightlyRate" placeholder="Price per night"><p class="muted">Separate from monthly rent. Instant booking is not yet available.</p></div>
<fieldset class="pin-fields"><legend>Map pin (optional)</legend><p class="muted">Without a pin, distance search places the listing at the centre of its locality or city. Add one for "near me" results to be exact.</p>
<div class="pin-row"><label>Latitude<input name="latitude" type="number" step="0.0001" min="6" max="37" [(ngModel)]="p.latitude" placeholder="10.0159"></label><label>Longitude<input name="longitude" type="number" step="0.0001" min="68" max="98" [(ngModel)]="p.longitude" placeholder="76.3419"></label>
<button type="button" class="secondary" (click)="pinHere()">Use my location</button><button type="button" class="link" *ngIf="p.latitude!=null||p.longitude!=null" (click)="p.latitude=null;p.longitude=null">Remove pin</button></div><p class="muted" *ngIf="pinNote">{{pinNote}}</p></fieldset>
<label class="field-label">Property photos</label>
<div class="upload-box"><input type="file" accept="image/jpeg,image/png,image/webp,image/gif" multiple (change)="onFiles($event)" [disabled]="uploading"><p class="muted">Upload up to 10 photos (JPG, PNG, WebP or GIF, max 8 MB each). The first photo becomes the cover.</p><p *ngIf="uploading" class="notice">Uploading photos…</p><p *ngIf="uploadError" class="error">{{uploadError}}</p><div class="thumb-row" *ngIf="imageUrls.length"><div *ngFor="let img of imageUrls; let i=index"><img [src]="img" alt="Property photo" width="96" height="68" style="object-fit:cover"><div><button type="button" (click)="cover(i)" [disabled]="i===0">{{i===0 ? 'Cover' : 'Set cover'}}</button><button type="button" (click)="remove(i)">Remove</button></div></div></div></div>
<label class="field-label">Or paste an image URL</label><input name="imageUrl" [(ngModel)]="p.imageUrl" placeholder="https://... (optional if you uploaded photos)">
<button [disabled]="uploading || loading">{{id ? 'Save changes' : 'Publish listing'}}</button><p class="error">{{error}}</p></form></main>`})
export class NewPropertyComponent {
 http=inject(HttpClient);router=inject(Router);route=inject(ActivatedRoute);id=this.route.snapshot.paramMap.get('id');loading=false;error='';uploadError='';uploading=false;imageUrls:string[]=[];
 p={title:'',description:'',city:'',locality:'',state:'Kerala',category:'RENT',propertyType:'APARTMENT',price:0,areaSqft:0,imageUrl:'',stayType:'UNSPECIFIED',availableFrom:'',availableUntil:'',securityDeposit:null as number|null,rentalConditions:'',nightlyRate:null as number|null,latitude:null as number|null,longitude:null as number|null};
 pinNote='';
 pinHere(){if(!navigator.geolocation){this.pinNote='Your browser cannot share its location.';return;}this.pinNote='Finding you…';
  navigator.geolocation.getCurrentPosition(pos=>{this.p.latitude=+pos.coords.latitude.toFixed(5);this.p.longitude=+pos.coords.longitude.toFixed(5);this.pinNote='Pinned where you are now. Only do this while standing at the property.';},()=>this.pinNote='Location was not shared. Type the coordinates instead.',{timeout:10000});}
 constructor(){if(this.id){this.loading=true;this.http.get<Listing>(`${api}/properties/mine/${this.id}`).subscribe({next:x=>{this.p={title:x.title,description:x.description,city:x.city,locality:x.locality||'',state:x.state,category:x.category,propertyType:x.propertyType,price:x.price,areaSqft:x.areaSqft,imageUrl:'',stayType:x.stayType||'UNSPECIFIED',availableFrom:x.availableFrom||'',availableUntil:x.availableUntil||'',securityDeposit:x.securityDeposit??null,rentalConditions:x.rentalConditions||'',nightlyRate:x.nightlyRate??null,latitude:x.locationPinned?x.latitude??null:null,longitude:x.locationPinned?x.longitude??null:null};this.imageUrls=x.images?.length?[...x.images]:(x.imageUrl?[x.imageUrl]:[]);this.loading=false},error:e=>{this.error=e.error?.detail||'Could not load listing.';this.loading=false}})}}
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
  if((this.p.latitude==null)!==(this.p.longitude==null)){this.error='Give both latitude and longitude for the map pin, or remove it.';return;}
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
<main class="wrap narrow"><a routerLink="/dashboard">← Home</a><div class="page-intro"><h1>{{property?.title || 'Property calendar'}}</h1><p class="muted">Blocked dates, temporary holds, short-stay bookings and active agreements in one availability view. All dates are inclusive.</p></div><p class="error" *ngIf="error" role="alert">{{error}}</p><p class="notice" *ngIf="notice">{{notice}}</p>
<div class="calendar-forms"><section class="panel pad"><h2>Block dates</h2><p class="muted">Maintenance, personal use or any dates you do not want booked.</p><form class="form calendar-form" (ngSubmit)="block()"><div><label for="blockStart">From</label><input id="blockStart" name="blockStart" type="date" [(ngModel)]="start" required></div><div><label for="blockEnd">Through (inclusive)</label><input id="blockEnd" name="blockEnd" type="date" [(ngModel)]="end" required></div><button class="form-submit" [disabled]="busy">Block dates</button></form></section>
<section class="panel pad" *ngIf="holdable.length"><h2>Hold dates</h2><p class="muted">For draft or pending agreements only. Holds expire automatically.</p><form class="form calendar-form" (ngSubmit)="hold()"><div class="span-2"><label for="agreement">Agreement</label><select id="agreement" name="agreement" [(ngModel)]="agreementId" required><option [ngValue]="null">Choose an agreement</option><option *ngFor="let a of holdable" [ngValue]="a.id">{{a.tenantName}} · {{a.startDate|date:'d MMM'}} – {{a.endDate|date:'d MMM yyyy'}} · {{a.status}}</option></select></div><div><label for="hours">Hold for (hours, 1–168)</label><input id="hours" name="hours" type="number" min="1" max="168" [(ngModel)]="hours" required></div><button class="inline-submit" [disabled]="busy || !agreementId">Create hold</button></form></section></div>
<p class="muted calendar-hint" *ngIf="!holdable.length">Holds are only for draft or pending agreements. Active agreements already reserve their dates.</p>
<section class="panel pad calendar-entries"><h2>Calendar entries</h2><p class="muted">Agreements and bookings reserve dates automatically. Only blocks and holds can be removed here.</p><div class="list-row" *ngFor="let e of entries"><div><strong>{{e.kind==='AGREEMENT'?'Active agreement':e.kind==='BLOCK'?'Owner block':e.kind==='SHORT_STAY_BOOKING'?'Short-stay booking':e.kind==='SHORT_STAY_HOLD'?'Checkout hold':'Temporary hold'}}</strong> <span class="chip" [ngClass]="e.status">{{e.status}}</span><p>{{e.startDate}} → {{e.endDate || 'Open-ended'}} <span *ngIf="e.agreementId">· Agreement #{{e.agreementId}}</span></p><small *ngIf="e.expiresAt">Expires {{e.expiresAt|date:'medium'}}</small></div><button *ngIf="(e.kind==='BLOCK'||e.kind==='HOLD') && e.status==='ACTIVE'" class="secondary" (click)="cancel(e)" [disabled]="busy">Remove</button></div><p class="muted" *ngIf="!entries.length">No entries for this property.</p></section></main>`})
export class CalendarComponent {
 http=inject(HttpClient);route=inject(ActivatedRoute);id=this.route.snapshot.paramMap.get('id');property?:Listing;entries:CalendarEntry[]=[];agreements:Agreement[]=[];start='';end='';agreementId:number|null=null;hours=24;busy=false;error='';notice='';
 constructor(){this.load()}
 get holdable(){return this.agreements.filter(a=>a.propertyId===Number(this.id)&&(a.status==='DRAFT'||a.status==='PENDING_TENANT'||a.status==='PENDING_OWNER')&&a.endDate)}
 load(){this.http.get<Listing>(`${api}/properties/mine/${this.id}`).subscribe({next:p=>this.property=p,error:e=>this.error=e.error?.detail||'Unable to load property.'});this.http.get<CalendarEntry[]>(`${api}/properties/${this.id}/calendar`).subscribe({next:x=>this.entries=x,error:e=>this.error=e.error?.detail||'Unable to load calendar.'});this.http.get<Agreement[]>(`${api}/agreements`).subscribe({next:x=>this.agreements=x,error:e=>this.error=e.error?.detail||'Unable to load agreements.'})}
 block(){if(!this.start||!this.end||this.end<this.start){this.error='Choose a valid start and end date.';return}this.action(`${api}/properties/${this.id}/calendar/blocks`,{startDate:this.start,endDate:this.end},'Dates blocked.')}
 hold(){if(!this.agreementId||this.hours<1||this.hours>168){this.error='Choose an agreement and a hold length from 1 to 168 hours.';return}this.action(`${api}/properties/${this.id}/calendar/holds`,{agreementId:this.agreementId,hours:this.hours},'Temporary hold created.')}
 action(url:string,body:object,notice:string){this.busy=true;this.http.post(url,body).subscribe({next:()=>{this.busy=false;this.error='';this.notice=notice;this.load()},error:e=>{this.busy=false;this.error=e.error?.detail||'Could not update calendar.'}})}
 cancel(e:CalendarEntry){this.busy=true;this.http.delete(`${api}/properties/${this.id}/calendar/blocks/${e.id}`).subscribe({next:()=>{this.busy=false;this.error='';this.notice='Calendar entry removed.';this.load()},error:err=>{this.busy=false;this.error=err.error?.detail||'Could not remove calendar entry.'}})}
}
interface Enquiry {id:number;propertyId:number;propertyTitle:string;propertyCategory:string;propertyStatus:string;senderName:string;senderEmail:string;message:string;createdAt:string}
interface ConversationMessage {id:number;senderName:string;body:string;createdAt:string;mine:boolean}
@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`
<main class="wrap messages-page"><div class="page-intro"><h1>Messages</h1><p class="muted">Discuss availability and terms before preparing an agreement.</p></div>
<p class="error" *ngIf="error" role="alert">{{error}}</p>
<div class="message-layout panel"><aside class="conversation-list" aria-label="Conversations"><h2>{{role==='OWNER'?'Received enquiries':'Sent enquiries'}}</h2><p class="muted" *ngIf="!items.length">No enquiries yet. {{role==='OWNER'?'New enquiries will appear here.':'Explore a listing and send an enquiry to get started.'}}</p>
<button type="button" class="conversation-item" *ngFor="let e of items" [class.selected]="selected?.id===e.id" (click)="select(e)" [attr.aria-pressed]="selected?.id===e.id"><strong>{{e.propertyTitle}}</strong><small>{{role==='OWNER'?e.senderName:'Your enquiry'}} · {{e.createdAt|date:'mediumDate'}}</small><span>{{e.message}}</span></button></aside>
<section class="conversation" *ngIf="selected as e; else chooseConversation"><div class="conversation-header"><div><h2>{{e.propertyTitle}}</h2><p class="muted">{{role==='OWNER'?'Conversation with '+e.senderName:'Conversation with the property owner'}}</p></div><div class="actions"><button type="button" class="secondary" (click)="refresh()" [disabled]="loading">Refresh</button><a *ngIf="role==='OWNER' && e.propertyCategory==='RENT' && e.propertyStatus==='ACTIVE'" class="btn" routerLink="/rentals" [queryParams]="{enquiryId:e.id}">Prepare agreement</a></div></div>
<p class="muted" *ngIf="role==='OWNER' && (e.propertyCategory!=='RENT' || e.propertyStatus!=='ACTIVE')">Agreements require an active rental listing.</p>
<div class="message-history" aria-live="polite"><div class="message-bubble" [class.mine]="role!=='OWNER'"><small>{{e.senderName}} · {{e.createdAt|date:'medium'}}</small><p>{{e.message}}</p></div><div class="message-bubble" *ngFor="let m of messages" [class.mine]="m.mine"><small>{{m.mine?'You':m.senderName}} · {{m.createdAt|date:'medium'}}</small><p>{{m.body}}</p></div><p *ngIf="loading" class="muted">Loading conversation…</p></div>
<form class="message-compose" (ngSubmit)="send()"><label for="reply">Your message</label><textarea id="reply" name="reply" [(ngModel)]="reply" maxlength="2000" placeholder="Ask about rent, deposit, dates or other terms…" required></textarea><div class="compose-actions"><small class="muted">Messages do not change agreement terms or create a binding agreement.</small><button type="submit" [disabled]="sending || !reply.trim()">{{sending?'Sending…':'Send message'}}</button></div></form></section>
<ng-template #chooseConversation><section class="conversation empty-conversation"><h2>Choose a conversation</h2><p class="muted">Select an enquiry to read and discuss the details.</p></section></ng-template></div></main>`})
export class EnquiriesComponent {
 http=inject(HttpClient);role=getRole();items:Enquiry[]=[];selected?:Enquiry;messages:ConversationMessage[]=[];reply='';error='';loading=false;sending=false;
 constructor(){this.http.get<Enquiry[]>(`${api}/enquiries/${this.role==='OWNER'?'received':'sent'}`).subscribe({next:x=>this.items=x,error:e=>this.error=e.error?.detail||'Please log in.'})}
 select(e:Enquiry){this.selected=e;this.messages=[];this.reply='';this.error='';this.refresh()}
 refresh(){if(!this.selected)return;const id=this.selected.id;this.loading=true;this.http.get<ConversationMessage[]>(`${api}/enquiries/${id}/messages`).subscribe({next:x=>{if(this.selected?.id===id){this.messages=x;this.loading=false}},error:e=>{if(this.selected?.id===id){this.error=e.error?.detail||'Could not load messages.';this.loading=false}}})}
 send(){if(!this.selected||!this.reply.trim()||this.sending)return;const id=this.selected.id;const body=this.reply.trim();this.sending=true;this.error='';this.http.post<ConversationMessage>(`${api}/enquiries/${id}/messages`,{body}).subscribe({next:()=>{this.sending=false;if(this.selected?.id===id){this.reply='';this.refresh()}},error:e=>{this.sending=false;this.error=e.error?.detail||'Could not send your message.'}})}
}
export const routes:Routes=[{path:'',component:HomeComponent},{path:'property/:id',component:DetailComponent},{path:'login',component:AuthComponent},{path:'dashboard',component:DashboardComponent},{path:'new',component:NewPropertyComponent},{path:'edit/:id',component:NewPropertyComponent},{path:'calendar/:id',component:CalendarComponent},{path:'rentals',component:RentalsComponent},{path:'invoices',component:InvoicesComponent},{path:'bills',component:BillsComponent},{path:'payments',component:PaymentsComponent},{path:'premium',component:PremiumComponent},{path:'insights',component:InsightsComponent},{path:'admin',component:AdminComponent},{path:'deposits',component:DepositsComponent},{path:'reports',component:ReportsComponent},{path:'documents',component:DocumentsComponent},{path:'maintenance',component:MaintenanceComponent},{path:'messages',component:EnquiriesComponent},{path:'verify',component:VerifyComponent},{path:'verify/:code',component:VerifyComponent},{path:'enquiries',redirectTo:'messages',pathMatch:'full'},{path:'**',redirectTo:''}];