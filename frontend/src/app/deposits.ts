import { downloadFile } from './download';
import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';

const api = '/api';
const message = (e: any, fallback: string) => e?.error?.detail || e?.error?.message || e?.error?.title || fallback;
const today = () => new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' });

interface Deduction { id: number; category: string; description: string; amount: number; inspectionItemId?: number }
interface Deposit {
  agreementId: number; propertyId: number; propertyTitle: string; ownerName: string; tenantName: string; myRole: 'OWNER' | 'TENANT';
  agreementStatus: string; agreedAmount: number; receivedAmount: number; receivedOn?: string; status: string;
  deductions: Deduction[]; deductionsTotal: number; refund: number; shortfall: number; proposedAt?: string; proposedRefund?: number;
  tenantNote?: string; tenantRespondedAt?: string; refundedAmount?: number; refundedOn?: string; refundMethod?: string;
  refundReference?: string; tenancyEnd?: string; refundDueBy?: string; refundOverdue: boolean; canPropose: boolean;
}
interface Item { id?: number; area: string; item: string; condition: string; notes?: string; photos: string[] }
interface Inspection {
  id: number; agreementId: number; kind: 'MOVE_IN' | 'MOVE_OUT'; inspectedOn: string; status: string; createdByName: string;
  mine: boolean; canEdit: boolean; canRespond: boolean; meterReadings?: string; generalNotes?: string; submittedAt?: string;
  responseComment?: string; respondedByName?: string; respondedAt?: string; items: Item[];
}
/** Per-deposit form state, kept apart from server data so a reload does not wipe what the user typed. */
interface Forms {
  receipt: { amount: number | null; receivedOn: string; method: string; reference: string };
  deduction: { category: string; description: string; amount: number | null; inspectionItemId?: number };
  refund: { method: string; reference: string; refundedOn: string };
  disputeNote: string;
}

const STATUS_TEXT: Record<string, string> = {
  AWAITING: 'Awaiting deposit', HELD: 'Held', SETTLEMENT_PROPOSED: 'Settlement proposed', ACCEPTED: 'Settlement accepted',
  DISPUTED: 'Settlement disputed', SETTLED: 'Settled'
};
const CONDITIONS = ['GOOD', 'FAIR', 'DAMAGED', 'MISSING', 'NOT_APPLICABLE'];

