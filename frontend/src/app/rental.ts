import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { ActivatedRoute, RouterLink } from '@angular/router';

declare const Razorpay: any;
const api = '/api';
const role = () => localStorage.getItem('rentmove_role') || '';
const message = (e: any, fallback: string) => e?.error?.detail || e?.error?.message || e?.error?.title || fallback;

export interface Agreement {
  id: number; propertyId: number; propertyTitle: string; city: string; ownerName: string; ownerEmail: string;
  tenantName: string; tenantEmail: string; status: string; termType: string; rentAmount: number; depositAmount: number;
  billingDay: number; startDate: string; endDate?: string; commissionPercent: number; commissionAmount: number;
  commissionStatus: string; autoDebitEnabled: boolean; mandateMethod?: string; mandateReference?: string; notes?: string;
  createdAt: string; signedAt?: string; terminatedAt?: string;
}
export interface Invoice {
  id: number; invoiceNumber: string; agreementId: number; propertyId: number; propertyTitle: string; tenantName: string;
  tenantEmail: string; ownerName: string; periodStart: string; periodEnd: string; dueDate: string; amount: number;
  amountPaid: number; balance: number; status: string; overdue: boolean; paidAt?: string; createdAt: string;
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
}
interface PropertyOption { id: number; title: string; city: string; category: string; status: string; }
interface ReceivedEnquiry {id:number;propertyId:number;propertyCategory:string;propertyStatus:string;senderEmail:string}

