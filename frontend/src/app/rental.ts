import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { getName, getRole } from './session';

declare const Razorpay: any;
const api = '/api';
const role = () => getRole();
const message = (e: any, fallback: string) => e?.error?.detail || e?.error?.message || e?.error?.title || fallback;
const elevenMonthEnd = (iso: string) => {
  const [y, m, d] = iso.split('-').map(Number);
  const target = m - 1 + 11;
  const year = y + Math.floor(target / 12); const month = target % 12;
  const last = new Date(year, month + 1, 0).getDate();
  const end = new Date(year, month, Math.min(d, last)); end.setDate(end.getDate() - 1);
  return `${end.getFullYear()}-${String(end.getMonth() + 1).padStart(2, '0')}-${String(end.getDate()).padStart(2, '0')}`;
};

export interface Agreement {
  id: number; propertyId: number; propertyTitle: string; city: string; ownerName: string; ownerEmail: string;
  tenantName: string; tenantEmail: string; status: string; termType: string; rentAmount: number; depositAmount: number;
  billingDay: number; startDate: string; endDate?: string; commissionPercent: number; commissionAmount: number;
  commissionStatus: string; autoDebitEnabled: boolean; mandateMethod?: string; mandateReference?: string; notes?: string;
  ownerTermsSnapshot?:string; tenantRequests?:string; tenantTermsAcceptedAt?:string;
  createdAt: string; signedAt?: string; terminatedAt?: string; signatureMode?:string; verificationCode?:string;
  state?: string; stampDuty?: StampDuty; terms?: TenancyTerms;
}
export interface TenancyTerms {
  lateFeeType: string; lateFeeValue: number; lateFeeGraceDays: number; lateFeeText: string; noticeDays: number;
  noticeGivenAt?: string; noticeGivenBy?: string; noticeReason?: string; moveOutDate?: string; originalEndDate?: string;
  earliestMoveOut: string;
}
export interface StampDuty {
  state: string; kerala: boolean; termDays?: number; band?: string; duty?: number; basis?: string;
  valuePercent?: number; minimumDuty?: number; registrationCompulsory: boolean; advice: string;
}
export interface EsignSigner {role:string;name:string;aadhaarLast4:string;status:string;signedAt?:string;otpExpiresAt?:string;canSign:boolean}
export interface EsignStatus {
  mode:string;provider:string;providerLabel:string;sandbox:boolean;legallyBinding:boolean;notice:string;
  canSign:boolean;signerRole:string;bothSigned:boolean;signers:EsignSigner[];
  estamp?:{certificateNumber:string;state:string;dutyAmount:number;issuedAt:string;status:string;mode:string};
  verificationCode?:string;document?:{id:number;sha256:string;uploadedAt:string;ownerConfirmedAt?:string;tenantConfirmedAt?:string};
}
export interface Renewal {
  id: number; agreementId: number; propertyId: number; propertyTitle: string; tenantName: string; ownerName: string;
  requestedBy: string; requestedByName: string; status: string; note?: string; proposedStart: string; proposedEnd: string;
  newAgreementId?: number; createdAt: string; decidedAt?: string; decidedByName?: string;
}
export interface Invoice {
  id: number; invoiceNumber: string; agreementId: number; propertyId: number; propertyTitle: string; tenantName: string;
  tenantEmail: string; ownerName: string; periodStart: string; periodEnd: string; dueDate: string; amount: number;
  amountPaid: number; balance: number; status: string; overdue: boolean; paidAt?: string; createdAt: string;
  lastReminderAt?: string; remindersEnabled: boolean; lateFee: number; lateFeeAppliedOn?: string;
}
export interface Bill {
  id: number; agreementId: number; propertyId: number; propertyTitle: string; billType: string; provider?: string;
  billNumber?: string; periodStart: string; periodEnd: string; dueDate: string; amount: number; status: string;
  overdue: boolean; tenantName: string; tenantEmail: string; ownerName: string; note?: string; paidAt?: string; createdAt: string;
}
export interface Payment {
  id: number; type: string; invoiceId?: number; invoiceNumber?: string; billId?: number; billType?: string;
  agreementId?: number; propertyTitle: string; subscriptionId?: number; payerName: string; payeeName?: string;
  amount: number; method: string; reference: string; status: string; paidAt: string; note?: string; direction: string;
}
export interface Plan {
  plan: string; status: string; premium: boolean; price: number; startedAt?: string; expiresAt?: string;
  freeCommissionPercent: number; premiumCommissionPercent: number; premiumPricePerMonth: number; premiumDays: number;
  stayFreeCommissionPercent: number; stayPremiumCommissionPercent: number;
}
interface PropertyOption { id: number; title: string; city: string; state?: string; category: string; status: string; }
interface ReceivedEnquiry {id:number;propertyId:number;propertyCategory:string;propertyStatus:string;senderEmail:string}