@Component({
  standalone: true, imports: [CommonModule, FormsModule], template: `
<main class="wrap">
 <div class="section-head"><div><h1>Deposits & inspections</h1></div></div>
 <p class="muted">Record the deposit when it is paid, note the condition of the home at move-in and move-out, and settle the deposit after the tenancy ends. The refund is due within 30 days of the tenancy ending.</p>
 <p class="notice" *ngIf="notice">{{notice}}</p><p class="error" *ngIf="error">{{error}}</p>
 <p class="muted" *ngIf="loaded && !deposits.length">No deposits yet. They appear here once a tenancy with a security deposit is active.</p>

 <section class="panel" *ngFor="let d of deposits" style="margin-bottom:22px">
  <div class="section-head" style="margin-bottom:8px">
   <div><h2 style="margin:0">{{d.propertyTitle}}</h2><p class="muted" style="margin:4px 0 0">{{d.myRole==='OWNER'?'Tenant: '+d.tenantName:'Owner: '+d.ownerName}} · tenancy {{d.agreementStatus.toLowerCase()}}</p></div>
   <span class="chip" [ngClass]="chipClass(d.status)">{{statusText(d.status)}}</span>
  </div>

  <div class="stat-grid">
   <div class="stat"><span>Agreed</span><strong>₹{{d.agreedAmount|number:'1.0-0'}}</strong></div>
   <div class="stat"><span>Received</span><strong>₹{{d.receivedAmount|number:'1.0-0'}}</strong><small *ngIf="d.receivedOn" class="muted">on {{d.receivedOn}}</small></div>
   <div class="stat"><span>Deductions</span><strong>₹{{d.deductionsTotal|number:'1.0-0'}}</strong></div>
   <div class="stat"><span>{{d.status==='SETTLED'?'Refunded':'Refund'}}</span><strong>₹{{(d.status==='SETTLED'?d.refundedAmount:d.refund)|number:'1.0-0'}}</strong><small *ngIf="d.shortfall>0" class="warn">₹{{d.shortfall|number:'1.0-0'}} owed beyond the deposit</small></div>
  </div>
  <p *ngIf="d.tenancyEnd" [class.warn]="d.refundOverdue" class="muted">Tenancy ended {{d.tenancyEnd}}. Refund due by <strong>{{d.refundDueBy}}</strong><span *ngIf="d.refundOverdue"> (overdue)</span>.</p>
  <p *ngIf="d.status==='SETTLED'" class="muted">Settled on {{d.refundedOn}}<span *ngIf="d.refundMethod"> by {{d.refundMethod.replace('_',' ').toLowerCase()}}</span><span *ngIf="d.refundReference"> (ref {{d.refundReference}})</span>.</p>
  <p *ngIf="d.tenantNote" class="notice" style="white-space:pre-wrap"><strong>Tenant {{d.status==='DISPUTED'?'disputed':'noted'}}:</strong> {{d.tenantNote}}</p>

  <!-- owner: record receipt -->
  <form *ngIf="d.myRole==='OWNER' && (d.status==='AWAITING'||d.status==='HELD') && d.receivedAmount<d.agreedAmount" class="toolbar" (ngSubmit)="receipt(d)" style="flex-wrap:wrap;gap:8px;margin:12px 0">
   <strong style="width:100%">Record deposit received</strong>
   <input type="number" min="1" [(ngModel)]="f(d).receipt.amount" name="amt" placeholder="Amount" style="max-width:140px" aria-label="Amount received">
   <input type="date" [(ngModel)]="f(d).receipt.receivedOn" name="on" [max]="todayIso" style="max-width:170px" aria-label="Date received">
   <select [(ngModel)]="f(d).receipt.method" name="m" style="max-width:170px" aria-label="Payment method"><option value="BANK_TRANSFER">Bank transfer</option><option value="UPI">UPI</option><option value="CASH">Cash</option></select>
   <input [(ngModel)]="f(d).receipt.reference" name="ref" maxlength="120" placeholder="Reference (optional)" style="max-width:200px">
   <button type="submit">Record</button>
  </form>

  <!-- deductions -->
  <ng-container *ngIf="d.receivedAmount>0">
   <h3>Deductions</h3>
   <p class="muted" *ngIf="!d.deductions.length">None.</p>
   <table class="data" *ngIf="d.deductions.length">
    <tr *ngFor="let x of d.deductions"><td><span class="chip">{{x.category.replace('_',' ')}}</span></td><td>{{x.description}}</td><td><strong>₹{{x.amount|number:'1.0-2'}}</strong></td>
     <td><button *ngIf="ownerEditing(d)" class="secondary" (click)="removeDeduction(d,x)">Remove</button></td></tr>
   </table>
   <ng-container *ngIf="ownerEditing(d)">
    <form class="toolbar" (ngSubmit)="addDeduction(d)" style="flex-wrap:wrap;gap:8px;margin:12px 0">
     <select [(ngModel)]="f(d).deduction.category" name="cat" style="max-width:160px" aria-label="Category"><option value="DAMAGE">Damage</option><option value="CLEANING">Cleaning</option><option value="UNPAID_RENT">Unpaid rent</option><option value="UNPAID_BILLS">Unpaid bills</option><option value="OTHER">Other</option></select>
     <input [(ngModel)]="f(d).deduction.description" name="desc" maxlength="300" placeholder="What for" style="flex:1;min-width:200px">
     <input type="number" min="1" [(ngModel)]="f(d).deduction.amount" name="damt" placeholder="Amount" style="max-width:120px" aria-label="Deduction amount">
     <button type="submit">Add deduction</button>
     <button type="button" class="secondary" (click)="addUnpaid(d)">Add unpaid rent & bills</button>
    </form>
    <p class="muted" *ngIf="f(d).deduction.inspectionItemId">Linked to a move-out inspection item. <a href="" (click)="$event.preventDefault();f(d).deduction.inspectionItemId=undefined">Unlink</a></p>
    <div class="actions">
     <button [disabled]="!d.canPropose" (click)="propose(d)">Propose settlement</button>
     <span class="muted" *ngIf="!d.tenancyEnd">You can propose the settlement once the tenancy has ended.</span>
    </div>
   </ng-container>
  </ng-container>

  <!-- tenant: respond -->
  <div *ngIf="d.myRole==='TENANT' && d.status==='SETTLEMENT_PROPOSED'" class="owner-terms">
   <strong>{{d.ownerName}} proposes refunding ₹{{d.proposedRefund|number:'1.0-2'}}.</strong>
   <p class="muted">Check the deductions above against the inspections below. Accept, or dispute with your reasons.</p>
   <textarea [(ngModel)]="f(d).disputeNote" maxlength="1000" placeholder="If you disagree, say which deductions and why" style="width:100%;min-height:70px"></textarea>
   <div class="actions"><button (click)="respond(d,true)">Accept settlement</button><button class="secondary" (click)="respond(d,false)">Dispute</button></div>
  </div>

  <!-- owner: refund -->
  <form *ngIf="d.myRole==='OWNER' && (d.status==='SETTLEMENT_PROPOSED'||d.status==='ACCEPTED'||d.status==='DISPUTED')" class="toolbar" (ngSubmit)="refund(d)" style="flex-wrap:wrap;gap:8px;margin:12px 0">
   <strong style="width:100%">{{d.proposedRefund! > 0 ? 'Record refund of ₹'+(d.proposedRefund|number:'1.0-2')+' to '+d.tenantName : 'Close with no refund'}}</strong>
   <select [(ngModel)]="f(d).refund.method" name="rm" style="max-width:170px" aria-label="Refund method"><option value="BANK_TRANSFER">Bank transfer</option><option value="UPI">UPI</option><option value="CASH">Cash</option></select>
   <input [(ngModel)]="f(d).refund.reference" name="rr" maxlength="120" placeholder="Reference (optional)" style="max-width:200px">
   <input type="date" [(ngModel)]="f(d).refund.refundedOn" name="ro" [max]="todayIso" style="max-width:170px" aria-label="Refund date">
   <button type="submit">{{d.proposedRefund! > 0 ? 'Record refund' : 'Settle'}}</button>
   <span class="muted" *ngIf="d.status==='SETTLEMENT_PROPOSED'">Waiting for the tenant to accept; you can still record it.</span>
  </form>

  <!-- inspections -->
  <h3>Inspections</h3>
  <div class="actions" style="margin-bottom:10px">
   <ng-container *ngFor="let k of kinds">
    <button *ngIf="!inspection(d,k)" class="secondary" (click)="startInspection(d,k)">Start {{kindText(k)}} inspection</button>
   </ng-container>
  </div>
  <div *ngFor="let i of inspectionsFor(d)" class="owner-terms">
   <div class="section-head" style="margin-bottom:6px"><strong>{{kindText(i.kind) | titlecase}} inspection · {{i.inspectedOn}}</strong><button class="secondary" style="margin-left:auto;margin-right:8px;min-height:28px;padding:3px 10px;font-size:12px" (click)="pdf(i)">PDF</button><span class="chip" [ngClass]="chipClass(i.status)">{{i.status}}</span></div>
   <p class="muted" style="margin-top:0">Started by {{i.mine?'you':i.createdByName}}<span *ngIf="i.respondedByName"> · {{i.status==='DISPUTED'?'disputed':'acknowledged'}} by {{i.respondedByName}}</span></p>
   <p *ngIf="i.responseComment" class="notice" style="white-space:pre-wrap">{{i.responseComment}}</p>

   <ng-container *ngIf="i.canEdit; else readonly">
    <div class="toolbar" style="flex-wrap:wrap;gap:8px">
     <label>Date <input type="date" [(ngModel)]="i.inspectedOn" style="max-width:170px"></label>
     <label style="flex:1;min-width:220px">Meter readings <input [(ngModel)]="i.meterReadings" maxlength="500" placeholder="Electricity 4821, water 1203"></label>
    </div>
    <table class="data" style="margin-top:10px">
     <thead><tr><th>Area</th><th>Item</th><th>Condition</th><th>Notes</th><th>Photos</th><th></th></tr></thead>
     <tr *ngFor="let it of i.items; let n = index">
      <td><input [(ngModel)]="it.area" maxlength="60" style="min-width:110px" aria-label="Area"></td>
      <td><input [(ngModel)]="it.item" maxlength="80" style="min-width:150px" aria-label="Item"></td>
      <td><select [(ngModel)]="it.condition" aria-label="Condition"><option *ngFor="let c of conditions" [value]="c">{{conditionText(c)}}</option></select></td>
      <td><input [(ngModel)]="it.notes" maxlength="1000" placeholder="Optional" style="min-width:150px" aria-label="Notes"></td>
      <td><div class="actions" style="flex-wrap:wrap">
       <a *ngFor="let p of it.photos; let pi = index" [href]="p" target="_blank" rel="noopener" style="position:relative"><img [src]="p" alt="Photo" style="width:44px;height:44px;object-fit:cover;border-radius:6px"></a>
       <label *ngIf="it.photos.length<6" class="btn secondary" style="padding:4px 8px;font-size:12px;cursor:pointer">+ Photo<input type="file" accept="image/jpeg,image/png,image/webp" style="display:none" (change)="upload(it,$event)"></label>
       <button *ngIf="it.photos.length" class="secondary" style="padding:4px 8px;font-size:12px" (click)="it.photos.pop()">Remove last</button>
      </div></td>
      <td><button class="secondary" (click)="i.items.splice(n,1)" aria-label="Remove row">✕</button></td>
     </tr>
    </table>
    <textarea [(ngModel)]="i.generalNotes" maxlength="2000" placeholder="General notes (optional)" style="width:100%;margin-top:10px;min-height:60px"></textarea>
    <div class="actions" style="margin-top:10px">
     <button class="secondary" (click)="i.items.push({area:'',item:'',condition:'GOOD',notes:'',photos:[]})">Add row</button>
     <button class="secondary" (click)="saveInspection(i)">Save draft</button>
     <button (click)="submitInspection(i)">Submit to {{d.myRole==='OWNER'?d.tenantName:d.ownerName}}</button>
     <button class="secondary" (click)="deleteInspection(i)">Delete</button>
    </div>
   </ng-container>
   <ng-template #readonly>
    <p *ngIf="i.meterReadings" class="muted">Meter readings: {{i.meterReadings}}</p>
    <table class="data">
     <thead><tr><th>Area</th><th>Item</th><th>Condition</th><th>Notes</th><th>Photos</th><th *ngIf="canDeductFrom(d,i)"></th></tr></thead>
     <tr *ngFor="let it of i.items">
      <td>{{it.area}}</td><td>{{it.item}}</td>
      <td><span class="chip" [ngClass]="it.condition==='DAMAGED'||it.condition==='MISSING'?'OVERDUE':it.condition==='FAIR'?'PENDING':'ACTIVE'">{{conditionText(it.condition)}}</span></td>
      <td>{{it.notes}}</td>
      <td><a *ngFor="let p of it.photos" [href]="p" target="_blank" rel="noopener"><img [src]="p" alt="Photo" style="width:44px;height:44px;object-fit:cover;border-radius:6px;margin-right:4px"></a></td>
      <td *ngIf="canDeductFrom(d,i)"><button *ngIf="it.condition==='DAMAGED'||it.condition==='MISSING'" class="secondary" (click)="deductFor(d,it)">Deduct</button></td>
     </tr>
    </table>
    <p *ngIf="i.generalNotes" class="muted" style="white-space:pre-wrap">{{i.generalNotes}}</p>
    <div *ngIf="i.canRespond" style="margin-top:10px">
     <textarea [(ngModel)]="responseNote[i.id]" maxlength="1000" placeholder="Comment (needed if you dispute)" style="width:100%;min-height:60px"></textarea>
     <div class="actions"><button (click)="respondInspection(i,true)">Acknowledge</button><button class="secondary" (click)="respondInspection(i,false)">Dispute</button></div>
    </div>
   </ng-template>
  </div>
 </section>
</main>`
})
export class DepositsComponent {
  http = inject(HttpClient);
  deposits: Deposit[] = []; inspections: Record<number, Inspection[]> = {}; forms: Record<number, Forms> = {};
  responseNote: Record<number, string> = {};
  loaded = false; notice = ''; error = ''; todayIso = today();
  kinds: ('MOVE_IN' | 'MOVE_OUT')[] = ['MOVE_IN', 'MOVE_OUT']; conditions = CONDITIONS;