@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`
<main class="wrap">
 <div class="section-head"><div><p class="eyebrow">YOUR TENANCIES</p><h1>Agreements</h1><p class="muted">{{owner?'Create and manage tenancy agreements.':'Review invitations, terms and active agreements.'}}</p></div><a *ngIf="owner" class="btn" routerLink="/dashboard">Dashboard</a></div>
 <p class="notice" *ngIf="notice">{{notice}}</p><p class="error" *ngIf="error">{{error}}</p>

 <section class="panel pad" *ngIf="owner">
  <h2>New agreement</h2>
  <p class="muted">Send a contract to a registered tenant. Rent invoices start once the tenant accepts; our commission is then charged to you once.</p>
  <p class="notice" *ngIf="fromEnquiry">Preparing an agreement from an enquiry. Review the property, tenant and terms before creating the draft. The tenant must still accept it.</p>
  <div class="form-grid">
   <div><label>Property</label><select [(ngModel)]="form.propertyId"><option [ngValue]="null">Select rental property</option><option *ngFor="let p of properties" [ngValue]="p.id">{{p.title}} · {{p.city}}</option></select></div>
   <div><label>Tenant email</label><input [(ngModel)]="form.tenantEmail" placeholder="tenant@example.com"></div>
   <div><label>Monthly rent (₹)</label><input type="number" min="1" [(ngModel)]="form.rentAmount"></div>
   <div><label>Security deposit (₹)</label><input type="number" min="0" [(ngModel)]="form.depositAmount"></div>
   <div><label>Term</label><select [(ngModel)]="form.termType"><option value="LONG_TERM">Long term</option><option value="SHORT_TERM">Short term</option></select></div>
   <div><label>Billing day</label><input type="number" min="1" max="28" [(ngModel)]="form.billingDay"></div>
   <div><label>Start date</label><input type="date" [(ngModel)]="form.startDate"></div>
   <div><label>End date (inclusive; optional)</label><input type="date" [(ngModel)]="form.endDate"></div>
  </div>
  <label class="field-label">Notes</label>
  <textarea [(ngModel)]="form.notes" placeholder="Deposit terms, notice period, house rules..."></textarea>
  <button style="margin-top:12px" (click)="create()">Create draft agreement</button>
 </section>

 <div class="toolbar" *ngIf="!owner && agreements.length" style="margin:18px 0">
  <span class="muted">Auto-debit mandate:</span>
  <select [(ngModel)]="mandateMethod" style="max-width:220px"><option value="UPI_AUTOPAY">UPI AutoPay</option><option value="ENACH">eNACH bank mandate</option><option value="CARD_MANDATE">Card mandate</option></select>
 </div>

 <p *ngIf="!agreements.length" class="muted">No agreements yet.</p>
 <div class="panel" style="overflow:auto" *ngIf="agreements.length">
  <table class="data">
   <thead><tr><th>Property</th><th>{{owner?'Tenant':'Owner'}}</th><th>Rent & term</th><th>Status</th><th *ngIf="owner">Commission</th><th>Actions</th></tr></thead>
   <tbody>
    <tr *ngFor="let a of agreements">
     <td><strong>{{a.propertyTitle}}</strong><br><small>{{a.city}}</small><br><small>{{a.startDate}} → {{a.endDate || 'open'}}</small></td>
     <td>{{owner?a.tenantName:a.ownerName}}<br><small>{{owner?a.tenantEmail:a.ownerEmail}}</small></td>
     <td><strong>₹{{a.rentAmount|number:'1.0-0'}}</strong>/mo<br><small>{{a.termType==='SHORT_TERM'?'Short term':'Long term'}} · deposit ₹{{a.depositAmount|number:'1.0-0'}}</small></td>
     <td><span class="chip" [ngClass]="a.status">{{a.status.replace('_',' ')}}</span><br><small *ngIf="a.autoDebitEnabled">Auto-debit: {{a.mandateMethod}}</small></td>
     <td *ngIf="owner">₹{{a.commissionAmount|number:'1.0-0'}}<br><small>{{a.commissionPercent}}% · {{a.commissionStatus}}</small></td>
     <td><div class="actions">
       <ng-container *ngIf="owner">
        <a class="btn secondary" [routerLink]="['/calendar',a.propertyId]">Calendar / hold</a>
       <button *ngIf="a.status==='DRAFT'" (click)="send(a)">Send to tenant</button>
       <button *ngIf="a.status==='ACTIVE' && a.commissionStatus==='PENDING'" class="secondary" (click)="settle(a)">Settle commission</button>
       <button *ngIf="a.status==='DRAFT'||a.status==='PENDING_TENANT'||a.status==='ACTIVE'" class="danger" (click)="terminate(a)">Close</button>
      </ng-container>
      <ng-container *ngIf="!owner">
       <button *ngIf="a.status==='PENDING_TENANT'" (click)="accept(a)">Accept agreement</button>
       <button *ngIf="a.status==='PENDING_TENANT'" class="secondary" (click)="decline(a)">Decline</button>
       <button *ngIf="a.status==='ACTIVE' && !a.autoDebitEnabled" (click)="enableMandate(a)">Enable auto-debit</button>
       <button *ngIf="a.status==='ACTIVE' && a.autoDebitEnabled" class="secondary" (click)="revokeMandate(a)">Revoke auto-debit</button>
       <button *ngIf="a.status==='ACTIVE'" class="danger" (click)="terminate(a)">End tenancy</button>
      </ng-container>
     </div>
     <small *ngIf="a.mandateReference">Mandate {{a.mandateReference}}</small>
     </td>
    </tr>
   </tbody>
  </table>
 </div>
 <p class="muted" *ngIf="owner">The tenant must already have a RentMove account. Registering takes a minute and keeps both sides accountable.</p>
</main>`})
export class RentalsComponent {
  http = inject(HttpClient); route=inject(ActivatedRoute); owner = role() === 'OWNER'; fromEnquiry=false;
  agreements: Agreement[] = []; properties: PropertyOption[] = []; notice = ''; error = ''; mandateMethod = 'UPI_AUTOPAY';
  form: any = { propertyId: null, tenantEmail: '', rentAmount: null, depositAmount: 0, termType: 'LONG_TERM', billingDay: new Date().getDate() > 28 ? 28 : new Date().getDate(), startDate: new Date().toISOString().slice(0,10), endDate: '', notes: '' };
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
  load(){ this.http.get<Agreement[]>(`${api}/agreements`).subscribe({next:x=>{this.agreements=x;this.error=''},error:e=>this.error=message(e,'Please log in.')}); if(this.owner) this.http.get<PropertyOption[]>(`${api}/properties/mine`).subscribe(x=>this.properties=x.filter(p=>p.category==='RENT')); }
  create(){
    if(!this.form.propertyId||!this.form.tenantEmail||!this.form.rentAmount){this.error='Choose a property, tenant email and monthly rent.';return;}
    const body={...this.form, depositAmount:this.form.depositAmount||0, endDate:this.form.endDate||null};
    this.http.post(`${api}/agreements`,body).subscribe({next:()=>{this.notice='Draft agreement created. Send it to the tenant when ready.';this.error='';this.form.tenantEmail='';this.load();},error:e=>this.error=message(e,'Could not create the agreement.')});
  }
  send(a:Agreement){ this.act(a,'send','Agreement sent to the tenant.'); }
  accept(a:Agreement){ this.act(a,'accept','Agreement accepted. Rent invoices are now live.'); }
  decline(a:Agreement){ this.act(a,'decline','Invitation declined.'); }
  terminate(a:Agreement){ this.act(a,'terminate','Agreement closed.'); }
  settle(a:Agreement){ this.act(a,'commission/settle','Commission recorded as paid (mock settlement).'); }
  private act(a:Agreement,action:string,text:string){ this.http.post(`${api}/agreements/${a.id}/${action}`,{}).subscribe({next:()=>{this.notice=text;this.error='';this.load();},error:e=>this.error=message(e,'Action failed.')}); }
  enableMandate(a:Agreement){ this.http.post(`${api}/agreements/${a.id}/mandate`,{method:this.mandateMethod}).subscribe({next:()=>{this.notice='Auto-debit mandate activated.';this.error='';this.load();},error:e=>this.error=message(e,'Could not enable auto-debit.')}); }
  revokeMandate(a:Agreement){ this.http.post(`${api}/agreements/${a.id}/mandate/revoke`,{}).subscribe({next:()=>{this.notice='Auto-debit mandate revoked.';this.load();},error:e=>this.error=message(e,'Could not revoke auto-debit.')}); }
}