@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`
<main class="wrap">
 <div class="section-head"><div><h1>Agreements</h1><p class="muted">{{owner?'Create and manage tenancy agreements.':'Review invitations, terms and active agreements.'}}</p></div><a *ngIf="owner" class="btn" routerLink="/dashboard">Dashboard</a></div>
 <p class="notice" *ngIf="notice">{{notice}}</p><p class="error" *ngIf="error">{{error}}</p>
 <p class="muted">Long-term agreements are 11-month fixed terms. Renewal is by request and mutual approval only; each new term needs a fresh agreement and applicable stamp duty. Nothing renews automatically. <strong>Sandbox only:</strong> online Aadhaar-style signing and e-stamping are demonstrations — not legally binding. A licensed eSign ASP and a real e-stamp purchase are required before use with real parties.</p>

 <section class="panel pad agreement-create" *ngIf="owner">
  <div class="section-head">
   <div>
    <h2>New agreement</h2>
    <p class="muted">Long-term tenancy only. The tenant must already have a RentMove account.</p>
   </div>
   <span class="chip ACTIVE">11-month fixed term</span>
  </div>
  <p class="notice" *ngIf="fromEnquiry">Prepared from an enquiry. Check the property, tenant and terms before creating the draft — the tenant still has to accept it.</p>
  <div class="form-grid agreement-form">
   <div>
    <label for="agreementProperty">Property</label>
    <select id="agreementProperty" [(ngModel)]="form.propertyId" (ngModelChange)="refreshDuty()">
     <option [ngValue]="null">Select an active rental</option>
     <option *ngFor="let p of properties" [ngValue]="p.id">{{p.title}}</option>
    </select>
    <small class="field-hint" *ngIf="!properties.length">No active rental listings. Publish or reopen one first.</small>
   </div>
   <div>
    <label for="agreementTenant">Tenant email</label>
    <input id="agreementTenant" [(ngModel)]="form.tenantEmail" placeholder="tenant@example.com" autocomplete="off">
   </div>
   <div>
    <label for="agreementRent">Monthly rent (₹)</label>
    <input id="agreementRent" type="number" min="1" [(ngModel)]="form.rentAmount" placeholder="25000">
   </div>
   <div>
    <label for="agreementDeposit">Security deposit (₹)</label>
    <input id="agreementDeposit" type="number" min="0" [(ngModel)]="form.depositAmount" placeholder="Optional">
   </div>
   <div>
    <label for="agreementStart">Start date</label>
    <input id="agreementStart" type="date" [(ngModel)]="form.startDate" (ngModelChange)="onStartChange()">
   </div>
   <div>
    <label for="agreementEnd">End date</label>
    <input id="agreementEnd" type="date" [min]="form.startDate" [max]="form.startDate?elevenMonthEnd(form.startDate):''" [(ngModel)]="form.endDate" (ngModelChange)="endAuto=false;refreshDuty()">
    <small class="field-hint" *ngIf="form.startDate">Latest allowed: {{elevenMonthEnd(form.startDate)}}</small>
    <small class="field-hint" *ngIf="formDuty as d" [title]="d.basis || ''">Stamp duty: <strong>{{dutyText(d)}}</strong><span *ngIf="d.kerala && d.duty!=null"> (term under one year; registration optional)</span></small>
   </div>
   <div>
    <label for="agreementBillingDay">Billing day</label>
    <input id="agreementBillingDay" type="number" min="1" max="28" [(ngModel)]="form.billingDay">
    <small class="field-hint">Charged on this day each month.</small>
   </div>
   <div>
    <label for="agreementLateFee">Late fee</label>
    <select id="agreementLateFee" [(ngModel)]="form.lateFeeType"><option value="NONE">None</option><option value="FLAT">Fixed amount (₹)</option><option value="PERCENT">% of rent</option></select>
    <small class="field-hint">Charged once if rent is still unpaid after the grace period. At most 10% of rent.</small>
   </div>
   <div *ngIf="form.lateFeeType!=='NONE'">
    <label for="agreementLateFeeValue">{{form.lateFeeType==='FLAT'?'Late fee (₹)':'Late fee (%)'}}</label>
    <input id="agreementLateFeeValue" type="number" min="1" [max]="form.lateFeeType==='FLAT'?(form.rentAmount||0)/10:10" [(ngModel)]="form.lateFeeValue">
   </div>
   <div *ngIf="form.lateFeeType!=='NONE'">
    <label for="agreementGrace">Grace period (days)</label>
    <input id="agreementGrace" type="number" min="0" max="30" [(ngModel)]="form.lateFeeGraceDays">
   </div>
   <div>
    <label for="agreementNotice">Notice period (days)</label>
    <input id="agreementNotice" type="number" min="0" max="90" [(ngModel)]="form.noticeDays">
    <small class="field-hint">Either party can end the tenancy early with this much notice.</small>
   </div>
  </div>
  <details class="agreement-notes">
   <summary>Add notes for the tenant (optional)</summary>
   <textarea [(ngModel)]="form.notes" placeholder="Deposit terms, notice period, house rules…"></textarea>
  </details>
  <div class="agreement-create-actions">
   <p class="muted">Rent invoices start when the tenant accepts. Platform commission is charged to you once at that point.
    <span *ngIf="form.startDate">Term: {{form.startDate|date:'mediumDate'}} → {{form.endDate ? (form.endDate|date:'mediumDate') : 'choose an end date'}}</span></p>
   <button (click)="create()" [disabled]="!canCreate">Create draft</button>
  </div>
 </section>

 <div class="toolbar" *ngIf="!owner && agreements.length" style="margin:18px 0">
  <span class="muted">Auto-debit mandate:</span>
  <select [(ngModel)]="mandateMethod" style="max-width:220px"><option value="UPI_AUTOPAY">UPI AutoPay</option><option value="ENACH">eNACH bank mandate</option><option value="CARD_MANDATE">Card mandate</option></select>
 </div>

  <div class="agreement-stats" *ngIf="agreements.length">
   <div class="agreement-stat"><span>Active</span><strong>{{statusCount('ACTIVE')}}</strong></div>
   <div class="agreement-stat"><span>Awaiting action</span><strong>{{pendingCount}}</strong></div>
   <div class="agreement-stat"><span>Closed</span><strong>{{closedCount}}</strong></div>
   <div class="agreement-stat"><span>Total agreements</span><strong>{{agreements.length}}</strong></div>
  </div>
  <div class="agreement-tabs" *ngIf="agreements.length" role="tablist" aria-label="Filter agreements">
   <button type="button" *ngFor="let t of agreementTabs" [class.active]="filter===t.key" [attr.aria-selected]="filter===t.key" (click)="filter=t.key">{{t.label}}</button>
  </div>

  <div class="home-empty-state" *ngIf="!filteredAgreements.length">
   <span class="empty-icon" aria-hidden="true">▤</span>
   <strong>{{agreements.length?'No agreements in this view.':'No agreements yet.'}}</strong>
   <p>{{agreements.length?'Choose another filter above.':(owner?'Create a draft agreement above, or prepare one from a tenant enquiry.':'When a property owner sends you an agreement or you request a stay, it will appear here.')}}</p>
  </div>

  <div class="agreement-list" *ngIf="filteredAgreements.length">
   <article class="agreement-card" *ngFor="let a of filteredAgreements">
    <header class="agreement-card-top">
     <div class="agreement-card-main">
      <p class="agreement-kicker">{{a.termType==='SHORT_TERM'?'Short term':'Long term'}} · Agreement #{{a.id}}</p>
      <h2>{{a.propertyTitle}}</h2>
      <p class="muted">{{a.city}} · {{a.startDate}} → {{a.endDate || 'open'}}</p>
     </div>
     <div class="agreement-card-side">
      <span class="chip" [ngClass]="a.status">{{a.status.replace('_',' ')}}</span>
      <strong>₹{{a.rentAmount|number:'1.0-0'}}<small> / month</small></strong>
      <small>Deposit ₹{{a.depositAmount|number:'1.0-0'}}</small>
     </div>
    </header>

    <div class="agreement-card-body">
     <div class="agreement-party">
      <span class="party-avatar" aria-hidden="true">{{(owner?a.tenantName:a.ownerName)||'?'|slice:0:1}}</span>
      <div><small>{{owner?'Tenant':'Owner'}}</small><strong>{{owner?a.tenantName:a.ownerName}}</strong><small>{{owner?a.tenantEmail:a.ownerEmail}}</small></div>
     </div>
     <div class="agreement-party" *ngIf="owner">
      <span class="party-avatar muted-avatar" aria-hidden="true">₹</span>
      <div><small>Commission</small><strong>₹{{a.commissionAmount|number:'1.0-0'}}</strong><small>{{a.commissionPercent}}% · {{a.commissionStatus}}</small></div>
     </div>
     <div class="agreement-party" *ngIf="a.autoDebitEnabled">
      <span class="party-avatar muted-avatar" aria-hidden="true">↻</span>
      <div><small>Auto-debit</small><strong>{{a.mandateMethod||'Enabled'}}</strong><small *ngIf="a.mandateReference">{{a.mandateReference}}</small></div>
     </div>
    </div>

    <div class="agreement-section" *ngIf="a.tenantTermsAcceptedAt">
     <p class="section-label">Requested terms</p>
     <p><small><strong>Owner's listed conditions:</strong> {{a.ownerTermsSnapshot || 'No additional conditions listed.'}}</small></p>
     <p><small><strong>Tenant questions / requested changes:</strong> {{a.tenantRequests || 'None'}}</small></p>
     <p class="muted"><small>Requests for changes are not included in the agreed terms.</small></p>
    </div>

    <div class="agreement-section" *ngIf="a.terms as t">
     <p class="muted" style="margin:0"><small>Late fee: {{t.lateFeeText}} · Notice period: {{t.noticeDays}} days</small></p>
     <ng-container *ngIf="t.noticeGivenAt">
      <p style="margin:6px 0 0"><strong>Notice given by {{t.noticeGivenBy}}</strong> on {{t.noticeGivenAt|date:'d MMM y'}}. The tenancy ends on <strong>{{t.moveOutDate|date:'d MMM y'}}</strong><span class="muted"> (was {{t.originalEndDate|date:'d MMM y'}})</span>.<span *ngIf="t.noticeReason" class="muted"> Reason: {{t.noticeReason}}</span></p>
      <button *ngIf="a.status==='ACTIVE' && t.noticeGivenBy===myName" class="secondary" style="margin-top:6px" (click)="withdrawNotice(a)">Withdraw notice</button>
     </ng-container>
     <div class="renewal-request" *ngIf="a.status==='ACTIVE' && !t.noticeGivenAt && noticeOpen[a.id]">
      <label>Last day of the tenancy <input type="date" [min]="t.earliestMoveOut" [max]="a.endDate" [(ngModel)]="noticeDate[a.id]"></label>
      <input [(ngModel)]="noticeReason[a.id]" placeholder="Reason (optional)" maxlength="500">
      <button (click)="giveNotice(a)">Give notice</button><button class="secondary" (click)="noticeOpen[a.id]=false">Cancel</button>
      <small class="field-hint" style="flex-basis:100%">Earliest with {{t.noticeDays}} days' notice: {{t.earliestMoveOut|date:'d MMM y'}}. Rent is charged up to the last day.</small>
     </div>
    </div>

    <div class="agreement-actions">
     <button *ngIf="a.termType==='LONG_TERM'" class="secondary" (click)="downloadDraft(a)">Download review draft</button>
     <button *ngIf="a.termType==='LONG_TERM'" class="secondary" (click)="downloadAgreement(a)">Download draft agreement (PDF)</button>
     <span *ngIf="a.termType==='LONG_TERM'" class="actions"><button class="secondary" (click)="downloadAgreement(a,'stamp_paper')" title="Page 1 leaves the top blank for the printed stamp; both parties initial every page">Stamp-paper copy (PDF)</button><select [(ngModel)]="stampPaper" style="width:auto" aria-label="Stamp paper size"><option value="A4">A4</option><option value="LEGAL">Legal (8.5 × 14 in)</option></select></span>
     <small *ngIf="a.termType==='LONG_TERM' && a.stampDuty as d" class="muted stamp-duty-line" [title]="d.basis || ''">Stamp duty: <strong>{{dutyText(d)}}</strong><span *ngIf="d.kerala && d.duty!=null"> on non-judicial stamp paper or e-stamp · Kerala Stamp Act Sch. No. 33(a)</span><span *ngIf="d.duty==null"> · {{d.advice}}</span></small>
     <ng-container *ngIf="owner">
      <a class="btn secondary" [routerLink]="['/calendar',a.propertyId]">Calendar / hold</a>
      <a class="btn secondary" *ngIf="a.status!=='CANCELLED'" routerLink="/documents" [queryParams]="{agreement:a.id}">Documents</a>
      <button *ngIf="a.status==='PENDING_OWNER' && a.termType!=='LONG_TERM'" (click)="approve(a)">Approve listed terms</button>
      <button *ngIf="a.status==='PENDING_OWNER'" class="secondary" (click)="declineRequest(a)">Decline request</button>
      <button *ngIf="a.status==='DRAFT'" (click)="send(a)">Send to tenant</button>
      <button *ngIf="a.status==='ACTIVE' && a.commissionStatus==='PENDING'" class="secondary" (click)="settle(a)">Settle commission</button>
      <button *ngIf="a.status==='ACTIVE' && !a.terms?.noticeGivenAt && !noticeOpen[a.id]" class="secondary" (click)="openNotice(a)">Give notice</button>
      <button *ngIf="a.status==='DRAFT'||a.status==='PENDING_TENANT'||a.status==='ACTIVE'" class="danger" (click)="terminate(a)">Close</button>
     </ng-container>
     <ng-container *ngIf="!owner">
      <a class="btn secondary" *ngIf="a.status!=='CANCELLED'" routerLink="/documents" [queryParams]="{agreement:a.id}">Documents</a>
      <button *ngIf="a.status==='PENDING_OWNER'" class="secondary" (click)="terminate(a)">Withdraw request</button>
      <button *ngIf="a.status==='PENDING_TENANT' && a.termType!=='LONG_TERM'" (click)="accept(a)">Accept agreement</button>
      <button *ngIf="a.status==='PENDING_TENANT'" class="secondary" (click)="decline(a)">Decline</button>
      <button *ngIf="a.status==='ACTIVE' && !a.autoDebitEnabled" (click)="enableMandate(a)">Enable auto-debit</button>
      <button *ngIf="a.status==='ACTIVE' && a.autoDebitEnabled" class="secondary" (click)="revokeMandate(a)">Revoke auto-debit</button>
      <button *ngIf="a.status==='ACTIVE' && !a.terms?.noticeGivenAt && !noticeOpen[a.id]" class="secondary" (click)="openNotice(a)">Give notice</button>
      <button *ngIf="a.status==='ACTIVE'" class="danger" (click)="terminate(a)">End tenancy</button>
     </ng-container>
    </div>

    <div class="agreement-section esign" *ngIf="digio[a.id] as d">
     <p class="section-label">Sign with Aadhaar eSign (Digio)</p>
     <p class="esign-mode"><span class="chip PENDING" *ngIf="d.mode==='SANDBOX'">PROVIDER TEST MODE</span> {{d.notice}}</p>
     <div class="esign-form" *ngIf="d.canStart">
      <label><input type="checkbox" [(ngModel)]="digioConsent[a.id]"> I agree to sign this agreement electronically with my Aadhaar through Digio, and to RentMove sharing the agreement with Digio for signing.</label>
      <button type="button" [disabled]="digioBusy[a.id]" (click)="startDigio(a)">{{digioBusy[a.id]?'Sending…':'Send to both parties for signing'}}</button>
     </div>
     <button type="button" *ngIf="d.requestStatus==='REQUESTED'" [disabled]="digioBusy[a.id]" (click)="refreshDigio(a)">I have signed — check status</button>
     <p class="error" *ngIf="digioErrors[a.id]">{{digioErrors[a.id]}}</p>
    </div>

    <div class="agreement-section esign" *ngIf="a.termType==='LONG_TERM' && (a.status==='PENDING_OWNER'||a.status==='PENDING_TENANT')">
     <p class="section-label">Online signing (Aadhaar eSign and e-stamp)</p>
     <ng-container *ngIf="esign[a.id] as e; else esignLoading">
      <p class="esign-mode"><span class="chip PENDING">SANDBOX · NOT LEGALLY BINDING</span> {{e.notice}}</p>
      <div class="esign-signers">
       <div class="esign-signer" *ngFor="let s of e.signers" [class.signed]="s.status==='SIGNED'">
        <span class="esign-dot" aria-hidden="true">{{s.status==='SIGNED'?'✓':'○'}}</span>
        <div><strong>{{s.role==='OWNER'?'Owner':'Tenant'}} · {{s.name}}</strong>
         <small *ngIf="s.status==='SIGNED'">Signed {{s.signedAt|date:'medium'}} · Aadhaar ****{{s.aadhaarLast4}}</small>
         <small *ngIf="s.status!=='SIGNED'">Not signed yet<ng-container *ngIf="s.otpExpiresAt"> · OTP expires {{s.otpExpiresAt|date:'shortTime'}}</ng-container></small>
        </div>
       </div>
       <div class="esign-signer" *ngIf="!e.signers.length"><span class="esign-dot" aria-hidden="true">○</span><div><strong>No signatures yet</strong><small>Both parties sign this sandbox record.</small></div></div>
      </div>
      <div class="esign-estamp" *ngIf="e.estamp">
       <strong>e-Stamp · {{e.estamp.status}}</strong>
       <small>{{e.estamp.certificateNumber}} · {{e.estamp.state}} · ₹{{e.estamp.dutyAmount|number:'1.0-2'}} recorded {{e.estamp.issuedAt|date:'mediumDate'}}</small>
      </div>
      <div class="esign-form" *ngIf="e.canSign && esignForms[a.id] as f">
       <label [attr.for]="'aadhaar-'+a.id">Aadhaar last 4 digits</label>
       <input [id]="'aadhaar-'+a.id" inputmode="numeric" maxlength="4" [(ngModel)]="f.aadhaarLast4" placeholder="1234" autocomplete="off">
       <label class="terms-check"><input type="checkbox" [(ngModel)]="f.consent"> I consent to sign electronically and to my name, email, Aadhaar last four digits, time and IP being recorded in the audit trail.</label>
       <label class="terms-check"><input type="checkbox" [(ngModel)]="f.acceptSandbox"> I understand this is a sandbox demonstration, not an Aadhaar eSign, and not legally binding.</label>
       <button type="button" [disabled]="esignBusy[a.id]" (click)="startEsign(a)">{{esignBusy[a.id]?'Sending OTP…':'Send sandbox OTP'}}</button>
      </div>
      <div class="esign-otp" *ngIf="esignOtps[a.id] as o">
       <p class="notice">Sandbox OTP: <strong>{{o.shown}}</strong> — shown on screen because no SMS gateway or Aadhaar provider is connected.</p>
       <div class="esign-otp-row"><input inputmode="numeric" maxlength="6" [(ngModel)]="o.otp" aria-label="Six digit OTP" placeholder="6-digit OTP" autocomplete="one-time-code"><button type="button" [disabled]="esignBusy[a.id]" (click)="verifyEsign(a)">{{esignBusy[a.id]?'Verifying…':'Verify & sign'}}</button></div>
      </div>
      <div class="esign-done" *ngIf="e.bothSigned && e.verificationCode">
       <p><strong>Both parties signed.</strong> The agreement was activated after a fresh availability check.</p>
       <div class="actions"><button type="button" class="secondary" (click)="downloadExecuted(a)">Download signed PDF</button><a class="btn secondary" [routerLink]="['/verify',e.verificationCode]">Public verification {{e.verificationCode}}</a></div>
      </div>
      <p class="error" *ngIf="esignErrors[a.id]">{{esignErrors[a.id]}}</p>
     </ng-container>
     <ng-template #esignLoading><p class="muted">Loading signing status…</p></ng-template>
     <p class="muted esign-alt">Prefer to sign outside RentMove? Upload the executed PDF below; both parties must still confirm the same version.</p>
    </div>

    <div class="agreement-section signing" *ngIf="a.termType==='LONG_TERM' && (a.status==='PENDING_OWNER'||a.status==='PENDING_TENANT')">
     <p class="section-label">Executed document</p>
     <p class="muted">Complete signing and applicable formalities outside RentMove. Both parties must review and confirm the same uploaded PDF before activation.</p>
     <div *ngIf="owner"><label>Upload executed agreement (PDF, max 8 MB)</label><input type="file" accept="application/pdf" (change)="uploadExecuted(a,$event)"></div>
     <ng-container *ngIf="documents[a.id] as doc">
      <p class="doc-status">Document #{{doc.id}} <span [class.confirmed]="doc.ownerConfirmedAt">owner {{doc.ownerConfirmedAt?'confirmed':'pending'}}</span> <span [class.confirmed]="doc.tenantConfirmedAt">tenant {{doc.tenantConfirmedAt?'confirmed':'pending'}}</span></p>
      <div class="actions"><button class="secondary" (click)="downloadExecuted(a)">Download executed PDF</button><button (click)="confirmExecuted(a,doc)">Confirm this version</button></div>
     </ng-container>
    </div>

    <div class="agreement-section signing" *ngIf="a.termType==='LONG_TERM' && a.status==='ACTIVE' && documents[a.id]">
     <p class="section-label">Signed copy</p>
     <div class="actions"><button class="secondary" (click)="downloadExecuted(a)">Download executed PDF</button><a *ngIf="a.verificationCode" class="btn secondary" [routerLink]="['/verify',a.verificationCode]">Verification {{a.verificationCode}}</a></div>
    </div>

    <div class="agreement-section renewal" *ngIf="a.termType==='LONG_TERM'">
     <p class="section-label">Renewal</p>
     <ng-container *ngIf="renewalFor(a) as r">
      <p>Renewal #{{r.id}} <span class="chip" [ngClass]="r.status">{{r.status}}</span> · proposed {{r.proposedStart}} → {{r.proposedEnd}}<span *ngIf="r.newAgreementId"> · new agreement #{{r.newAgreementId}} awaiting signing</span></p>
      <p *ngIf="r.note"><small>Note: {{r.note}}</small></p>
      <div class="actions" *ngIf="r.status==='PENDING'">
       <button *ngIf="!renewalRequesterIsOwner(r)" (click)="decideRenewal(r,true)">Approve renewal</button>
       <button *ngIf="!renewalRequesterIsOwner(r)" class="secondary" (click)="decideRenewal(r,false)">Decline renewal</button>
       <button *ngIf="renewalRequesterIsOwner(r)" class="secondary" (click)="cancelRenewal(r)">Withdraw renewal</button>
      </div>
     </ng-container>
     <div class="renewal-request" *ngIf="a.status==='ACTIVE' && a.endDate && !renewalFor(a)">
      <input [(ngModel)]="renewalNote" placeholder="Optional note to the other party" aria-label="Renewal note">
      <button class="secondary" (click)="requestRenewal(a)">Request 11-month renewal</button>
     </div>
    </div>
   </article>
  </div>
  <p class="muted" *ngIf="owner">The tenant must already have a RentMove account. Registering takes a minute and keeps both sides accountable.</p>
</main>`})
export class RentalsComponent {
  http = inject(HttpClient); route=inject(ActivatedRoute); owner = role() === 'OWNER'; fromEnquiry=false;
  elevenMonthEnd = elevenMonthEnd;
  myName = getName();
  noticeOpen: Record<number, boolean> = {}; noticeDate: Record<number, string> = {}; noticeReason: Record<number, string> = {};
  openNotice(a: Agreement) { this.noticeOpen[a.id] = true; this.noticeDate[a.id] = a.terms?.earliestMoveOut || ''; }
  giveNotice(a: Agreement) {
    if (!confirm('Give notice to end this tenancy on ' + this.noticeDate[a.id] + '? The other party is emailed.')) return;
    this.http.post(`${api}/agreements/${a.id}/notice`, { moveOutDate: this.noticeDate[a.id], reason: this.noticeReason[a.id] || null }).subscribe({
      next: () => { this.noticeOpen[a.id] = false; this.notice = 'Notice given. The tenancy now ends on ' + this.noticeDate[a.id] + '.'; this.error = ''; this.load(); },
      error: e => this.error = message(e, 'Could not give notice.')
    });
  }
  withdrawNotice(a: Agreement) {
    this.http.delete(`${api}/agreements/${a.id}/notice`).subscribe({
      next: () => { this.notice = 'Notice withdrawn. The tenancy continues to its original end date.'; this.error = ''; this.load(); },
      error: e => this.error = message(e, 'Could not withdraw the notice.')
    });
  }
  filter='ALL';
  agreementTabs=[{key:'ALL',label:'All'},{key:'ACTIVE',label:'Active'},{key:'PENDING',label:'Awaiting action'},{key:'CLOSED',label:'Closed'}];
  get filteredAgreements(){const f=this.filter;return f==='ALL'?this.agreements:this.agreements.filter(a=>f==='ACTIVE'?a.status==='ACTIVE':f==='PENDING'?['DRAFT','PENDING_TENANT','PENDING_OWNER'].includes(a.status):['TERMINATED','CANCELLED'].includes(a.status));}
  statusCount(status:string){return this.agreements.filter(a=>a.status===status).length;}
  get pendingCount(){return this.agreements.filter(a=>['DRAFT','PENDING_TENANT','PENDING_OWNER'].includes(a.status)).length;}
  get closedCount(){return this.agreements.filter(a=>['TERMINATED','CANCELLED'].includes(a.status)).length;}
  agreements: Agreement[] = []; properties: PropertyOption[] = []; notice = ''; error = ''; mandateMethod = 'UPI_AUTOPAY';
  documents:Record<number,{id:number;sha256:string;ownerConfirmedAt:string|null;tenantConfirmedAt:string|null}>={};
  esign:Record<number,EsignStatus>={};
  esignForms:Record<number,{aadhaarLast4:string;consent:boolean;acceptSandbox:boolean}>={};
  esignOtps:Record<number,{requestId:number;otp:string;shown:string}>={};
  esignErrors:Record<number,string>={};
  esignBusy:Record<number,boolean>={};
  digio:Record<number,{requestStatus:string;mode:string;notice:string;canStart:boolean}>={};
  digioConsent:Record<number,boolean>={};
  digioBusy:Record<number,boolean>={};
  digioErrors:Record<number,string>={};
  renewals: Renewal[] = []; renewalNote = ''; endAuto = true;
  form: any = { propertyId: null, tenantEmail: '', rentAmount: null, depositAmount: null, termType: 'LONG_TERM', billingDay: new Date().getDate() > 28 ? 28 : new Date().getDate(), lateFeeType: 'NONE', lateFeeValue: null, lateFeeGraceDays: 5, noticeDays: 30, startDate: new Date().toISOString().slice(0,10), endDate: elevenMonthEnd(new Date().toISOString().slice(0,10)), notes: '' };
  constructor(){
    const enquiryId=Number(this.route.snapshot.queryParamMap.get('enquiryId'));
    if(this.owner && Number.isSafeInteger(enquiryId) && enquiryId>0){
      this.http.get<ReceivedEnquiry[]>(`${api}/enquiries/received`).subscribe({next:items=>{
        const enquiry=items.find(e=>e.id===enquiryId);
        if(!enquiry||enquiry.propertyCategory!=='RENT'||enquiry.propertyStatus!=='ACTIVE'){this.error='Enquiry not found or listing is not an active rental.';return;}
        this.form.propertyId=enquiry.propertyId;this.form.tenantEmail=enquiry.senderEmail;this.fromEnquiry=true;
      },error:e=>this.error=message(e,'Could not load the enquiry.')});
    }
    this.load();
  }
  load(){ this.http.get<Agreement[]>(`${api}/agreements`).subscribe({next:x=>{this.agreements=x;this.error='';for(const a of x)if(a.termType==='LONG_TERM'){this.loadDocument(a);if(a.status==='PENDING_OWNER'||a.status==='PENDING_TENANT')this.loadEsign(a);}},error:e=>this.error=message(e,'Please log in.')}); this.loadRenewals(); if(this.owner) this.http.get<PropertyOption[]>(`${api}/properties/mine`).subscribe(x=>{this.properties=x.filter(p=>p.category==='RENT'&&p.status==='ACTIVE');this.refreshDuty();}); }
  get canCreate(){const f=this.form;return !!f.propertyId && /^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(f.tenantEmail||'') && Number(f.rentAmount)>0 && !!f.startDate && !!f.endDate && f.endDate>f.startDate && f.endDate<=elevenMonthEnd(f.startDate) && Number(f.billingDay)>=1 && Number(f.billingDay)<=28;}
  onStartChange(){if(!this.form.startDate)return;const max=elevenMonthEnd(this.form.startDate);if(this.endAuto||!this.form.endDate||this.form.endDate<=this.form.startDate||this.form.endDate>max){this.form.endDate=max;this.endAuto=true;}this.refreshDuty();}
  formDuty: StampDuty | null = null; private dutyKey = '';
  /** Stamp duty for the agreement being drafted, from the property's state and the dates (GET /api/stamp-duty). */
  refreshDuty(){
    const f=this.form; if(!f.startDate||!f.endDate||f.endDate<f.startDate){this.formDuty=null;this.dutyKey='';return;}
    const state=this.properties.find(p=>p.id===Number(f.propertyId))?.state||'Kerala';
    const key=`${state}|${f.startDate}|${f.endDate}`; if(key===this.dutyKey)return; this.dutyKey=key;
    this.http.get<StampDuty>(`${api}/stamp-duty`,{params:{state,startDate:f.startDate,endDate:f.endDate}}).subscribe({
      next:d=>{if(this.dutyKey===key)this.formDuty=d;}, error:()=>{if(this.dutyKey===key)this.formDuty=null;}});
  }
  dutyText(d:StampDuty){
    if(d.duty!=null)return `₹${d.duty} (${d.state})`;
    if(!d.kerala)return `check ${d.state||'your state'}'s rate`;
    return `conveyance rate on ${d.valuePercent}% of the property value${d.minimumDuty?`, minimum ₹${d.minimumDuty}`:''}; registration required`;
  }
  loadDigio(a:Agreement){
    // 404 means Digio signing is not switched on for this deployment, so the panel simply stays hidden.
    this.http.get<{requestStatus:string;mode:string;notice:string;canStart:boolean}>(`${api}/agreements/${a.id}/esign/digio`).subscribe({next:d=>this.digio[a.id]=d,error:()=>delete this.digio[a.id]});
  }
  startDigio(a:Agreement){
    if(!this.digioConsent[a.id]){this.digioErrors[a.id]='Tick the consent box first.';return;}
    this.digioBusy[a.id]=true;this.digioErrors[a.id]='';
    this.http.post<{requestStatus:string;mode:string;notice:string;canStart:boolean}>(`${api}/agreements/${a.id}/esign/digio`,{consent:true}).subscribe({
      next:d=>{this.digioBusy[a.id]=false;this.digio[a.id]=d;},
      error:e=>{this.digioBusy[a.id]=false;this.digioErrors[a.id]=message(e,'Could not send the agreement for signing.');}
    });
  }
  refreshDigio(a:Agreement){
    this.digioBusy[a.id]=true;this.digioErrors[a.id]='';
    this.http.post<{requestStatus:string;mode:string;notice:string;canStart:boolean}>(`${api}/agreements/${a.id}/esign/digio/refresh`,{}).subscribe({
      next:d=>{this.digioBusy[a.id]=false;this.digio[a.id]=d;if(d.requestStatus==='SIGNED')this.load();},
      error:e=>{this.digioBusy[a.id]=false;this.digioErrors[a.id]=message(e,'Could not check the signing status.');}
    });
  }
  loadEsign(a:Agreement){
    this.loadDigio(a);
    if(!this.esignForms[a.id])this.esignForms[a.id]={aadhaarLast4:'',consent:false,acceptSandbox:false};
    this.http.get<EsignStatus>(`${api}/agreements/${a.id}/esign`).subscribe({next:e=>this.esign[a.id]=e,error:()=>delete this.esign[a.id]});
  }
  startEsign(a:Agreement){
    const f=this.esignForms[a.id];
    if(!f){return;}
    if(!/^\d{4}$/.test(f.aadhaarLast4)){this.esignErrors[a.id]='Enter the last four digits of the Aadhaar number.';return;}
    if(!f.consent||!f.acceptSandbox){this.esignErrors[a.id]='Tick both consent boxes before requesting an OTP.';return;}
    this.esignBusy[a.id]=true;this.esignErrors[a.id]='';delete this.esignOtps[a.id];
    this.http.post<{requestId:number;sandboxOtp:string;expiresAt:string}>(`${api}/agreements/${a.id}/esign/start`,{aadhaarLast4:f.aadhaarLast4,consent:true,acceptSandbox:true}).subscribe({
      next:r=>{this.esignBusy[a.id]=false;this.esignOtps[a.id]={requestId:r.requestId,otp:'',shown:r.sandboxOtp};this.loadEsign(a);},
      error:e=>{this.esignBusy[a.id]=false;this.esignErrors[a.id]=message(e,'Could not start signing.');}
    });
  }
  verifyEsign(a:Agreement){
    const o=this.esignOtps[a.id];
    if(!o||!/^\d{6}$/.test(o.otp)){this.esignErrors[a.id]='Enter the six-digit OTP.';return;}
    this.esignBusy[a.id]=true;this.esignErrors[a.id]='';
    this.http.post<EsignStatus>(`${api}/agreements/${a.id}/esign/verify`,{requestId:o.requestId,otp:o.otp}).subscribe({
      next:e=>{this.esignBusy[a.id]=false;this.esign[a.id]=e;delete this.esignOtps[a.id];this.notice=e.bothSigned?'Both parties signed. The agreement is active and the signed PDF is ready.':'Signature recorded. Waiting for the other party.';this.error='';this.load();},
      error:e=>{this.esignBusy[a.id]=false;this.esignErrors[a.id]=message(e,'Could not verify the OTP.');}
    });
  }
  loadRenewals(){this.http.get<Renewal[]>(`${api}/agreements/renewals`).subscribe({next:r=>this.renewals=r,error:()=>this.renewals=[]});}
  renewalFor(a:Agreement){return this.renewals.find(r=>r.agreementId===a.id && (r.status==='PENDING'||r.status==='APPROVED'));}
  renewalRequesterIsOwner(r:Renewal){return r.requestedByName===r.ownerName;}
  requestRenewal(a:Agreement){this.http.post<Renewal>(`${api}/agreements/renewals/request`,{agreementId:a.id,note:this.renewalNote||null}).subscribe({next:()=>{this.notice='Renewal requested. It takes effect only after approval and a fresh signed agreement.';this.renewalNote='';this.error='';this.loadRenewals();},error:e=>this.error=message(e,'Could not request renewal.')});}
  decideRenewal(r:Renewal,approve:boolean){this.http.post<Renewal>(`${api}/agreements/renewals/${r.id}/${approve?'approve':'decline'}`,{}).subscribe({next:()=>{this.notice=approve?'Renewal approved. The fresh agreement is awaiting signing.':'Renewal declined.';this.error='';this.load();},error:e=>this.error=message(e,'Could not update the renewal.')});}
  cancelRenewal(r:Renewal){this.http.post<Renewal>(`${api}/agreements/renewals/${r.id}/cancel`,{}).subscribe({next:()=>{this.notice='Renewal request withdrawn.';this.error='';this.loadRenewals();},error:e=>this.error=message(e,'Could not withdraw the renewal.')});}
  loadDocument(a:Agreement){this.http.get<{id:number;sha256:string;ownerConfirmedAt:string|null;tenantConfirmedAt:string|null}>(`${api}/agreements/${a.id}/executed-document`).subscribe({next:doc=>this.documents[a.id]=doc,error:()=>delete this.documents[a.id]});}
  uploadExecuted(a:Agreement,event:Event){const input=event.target as HTMLInputElement;const file=input.files?.[0];input.value='';if(!file)return;const form=new FormData();form.append('file',file);this.http.post(`${api}/agreements/${a.id}/executed-document`,form).subscribe({next:()=>{this.notice='Document uploaded. Both parties must review and confirm this version.';this.loadDocument(a)},error:e=>this.error=message(e,'Could not upload the executed agreement.')});}
  downloadExecuted(a:Agreement){this.http.get(`${api}/agreements/${a.id}/executed-document/file`,{responseType:'blob'}).subscribe({next:blob=>{const url=URL.createObjectURL(blob);const link=document.createElement('a');link.href=url;link.download=`executed-agreement-${a.id}.pdf`;link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);},error:()=>this.error='Could not download the executed agreement.'});}
  confirmExecuted(a:Agreement,doc:{id:number;sha256:string}){if(!window.confirm('Have you reviewed this exact uploaded document and confirm it is the executed agreement?'))return;this.http.post(`${api}/agreements/${a.id}/executed-document/confirm`,{documentId:doc.id,sha256:doc.sha256}).subscribe({next:()=>{this.notice='Confirmation recorded. Activation requires both parties and available dates.';this.load()},error:e=>this.error=message(e,'Could not confirm the document.')});}
  create(){
    if(!this.canCreate){this.error='Check the property, tenant email, rent, billing day and dates. A long-term term is at most 11 months.';return;}
    const start=new Date(this.form.startDate); const end=new Date(this.form.endDate);
    if(isNaN(start.getTime())||isNaN(end.getTime())){this.error='Choose valid start and end dates.';return;}
    const max=new Date(elevenMonthEnd(this.form.startDate));
    if(end>max){this.error='The latest selectable end date is '+elevenMonthEnd(this.form.startDate)+'. Choose an earlier date.';return;}
    const body={...this.form, termType:'LONG_TERM', depositAmount:this.form.depositAmount||0, endDate:this.form.endDate,
      lateFeeValue:this.form.lateFeeType==='NONE'?null:this.form.lateFeeValue};
    this.http.post(`${api}/agreements`,body).subscribe({next:()=>{this.notice='Draft agreement created. Send it to the tenant when ready.';this.error='';this.form.tenantEmail='';this.form.notes='';this.load();},error:e=>this.error=message(e,'Could not create the agreement.')});
  }
  send(a:Agreement){ this.act(a,'send','Agreement sent to the tenant.'); }
  stampPaper='A4';
  downloadAgreement(a:Agreement,layout:'draft'|'stamp_paper'='draft'){const stamp=layout==='stamp_paper';const q=stamp?`?layout=stamp_paper&paper=${this.stampPaper}`:'';this.http.get(`/insights/agreements/${a.id}/document.pdf${q}`,{responseType:'blob'}).subscribe({next:blob=>{const url=URL.createObjectURL(blob);const link=document.createElement('a');link.href=url;link.download=stamp?`rentmove-agreement-stamp-paper-${a.id}.pdf`:`rentmove-draft-agreement-${a.id}.pdf`;link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);this.notice=stamp?'Stamp-paper copy downloaded. Print page 1 on Rs. 500 non-judicial stamp paper (stamp at the top) and the rest on plain sheets of the same size; check the stamp fits the blank space. Have the agreement reviewed before signing; both parties initial every page and sign before two witnesses.':'Draft agreement downloaded. It is a starting draft: have it reviewed, stamped and signed properly before relying on it.';this.error='';},error:e=>{this.error=e?.status===503?'Draft agreements are turned off in this environment.':e?.status===422?'This agreement cannot be drafted: it needs a long-term term of 11 months or less, with Latin-1 text only.':'Could not create the draft agreement. Check that the insights service is running.';}});}
  downloadDraft(a:Agreement){this.http.get(`${api}/agreements/${a.id}/draft.pdf`,{responseType:'blob'}).subscribe({next:blob=>{const url=URL.createObjectURL(blob);const link=document.createElement('a');link.href=url;link.download=`rentmove-review-draft-${a.id}.pdf`;link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);this.notice='Review draft downloaded. It is not a signed or legally reviewed agreement.';this.error='';},error:()=>this.error='Could not create the review draft. The current PDF supports Latin-1 text only.'});}
  accept(a:Agreement){ this.act(a,'accept','Agreement accepted. Rent invoices are now live.'); }
  approve(a:Agreement){if(window.confirm('Approve this request on the listed rent, deposit, dates and owner conditions? Tenant questions or requested changes are not included in those terms.'))this.act(a,'approve','Request approved on the listed terms. Rent invoices are now live.');}
  declineRequest(a:Agreement){if(window.confirm('Decline this stay request?'))this.act(a,'owner-decline','Stay request declined.');}
  decline(a:Agreement){ this.act(a,'decline','Invitation declined.'); }
  terminate(a:Agreement){ this.act(a,'terminate','Agreement closed.'); }
  settle(a:Agreement){ this.act(a,'commission/settle','Commission recorded as paid (mock settlement).'); }
  private act(a:Agreement,action:string,text:string){ this.http.post(`${api}/agreements/${a.id}/${action}`,{}).subscribe({next:()=>{this.notice=text;this.error='';this.load();},error:e=>this.error=message(e,'Action failed.')}); }
  enableMandate(a:Agreement){ this.http.post(`${api}/agreements/${a.id}/mandate`,{method:this.mandateMethod}).subscribe({next:()=>{this.notice='Auto-debit mandate activated.';this.error='';this.load();},error:e=>this.error=message(e,'Could not enable auto-debit.')}); }
  revokeMandate(a:Agreement){ this.http.post(`${api}/agreements/${a.id}/mandate/revoke`,{}).subscribe({next:()=>{this.notice='Auto-debit mandate revoked.';this.load();},error:e=>this.error=message(e,'Could not revoke auto-debit.')}); }
}