  constructor() { this.load(); }

  load() {
    this.http.get<Deposit[]>(`${api}/deposits`).subscribe({
      next: list => { this.deposits = list; this.loaded = true; list.forEach(d => this.loadInspections(d.agreementId)); },
      error: e => { this.error = message(e, 'Please log in.'); this.loaded = true; }
    });
  }
  private loadInspections(agreementId: number) {
    this.http.get<Inspection[]>(`${api}/inspections`, { params: { agreementId } }).subscribe({
      next: list => this.inspections[agreementId] = list, error: () => this.inspections[agreementId] = []
    });
  }
  private replace(d: Deposit) { const i = this.deposits.findIndex(x => x.agreementId === d.agreementId); if (i >= 0) this.deposits[i] = d; }
  private ok(text: string) { return (d: Deposit) => { this.replace(d); this.notice = text; this.error = ''; }; }
  private fail(fallback: string) { return (e: any) => { this.error = message(e, fallback); this.notice = ''; }; }

  f(d: Deposit): Forms {
    return this.forms[d.agreementId] ??= {
      receipt: { amount: Math.max(0, d.agreedAmount - d.receivedAmount) || null, receivedOn: today(), method: 'BANK_TRANSFER', reference: '' },
      deduction: { category: 'DAMAGE', description: '', amount: null },
      refund: { method: 'BANK_TRANSFER', reference: '', refundedOn: today() }, disputeNote: ''
    };
  }
  statusText(s: string) { return STATUS_TEXT[s] || s; }
  chipClass(s: string) {
    return ({ AWAITING: 'PENDING', HELD: 'ACTIVE', SETTLEMENT_PROPOSED: 'PENDING', ACCEPTED: 'ACTIVE', DISPUTED: 'OVERDUE', SETTLED: 'PAID',
      SUBMITTED: 'PENDING', ACKNOWLEDGED: 'ACTIVE' } as Record<string, string>)[s] || s;
  }
  kindText(k: string) { return k === 'MOVE_IN' ? 'move-in' : 'move-out'; }
  conditionText(c: string) { return c === 'NOT_APPLICABLE' ? 'N/A' : c.charAt(0) + c.slice(1).toLowerCase(); }
  ownerEditing(d: Deposit) { return d.myRole === 'OWNER' && d.receivedAmount > 0 && d.status !== 'SETTLED' && d.status !== 'AWAITING'; }
  inspectionsFor(d: Deposit) { return this.inspections[d.agreementId] || []; }
  inspection(d: Deposit, k: string) { return this.inspectionsFor(d).find(i => i.kind === k); }
  canDeductFrom(d: Deposit, i: Inspection) { return i.kind === 'MOVE_OUT' && i.status !== 'DRAFT' && this.ownerEditing(d); }