@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`
<main class="wrap">
 <div class="section-head"><div><p class="eyebrow">RENT LEDGER</p><h1>Rent & bills</h1></div><div class="actions"><a class="btn secondary" routerLink="/bills">Utility bills</a><a class="btn secondary" routerLink="/payments">Payment history</a></div></div>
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

 <p *ngIf="!invoices.length" class="muted">No rent invoices yet. Invoices appear when an agreement becomes active.</p>
 <div class="panel" style="overflow:auto" *ngIf="invoices.length">
  <table class="data">
   <thead><tr><th>Invoice</th><th>Property</th><th>Period</th><th>Due</th><th>Amount</th><th>Status</th><th></th></tr></thead>
   <tbody><tr *ngFor="let i of invoices">
    <td><strong>{{i.invoiceNumber}}</strong><br><small>{{owner?i.tenantName:i.ownerName}}</small></td>
    <td>{{i.propertyTitle}}</td>
    <td><small>{{i.periodStart}} → {{i.periodEnd}}</small></td>
    <td>{{i.dueDate}}<br><small *ngIf="i.overdue" class="warn">Overdue</small></td>
    <td><strong>₹{{i.amount|number:'1.0-0'}}</strong><br><small>paid ₹{{i.amountPaid|number:'1.0-0'}}</small></td>
    <td><span class="chip" [ngClass]="i.status">{{i.status.replace('_',' ')}}</span></td>
    <td><div class="actions"><button *ngIf="i.balance>0" (click)="pay(i)">{{owner?'Record payment':'Simulate payment'}}</button><button *ngIf="!owner && i.balance>0" (click)="sandboxPay(i)">Razorpay test checkout</button></div></td>
   </tr></tbody>
  </table>
 </div>
 <p class="muted">Razorpay test checkout requires test credentials and uses no real funds. Simulated payments and auto-debit do not contact a provider.</p>
</main>`})
export class InvoicesComponent {
  http=inject(HttpClient); owner=role()==='OWNER'; invoices:Invoice[]=[]; method=this.owner?'CASH':'UPI'; notice=''; error='';
  constructor(){this.load();}
  load(){this.http.get<Invoice[]>(`${api}/invoices`).subscribe({next:x=>{this.invoices=x;this.error=''},error:e=>this.error=message(e,'Please log in.')});}
  get outstanding(){return this.invoices.filter(i=>i.balance>0&&i.status!=='VOID').reduce((s,i)=>s+i.balance,0);}
  get overdue(){return this.invoices.filter(i=>i.balance>0&&i.status!=='VOID'&&i.overdue).reduce((s,i)=>s+i.balance,0);}
  get openCount(){return this.invoices.filter(i=>i.balance>0&&i.status!=='VOID').length;}
  pay(i:Invoice){const path=this.owner?`${api}/invoices/${i.id}/record-payment`:`${api}/invoices/${i.id}/pay`;this.http.post(path,{method:this.method}).subscribe({next:()=>{this.notice=this.owner?'Payment recorded.':'Payment successful (mock).';this.error='';this.load();},error:e=>this.error=message(e,'Payment could not be recorded.')});}
  async sandboxPay(i:Invoice){
    this.error='';this.notice='';
    try {
      if(typeof Razorpay==='undefined') await new Promise<void>((resolve,reject)=>{const script=document.createElement('script');script.src='https://checkout.razorpay.com/v1/checkout.js';script.onload=()=>resolve();script.onerror=()=>reject(new Error('Could not load Razorpay Checkout.'));document.head.appendChild(script);});
      this.http.post<any>(`${api}/sandbox/razorpay/orders`,{invoiceId:i.id}).subscribe({next:o=>{
        const checkout=new Razorpay({key:o.keyId,amount:o.amount,currency:o.currency,order_id:o.orderId,name:'RentMove (test mode)',description:i.invoiceNumber,
          handler:(r:any)=>this.http.post(`${api}/sandbox/razorpay/verify`,{orderId:r.razorpay_order_id,paymentId:r.razorpay_payment_id,signature:r.razorpay_signature}).subscribe({next:()=>{this.notice='Razorpay test payment verified. No real funds were transferred.';this.load();},error:e=>this.error=message(e,'Verification failed; contact support before retrying.')}),
          modal:{ondismiss:()=>this.notice='Test checkout closed; no payment recorded.'}});
        checkout.on('payment.failed',(r:any)=>{this.error=r?.error?.description||'Razorpay test payment failed.';});
        checkout.open();
      },error:e=>this.error=message(e,'Could not create test order.')});
    } catch(e:any){this.error=e.message||'Could not load Razorpay Checkout.';}
  }
  runAutoDebit(){this.http.post<any>(`${api}/payments/auto-debit/run`,{}).subscribe({next:r=>{this.notice=`Auto-debit ran: ${r.paid} payment(s), ₹${r.total}.`+(r.attempts?.filter((a:any)=>a.status==='SKIPPED').length?` Some items were skipped due to mandate limits.`:'');this.load();},error:e=>this.error=message(e,'Auto-debit failed. Enable a mandate first.')});}
}