@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`
<main class="wrap">
 <div class="section-head"><div><h1>Rent & bills</h1></div><div class="actions"><a class="btn secondary" routerLink="/bills">Utility bills</a><a class="btn secondary" routerLink="/payments">Payment history</a></div></div>
 <p class="notice" *ngIf="notice">{{notice}}</p><p class="error" *ngIf="error">{{error}}</p>

 <div class="stat-grid">
  <div class="stat"><span>Outstanding</span><strong>₹{{outstanding|number:'1.0-0'}}</strong></div>
  <div class="stat"><span>Overdue</span><strong class="warn">₹{{overdue|number:'1.0-0'}}</strong></div>
  <div class="stat"><span>Open invoices</span><strong>{{openCount}}</strong></div>
 </div>

 <div class="toolbar" style="margin-bottom:16px">
  <ng-container *ngIf="!owner">
   <select [(ngModel)]="method" style="max-width:200px"><option value="UPI">UPI</option><option value="CARD">Card</option><option value="NETBANKING">Net banking</option><option value="AUTO_DEBIT">Auto-debit</option></select>
   <button class="secondary" (click)="runAutoDebit()">Run due auto-debits</button>
  </ng-container>
  <ng-container *ngIf="owner">
   <select [(ngModel)]="method" style="max-width:220px"><option value="CASH">Cash</option><option value="BANK_TRANSFER">Bank transfer</option><option value="UPI">UPI</option></select>
  </ng-container>
 </div>

 <div class="panel" *ngIf="owner && tenancies.length" style="margin-bottom:16px">
  <h3 style="margin-top:0">Automatic rent reminders</h3>
  <p class="muted">RentMove emails the tenant 3 days before rent is due, on the due date, and up to 3 times a week apart while it stays unpaid. You get one email when rent becomes overdue.</p>
  <label *ngFor="let t of tenancies" style="display:flex;gap:8px;align-items:center;margin:6px 0"><input type="checkbox" style="width:auto" [checked]="t.enabled" (change)="toggleReminders(t,$any($event.target).checked)"> {{t.propertyTitle}} · {{t.tenantName}}</label>
 </div>
 <p *ngIf="!invoices.length" class="muted">No rent invoices yet. Invoices appear when an agreement becomes active.</p>
 <div class="panel" style="overflow:auto" *ngIf="invoices.length">
  <table class="data">
   <thead><tr><th>Invoice</th><th>Property</th><th>Period</th><th>Due</th><th>Amount</th><th>Status</th><th></th></tr></thead>
   <tbody><tr *ngFor="let i of invoices">
    <td><strong>{{i.invoiceNumber}}</strong><br><small>{{owner?i.tenantName:i.ownerName}}</small></td>
    <td>{{i.propertyTitle}}</td>
    <td><small>{{i.periodStart}} → {{i.periodEnd}}</small></td>
    <td>{{i.dueDate}}<br><small *ngIf="i.overdue" class="warn">Overdue</small><small *ngIf="owner && i.lastReminderAt" class="muted"><br>Reminded {{i.lastReminderAt|date:'d MMM'}}</small></td>
    <td><strong>₹{{i.amount|number:'1.0-0'}}</strong><br><small *ngIf="i.lateFee>0" class="warn">incl. ₹{{i.lateFee|number:'1.0-0'}} late fee</small><small>paid ₹{{i.amountPaid|number:'1.0-0'}}</small></td>
    <td><span class="chip" [ngClass]="i.status">{{i.status.replace('_',' ')}}</span></td>
    <td><div class="actions"><button *ngIf="i.balance>0" (click)="pay(i)">{{owner?'Record payment':'Simulate payment'}}</button><button *ngIf="owner && i.balance>0 && i.status!=='VOID'" class="secondary" (click)="remind(i)">Send reminder</button><button *ngIf="!owner && i.balance>0" (click)="sandboxPay(i)">{{payMode==='LIVE'?'Pay with Razorpay':'Razorpay test checkout'}}</button></div></td>
   </tr></tbody>
  </table>
 </div>
 <p class="muted">{{payMode==='LIVE'?'Online payments are processed by Razorpay in live mode.':'Razorpay test checkout requires test credentials and uses no real funds.'}} Simulated payments and auto-debit do not contact a provider.</p>
</main>`})
export class InvoicesComponent {
  http=inject(HttpClient); owner=role()==='OWNER'; invoices:Invoice[]=[]; method=this.owner?'CASH':'UPI'; notice=''; error='';
  payMode='TEST'; payAvailable=true;
  constructor(){this.load();if(!this.owner)this.http.get<{mode:string;available:boolean}>(`${api}/payments/checkout/config`).subscribe({next:c=>{this.payMode=c.mode;this.payAvailable=c.available},error:()=>this.payAvailable=false});}
  tenancies:{agreementId:number;propertyTitle:string;tenantName:string;enabled:boolean}[]=[];
  load(){this.http.get<Invoice[]>(`${api}/invoices`).subscribe({next:x=>{this.invoices=x;this.tenancies=this.tenancyList(x);this.error=''},error:e=>this.error=message(e,'Please log in.')});}
  private tenancyList(list:Invoice[]){const m=new Map<number,{agreementId:number;propertyTitle:string;tenantName:string;enabled:boolean}>();for(const i of list)if(!m.has(i.agreementId))m.set(i.agreementId,{agreementId:i.agreementId,propertyTitle:i.propertyTitle,tenantName:i.tenantName,enabled:i.remindersEnabled});return[...m.values()];}
  get outstanding(){return this.invoices.filter(i=>i.balance>0&&i.status!=='VOID').reduce((s,i)=>s+i.balance,0);}
  get overdue(){return this.invoices.filter(i=>i.balance>0&&i.status!=='VOID'&&i.overdue).reduce((s,i)=>s+i.balance,0);}
  get openCount(){return this.invoices.filter(i=>i.balance>0&&i.status!=='VOID').length;}
  remind(i:Invoice){this.http.post<Invoice>(`${api}/invoices/${i.id}/remind`,{}).subscribe({next:()=>{this.notice=`Reminder emailed to ${i.tenantName}.`;this.error='';this.load();},error:e=>this.error=message(e,'Could not send the reminder.')});}
  toggleReminders(t:{agreementId:number;tenantName:string},enabled:boolean){this.http.put(`${api}/invoices/reminders/agreements/${t.agreementId}`,{enabled}).subscribe({next:()=>{this.notice=enabled?`Automatic reminders on for ${t.tenantName}.`:`Automatic reminders off for ${t.tenantName}.`;this.error='';this.load();},error:e=>{this.error=message(e,'Could not change reminders.');this.load();}});}
  pay(i:Invoice){const path=this.owner?`${api}/invoices/${i.id}/record-payment`:`${api}/invoices/${i.id}/pay`;this.http.post(path,{method:this.method}).subscribe({next:()=>{this.notice=this.owner?'Payment recorded.':'Payment successful (mock).';this.error='';this.load();},error:e=>this.error=message(e,'Payment could not be recorded.')});}
  async sandboxPay(i:Invoice){
    this.error='';this.notice='';
    if(!this.payAvailable){this.error='Online payments are not configured on this deployment.';return;}
    const live=this.payMode==='LIVE';
    try {
      if(typeof Razorpay==='undefined') await new Promise<void>((resolve,reject)=>{const script=document.createElement('script');script.src='https://checkout.razorpay.com/v1/checkout.js';script.onload=()=>resolve();script.onerror=()=>reject(new Error('Could not load Razorpay Checkout.'));document.head.appendChild(script);});
      this.http.post<any>(`${api}/payments/checkout/orders`,{kind:'RENT_INVOICE',referenceId:i.id,requestKey:crypto.randomUUID()}).subscribe({next:o=>{
        const checkout=new Razorpay({key:o.keyId,amount:o.amount,currency:o.currency,order_id:o.orderId,name:live?'RentMove':'RentMove (test mode)',description:i.invoiceNumber,
          handler:(r:any)=>this.http.post(`${api}/payments/checkout/verify`,{intentId:o.intentId,orderId:r.razorpay_order_id,paymentId:r.razorpay_payment_id,signature:r.razorpay_signature}).subscribe({next:(v:any)=>{this.notice=live?`Payment verified (${v.amountPaise/100}).`:'Razorpay test payment verified. No real funds were transferred.';this.load();},error:e=>this.error=message(e,'Verification failed; contact support before retrying.')}),
          modal:{ondismiss:()=>this.notice=live?'Checkout closed; no payment recorded.':'Test checkout closed; no payment recorded.'}});
        checkout.on('payment.failed',(r:any)=>{this.error=r?.error?.description||'Razorpay payment failed.';});
        checkout.open();
      },error:e=>this.error=message(e,'Could not create the payment order.')});
    } catch(e:any){this.error=e.message||'Could not load Razorpay Checkout.';}
  }
  runAutoDebit(){this.http.post<any>(`${api}/payments/auto-debit/run`,{}).subscribe({next:r=>{this.notice=`Auto-debit ran: ${r.paid} payment(s), ₹${r.total}.`+(r.attempts?.filter((a:any)=>a.status==='SKIPPED').length?` Some items were skipped due to mandate limits.`:'');this.load();},error:e=>this.error=message(e,'Auto-debit failed. Enable a mandate first.')});}
}