  // ---- deposit actions
  receipt(d: Deposit) {
    const r = this.f(d).receipt;
    this.http.post<Deposit>(`${api}/deposits/${d.agreementId}/receipt`, r).subscribe({
      next: x => { this.ok(`Recorded ₹${r.amount} received.`)(x); delete this.forms[d.agreementId]; }, error: this.fail('Could not record the deposit.')
    });
  }
  addDeduction(d: Deposit) {
    const r = this.f(d).deduction;
    this.http.post<Deposit>(`${api}/deposits/${d.agreementId}/deductions`, r).subscribe({
      next: x => { this.ok('Deduction added.')(x); this.f(d).deduction = { category: 'DAMAGE', description: '', amount: null }; },
      error: this.fail('Could not add the deduction.')
    });
  }
  removeDeduction(d: Deposit, x: Deduction) {
    this.http.delete<Deposit>(`${api}/deposits/${d.agreementId}/deductions/${x.id}`).subscribe({ next: this.ok('Deduction removed.'), error: this.fail('Could not remove it.') });
  }
  addUnpaid(d: Deposit) {
    this.http.post<Deposit>(`${api}/deposits/${d.agreementId}/deductions/unpaid`, {}).subscribe({ next: this.ok('Unpaid rent and bills added.'), error: this.fail('Could not add unpaid items.') });
  }
  propose(d: Deposit) {
    if (!confirm(`Propose refunding ₹${d.refund} to ${d.tenantName}? They will be emailed the deductions.`)) return;
    this.http.post<Deposit>(`${api}/deposits/${d.agreementId}/propose`, {}).subscribe({ next: this.ok('Settlement proposed. The tenant has been emailed.'), error: this.fail('Could not propose the settlement.') });
  }
  respond(d: Deposit, accept: boolean) {
    this.http.post<Deposit>(`${api}/deposits/${d.agreementId}/respond`, { accept, note: this.f(d).disputeNote }).subscribe({
      next: this.ok(accept ? 'You accepted the settlement.' : 'Your dispute was sent to the owner.'), error: this.fail('Could not send your response.')
    });
  }
  refund(d: Deposit) {
    this.http.post<Deposit>(`${api}/deposits/${d.agreementId}/refund`, this.f(d).refund).subscribe({ next: this.ok('Deposit settled.'), error: this.fail('Could not record the refund.') });
  }
  deductFor(d: Deposit, it: Item) {
    const r = this.f(d).deduction;
    r.category = 'DAMAGE'; r.description = `${it.area} - ${it.item}${it.notes ? ': ' + it.notes : ''}`.slice(0, 300); r.inspectionItemId = it.id;
    this.notice = 'Enter the amount for this item and press Add deduction.';
  }

