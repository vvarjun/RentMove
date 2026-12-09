import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { ActivatedRoute, RouterLink } from '@angular/router';

const api = '/api';

export interface Verified {
  code: string; status: string; signatureMode: string; sandbox: boolean; legalNotice: string;
  propertyTitle: string; propertyCity: string; startDate: string; endDate: string;
  ownerName: string; tenantName: string; signedAt?: string; lastAuditAt?: string;
  estampCertificate?: string; estampState?: string; estampStatus?: string;
  documentSha256?: string; monthlyRent: number;
}

@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`
<main class="wrap narrow verify-page">
 <a routerLink="/" class="verify-back">← RentMove</a>
 <p class="eyebrow">RENTMOVE VERIFICATION</p>
 <h1>Agreement verification</h1>
 <p class="muted">Check a code printed on a RentMove e-signed agreement. Personal data is masked and no documents are served here.</p>
 <form class="verify-form" (ngSubmit)="lookup()"><input [(ngModel)]="code" name="code" placeholder="RM-XXXXXXXXXX" aria-label="Verification code" autocomplete="off"><button type="submit" [disabled]="loading">{{loading?'Checking…':'Verify'}}</button></form>
 <p class="error" *ngIf="error" role="alert">{{error}}</p>
 <article class="verify-card" *ngIf="v">
  <div class="verify-head">
   <span class="verify-seal" aria-hidden="true">✓</span>
   <div><p class="eyebrow">RECORD FOUND</p><h2>{{v.propertyTitle}}</h2><p class="muted">{{v.propertyCity}} · {{v.startDate}} → {{v.endDate}}</p></div>
   <span class="chip" [ngClass]="v.status">{{v.status}}</span>
  </div>
  <p class="notice" *ngIf="v.sandbox"><strong>SANDBOX RECORD.</strong> {{v.legalNotice}}</p>
  <div class="detail-rows">
   <div><span>Verification code</span><strong>{{v.code}}</strong></div>
   <div><span>Owner / tenant</span><strong>{{v.ownerName}} / {{v.tenantName}}</strong></div>
   <div><span>Monthly rent</span><strong>₹{{v.monthlyRent|number:'1.0-0'}}</strong></div>
   <div><span>Signed</span><strong>{{v.signedAt ? (v.signedAt|date:'medium') : 'Not signed'}}</strong></div>
   <div><span>E-stamp</span><strong>{{v.estampCertificate || 'Not recorded'}}<ng-container *ngIf="v.estampState"> · {{v.estampState}}</ng-container><ng-container *ngIf="v.estampStatus"> · {{v.estampStatus}}</ng-container></strong></div>
   <div><span>Document SHA-256</span><strong class="hash">{{v.documentSha256 || 'Not recorded'}}</strong></div>
  </div>
  <p class="muted">This page confirms what RentMove recorded. It is not a government registry and, for sandbox records, is not proof of a legally executed contract.</p>
 </article>
 <div class="verify-help" *ngIf="!v && !error">
  <p class="muted">Where to find the code: open <strong>Agreements → Signed copy</strong> in your RentMove account. All verification codes start with <code>RM-</code>.</p>
 </div>
</main>`})
export class VerifyComponent {
 http=inject(HttpClient);route=inject(ActivatedRoute);
 code=this.route.snapshot.paramMap.get('code')||'';v?:Verified;error='';loading=false;
 constructor(){if(this.code)this.lookup();}
 lookup(){
  const code=(this.code||'').trim().toUpperCase();
  if(!/^RM-[A-Z0-9]{6,20}$/.test(code)){this.error='Enter a verification code such as RM-1A2B3C4D5E.';this.v=undefined;return;}
  this.loading=true;this.error='';
  this.http.get<Verified>(`${api}/verify/${encodeURIComponent(code)}`).subscribe({
   next:v=>{this.v=v;this.loading=false;this.code=v.code;},
   error:e=>{this.v=undefined;this.loading=false;this.error=e.status===404?'No agreement matches that code. Check it against the signed PDF.':(e.error?.detail||'Could not verify that code.');}
  });
 }
}