@Component({standalone:true,imports:[CommonModule,FormsModule,RouterLink],template:`
<main class="wrap">
 <div class="section-head"><div><p class="eyebrow">PROPERTY BILLS</p><h1>Water, power & upkeep</h1></div><a class="btn" routerLink="/invoices">Rent invoices</a></div>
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
 <div class="section-head"><div><p class="eyebrow">LEDGER</p><h1>Payment history</h1></div><a class="btn secondary" routerLink="/invoices">Rent invoices</a></div>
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
 <p class="eyebrow">RENTMOVE PREMIUM</p>
 <h1>The full picture of your portfolio.</h1>
 <p class="muted">Premium gives owners a per-property outlook — occupancy, rent collected, outstanding dues, utility arrears and next due dates — and halves the one-time commission when a tenancy is signed.</p>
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
    <div><strong>Free</strong><p>₹0/month</p><ul><li>{{plan.freeCommissionPercent}}% signing commission</li><li>Rent, invoices, bills, payment ledger</li><li>Portfolio totals</li></ul></div>
    <div class="featured"><strong>Premium</strong><p>₹{{plan.premiumPricePerMonth|number:'1.0-0'}}/month</p><ul><li><b>{{plan.premiumCommissionPercent}}% signing commission</b></li><li>Full per-property outlook</li><li>Occupancy, dues & next-due dates</li><li>Priority support (coming)</li></ul></div>
   </div>
  </div>
 </div>
 <p class="muted">Subscription payments are simulated in this build. Premium commission is applied to agreements accepted while Premium is active.</p>
</main>`})
export class PremiumComponent {
  http=inject(HttpClient); plan?:Plan; notice=''; error='';
  constructor(){this.load();}
  load(){this.http.get<Plan>(`${api}/subscription`).subscribe({next:x=>this.plan=x,error:e=>this.error=message(e,'Owner login required.')});}
  subscribe(){this.http.post<Plan>(`${api}/subscription/subscribe`,{plan:'PREMIUM'}).subscribe({next:x=>{this.plan=x;this.notice='Premium activated (mock payment). Your next agreement uses the reduced commission.';this.error='';},error:e=>this.error=message(e,'Could not activate Premium.')});}
  cancel(){this.http.post<Plan>(`${api}/subscription/cancel`,{}).subscribe({next:x=>{this.plan=x;this.notice='Premium cancelled. The free commission applies to future agreements.';},error:e=>this.error=message(e,'Could not cancel.')});}
}