@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`
<main class="wrap">
 <div class="section-head"><div><h1>Water, power & upkeep</h1></div><a class="btn" routerLink="/invoices">Rent invoices</a></div>
 <p class="notice" *ngIf="notice">{{notice}}</p><p class="error" *ngIf="error">{{error}}</p>

 <section class="panel pad" *ngIf="owner">
  <h2>Raise a utility bill</h2>
  <p class="muted">Bills are assigned to the tenant on the active agreement for that property. They stay separate from rent invoices.</p>
  <div class="form-grid">
   <div><label>Active agreement</label><select [(ngModel)]="form.agreementId"><option [ngValue]="null">Select</option><option *ngFor="let a of activeAgreements" [ngValue]="a.id">{{a.propertyTitle}} · {{a.tenantName}}</option></select></div>
   <div><label>Bill type</label><select [(ngModel)]="form.billType"><option>ELECTRICITY</option><option>WATER</option><option>INTERNET</option><option>MAINTENANCE</option><option>OTHER</option></select></div>
   <div><label>Provider</label><input [(ngModel)]="form.provider" placeholder="KSEB, Kerala Water Authority..."></div>
   <div><label>Bill number</label><input [(ngModel)]="form.billNumber" placeholder="Optional"></div>
   <div><label>Period start</label><input type="date" [(ngModel)]="form.periodStart"></div>
   <div><label>Period end</label><input type="date" [(ngModel)]="form.periodEnd"></div>
   <div><label>Due date</label><input type="date" [(ngModel)]="form.dueDate"></div>
   <div><label>Amount (₹)</label><input type="number" min="1" [(ngModel)]="form.amount"></div>
  </div>
  <label class="field-label">Note</label><textarea [(ngModel)]="form.note" placeholder="Meter reading, split details..."></textarea>
  <button style="margin-top:12px" (click)="create()">Raise bill</button>
 </section>

 <div class="toolbar" style="margin:18px 0"><select [(ngModel)]="method" style="max-width:220px">
  <option value="UPI">UPI</option><option value="CARD">Card</option><option value="NETBANKING">Net banking</option><option *ngIf="owner" value="CASH">Cash</option><option *ngIf="owner" value="BANK_TRANSFER">Bank transfer</option>
 </select></div>

 <p *ngIf="!bills.length" class="muted">No utility bills yet.</p>
 <div class="panel" style="overflow:auto" *ngIf="bills.length">
  <table class="data"><thead><tr><th>Bill</th><th>Property</th><th>Period</th><th>Due</th><th>Amount</th><th>Status</th><th></th></tr></thead>
  <tbody><tr *ngFor="let b of bills">
   <td><strong>{{b.billType}}</strong><br><small>{{b.provider||'—'}} {{b.billNumber?'· '+b.billNumber:''}}</small></td>
   <td>{{b.propertyTitle}}<br><small>{{owner?b.tenantName:b.ownerName}}</small></td>
   <td><small>{{b.periodStart}} → {{b.periodEnd}}</small></td>
   <td>{{b.dueDate}}<br><small *ngIf="b.overdue" class="warn">Overdue</small></td>
   <td><strong>₹{{b.amount|number:'1.0-0'}}</strong></td>
   <td><span class="chip" [ngClass]="b.status">{{b.status}}</span></td>
   <td><div class="actions">
    <button *ngIf="b.status==='UNPAID'" (click)="pay(b)">{{owner?'Record payment':'Pay now'}}</button>
    <button *ngIf="owner&&b.status==='UNPAID'" class="danger" (click)="void(b)">Void</button>
   </div></td>
  </tr></tbody></table>
 </div>
 <p class="muted" *ngIf="owner">No active agreement? Create and activate one under Agreements first. That is what ties a utility bill to a tenant.</p>
</main>`})
export class BillsComponent {
  http=inject(HttpClient); owner=role()==='OWNER'; bills:Bill[]=[]; agreements:Agreement[]=[]; method=this.owner?'CASH':'UPI'; notice=''; error='';
  form:any={agreementId:null,billType:'ELECTRICITY',provider:'',billNumber:'',periodStart:new Date().toISOString().slice(0,10),periodEnd:new Date().toISOString().slice(0,10),dueDate:new Date().toISOString().slice(0,10),amount:null,note:''};
  constructor(){this.load();}
  get activeAgreements(){return this.agreements.filter(a=>a.status==='ACTIVE');}
  load(){this.http.get<Bill[]>(`${api}/bills`).subscribe({next:x=>{this.bills=x;this.error=''},error:e=>this.error=message(e,'Please log in.')});if(this.owner)this.http.get<Agreement[]>(`${api}/agreements`).subscribe(x=>this.agreements=x);}
  create(){if(!this.form.agreementId||!this.form.amount){this.error='Choose an active agreement and enter an amount.';return;}this.http.post(`${api}/bills`,this.form).subscribe({next:()=>{this.notice='Utility bill raised.';this.error='';this.form.amount=null;this.form.note='';this.load();},error:e=>this.error=message(e,'Could not raise the bill.')});}
  pay(b:Bill){const path=this.owner?`${api}/bills/${b.id}/record-payment`:`${api}/bills/${b.id}/pay`;this.http.post(path,{method:this.method}).subscribe({next:()=>{this.notice=this.owner?'Bill payment recorded.':'Bill paid (mock).';this.error='';this.load();},error:e=>this.error=message(e,'Could not pay the bill.')});}
  void(b:Bill){this.http.post(`${api}/bills/${b.id}/void`,{}).subscribe({next:()=>{this.notice='Bill voided.';this.load();},error:e=>this.error=message(e,'Could not void the bill.')});}
}