  // ---- inspections
  startInspection(d: Deposit, kind: string) {
    this.http.post<Inspection>(`${api}/inspections`, { agreementId: d.agreementId, kind }).subscribe({
      next: () => { this.loadInspections(d.agreementId); this.notice = `${kind === 'MOVE_IN' ? 'Move-in' : 'Move-out'} inspection started from the standard checklist. Mark anything that is not in good condition.`; this.error = ''; },
      error: this.fail('Could not start the inspection.')
    });
  }
  private body(i: Inspection) {
    return { inspectedOn: i.inspectedOn, meterReadings: i.meterReadings, generalNotes: i.generalNotes,
      items: i.items.map(it => ({ area: it.area, item: it.item, condition: it.condition, notes: it.notes, photos: it.photos })) };
  }
  saveInspection(i: Inspection, then?: () => void) {
    this.http.put<Inspection>(`${api}/inspections/${i.id}`, this.body(i)).subscribe({
      next: () => { if (then) then(); else { this.loadInspections(i.agreementId); this.notice = 'Draft saved.'; this.error = ''; } },
      error: this.fail('Could not save the inspection. Every row needs an area and an item.')
    });
  }
  submitInspection(i: Inspection) {
    if (!confirm('Submit this inspection? It cannot be changed afterwards.')) return;
    this.saveInspection(i, () => this.http.post<Inspection>(`${api}/inspections/${i.id}/submit`, {}).subscribe({
      next: () => { this.loadInspections(i.agreementId); this.notice = 'Inspection submitted. The other party has been emailed.'; this.error = ''; },
      error: this.fail('Could not submit the inspection.')
    }));
  }
  deleteInspection(i: Inspection) {
    if (!confirm('Delete this draft inspection?')) return;
    this.http.delete(`${api}/inspections/${i.id}`).subscribe({ next: () => { this.loadInspections(i.agreementId); this.notice = 'Draft deleted.'; }, error: this.fail('Could not delete it.') });
  }
  respondInspection(i: Inspection, accept: boolean) {
    this.http.post<Inspection>(`${api}/inspections/${i.id}/respond`, { accept, comment: this.responseNote[i.id] }).subscribe({
      next: () => { this.loadInspections(i.agreementId); this.notice = accept ? 'Inspection acknowledged.' : 'Your dispute was sent.'; this.error = ''; },
      error: this.fail('Could not send your response.')
    });
  }
  pdf(i: Inspection) {
    downloadFile(this.http, `${api}/inspections/${i.id}/pdf`, `inspection-${i.id}.pdf`, m => this.error = m);
  }
  upload(it: Item, ev: Event) {
    const file = (ev.target as HTMLInputElement).files?.[0]; (ev.target as HTMLInputElement).value = '';
    if (!file) return;
    const form = new FormData(); form.append('file', file);
    this.http.post<{ url: string }>(`${api}/uploads/images?private=true`, form).subscribe({
      next: r => { it.photos.push(r.url); this.notice = 'Photo added. Save the draft to keep it.'; this.error = ''; },
      error: this.fail('Could not upload the photo (JPG, PNG or WebP up to 8 MB).')
    });
  }
}