@Component({standalone:true,imports:[CommonModule,RouterLink],template:`
<main class="wrap">
 <div class="section-head"><div><h1>Payment history</h1></div><a class="btn secondary" routerLink="/invoices">Rent invoices</a></div>
 <p class="error" *ngIf="error">{{error}}</p>
 <div class="stat-grid">
  <div class="stat"><span>Received</span><strong>₹{{received|number:'1.0-0'}}</strong></div>
  <div class="stat"><span>Paid out</span><strong>₹{{paidOut|number:'1.0-0'}}</strong></div>
  <div class="stat"><span>Entries</span><strong>{{items.length}}</strong></div>
 </div>
 <p *ngIf="!items.length" class="muted">No payments yet.</p>
 <div class="panel" style="overflow:auto" *ngIf="items.length">
  <table class="data"><thead><tr><th>Date</th><th>For</th><th>Type</th><th>Party</th><th>Method</th><th>Reference</th><th>Amount</th></tr></thead>
  <tbody><tr *ngFor="let p of items">
   <td><small>{{p.paidAt|date:'mediumDate'}}</small></td>
   <td>{{p.propertyTitle}}<br><small *ngIf="p.invoiceNumber">{{p.invoiceNumber}}</small><small *ngIf="p.billType"> · {{p.billType}}</small></td>
   <td><span class="chip">{{p.type}}</span></td>
   <td><small>{{p.direction==='IN'?p.payerName:(p.payeeName||'RentMove')}}</small></td>
   <td><small>{{p.method.replace('_',' ')}}</small></td>
   <td><small>{{p.reference}}</small></td>
   <td><strong [ngClass]="p.direction==='IN'?'':'muted'">{{p.direction==='IN'?'+':'−'}} ₹{{p.amount|number:'1.0-0'}}</strong></td>
  </tr></tbody></table>
 </div>
</main>`})
export class PaymentsComponent {
  http=inject(HttpClient); items:Payment[]=[]; error='';
  constructor(){this.http.get<Payment[]>(`${api}/payments`).subscribe({next:x=>this.items=x,error:e=>this.error=message(e,'Please log in.')});}
  get received(){return this.items.filter(p=>p.direction==='IN').reduce((s,p)=>s+p.amount,0);}
  get paidOut(){return this.items.filter(p=>p.direction==='OUT').reduce((s,p)=>s+p.amount,0);}
}

@Component({standalone:true,imports:[CommonModule],template:`
<main class="wrap narrow">
 
 <h1>Premium</h1>
 <p class="muted">Premium gives owners analytics, per-property and per-stay payouts, priority placement with a Premium host badge, and lower commission — {{plan?.premiumCommissionPercent ?? 2}}% instead of {{plan?.freeCommissionPercent ?? 5}}% on a long-term signing, and {{plan?.stayPremiumCommissionPercent ?? 7}}% instead of {{plan?.stayFreeCommissionPercent ?? 10}}% on short stays.</p>
 <p class="notice" *ngIf="notice">{{notice}}</p><p class="error" *ngIf="error">{{error}}</p>
 <div class="panel pad" *ngIf="plan">
  <div class="split">
   <div>
    <h2>Current plan: <span class="chip" [ngClass]="plan.premium?'PREMIUM':'FREE'">{{plan.plan}}</span></h2>
    <p *ngIf="plan.premium && plan.expiresAt" class="muted">Renews / expires {{plan.expiresAt|date:'mediumDate'}}. Cancel anytime.</p>
    <p *ngIf="!plan.premium" class="muted">You are on the free plan. Upgrade to unlock per-property analytics.</p>
    <button *ngIf="!plan.premium" (click)="subscribe()">Upgrade to Premium · ₹{{plan.premiumPricePerMonth|number:'1.0-0'}}/month</button>
    <button *ngIf="plan.premium" class="secondary" (click)="cancel()">Cancel Premium</button>
   </div>
   <div class="plan-compare">
    <div><strong>Free</strong><p>₹0/month</p><ul><li>{{plan.freeCommissionPercent}}% long-term signing commission</li><li>{{plan.stayFreeCommissionPercent}}% short-stay commission</li><li>Rent, invoices, bills, payment ledger</li><li>Portfolio totals</li></ul></div>
    <div class="featured"><strong>Premium</strong><p>₹{{plan.premiumPricePerMonth|number:'1.0-0'}}/month</p><ul><li><b>{{plan.premiumCommissionPercent}}% long-term signing commission</b></li><li><b>{{plan.stayPremiumCommissionPercent}}% short-stay commission</b></li><li>Revenue & occupancy analytics</li><li>Per-property and per-stay payout statements</li><li>Priority placement + Premium host badge</li></ul></div>
   </div>
  </div>
 </div>
 <p class="muted">Subscription payments are simulated in this build. Commission rates apply to agreements and stays accepted while Premium is active; payouts and subscription charges are not automated in this demo.</p>
</main>`})
export class PremiumComponent {
  http=inject(HttpClient); plan?:Plan; notice=''; error='';
  constructor(){this.load();}
  load(){this.http.get<Plan>(`${api}/subscription`).subscribe({next:x=>this.plan=x,error:e=>this.error=message(e,'Owner login required.')});}
  subscribe(){this.http.post<Plan>(`${api}/subscription/subscribe`,{plan:'PREMIUM'}).subscribe({next:x=>{this.plan=x;this.notice='Premium activated (mock payment). Your next agreement uses the reduced commission.';this.error='';},error:e=>this.error=message(e,'Could not activate Premium.')});}
  cancel(){this.http.post<Plan>(`${api}/subscription/cancel`,{}).subscribe({next:x=>{this.plan=x;this.notice='Premium cancelled. The free commission applies to future agreements.';},error:e=>this.error=message(e,'Could not cancel.')});}
}
