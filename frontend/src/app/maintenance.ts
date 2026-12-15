import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { getRole } from './session';

const api = '/api';
const message = (e: any, fallback: string) => e?.error?.detail || e?.error?.message || e?.error?.title || fallback;

interface Update { id: number; authorName: string; mine: boolean; body?: string; fromStatus?: string; toStatus?: string; at: string }
interface Request {
  id: number; agreementId: number; propertyTitle: string; ownerName: string; tenantName: string; myRole: 'OWNER' | 'TENANT';
  raisedByName: string; raisedByMe: boolean; title: string; description: string; category: string; priority: string; status: string;
  photos: string[]; vendorName?: string; vendorPhone?: string; visitOn?: string; cost?: number; costBorneBy?: string;
  createdAt: string; respondBy: string; overdue: boolean; startedAt?: string; resolvedAt?: string; closedAt?: string;
  allowedStatuses: string[]; updates: Update[];
}
interface Tenancy { id: number; propertyTitle: string; status: string; termType: string; ownerName: string; tenantName: string }
/** Per-request action form, kept apart from server data so a reload does not wipe what was typed. */
interface Vendor { id: number; name: string; trade: string; phone: string; area?: string; notes?: string; jobs: number; totalCost: number; lastJobAt?: string }
interface Action { comment: string; vendorName: string; vendorPhone: string; visitOn: string; cost: number | null; costBorneBy: string; note: string }

const CATEGORIES: [string, string][] = [['PLUMBING', 'Plumbing'], ['ELECTRICAL', 'Electrical'], ['LEAK_DAMP', 'Leak or damp'],
  ['APPLIANCE', 'Appliance'], ['CARPENTRY', 'Doors, windows, furniture'], ['PAINTING', 'Painting'], ['PEST_CONTROL', 'Pest control'],
  ['SECURITY', 'Locks and security'], ['OTHER', 'Other']];
const PRIORITIES: [string, string][] = [['URGENT', 'Urgent: no water or power, major leak, unsafe'], ['HIGH', 'High: affects daily use'],
  ['NORMAL', 'Normal'], ['LOW', 'Low: cosmetic']];
const STATUS_TEXT: Record<string, string> = { OPEN: 'Open', IN_PROGRESS: 'In progress', RESOLVED: 'Fixed, awaiting confirmation', CLOSED: 'Closed', CANCELLED: 'Cancelled' };

@Component({
  standalone: true, imports: [CommonModule, FormsModule], template: `
<main class="wrap">
 <div class="section-head"><div><h1>Repairs & maintenance</h1></div>
  <button *ngIf="tenancies.length && !showForm" (click)="showForm=true">Raise a request</button></div>
 <p class="muted">Raise a repair on an active tenancy with photos. The owner starts the work and marks it fixed; the tenant confirms the fix or reopens it. Every step is emailed to the other party. Suggested response times: urgent 1 day, high 3 days, normal 7 days, low 14 days.</p>
 <p class="notice" *ngIf="notice">{{notice}}</p><p class="error" *ngIf="error">{{error}}</p>

 <form *ngIf="showForm" class="panel stay-request-form" (ngSubmit)="create()" style="margin-bottom:22px">
  <h2 style="margin:0">New request</h2>
  <label>Tenancy
   <select [(ngModel)]="form.agreementId" name="ag" required>
    <option *ngFor="let t of tenancies" [ngValue]="t.id">{{t.propertyTitle}} · {{role==='OWNER' ? t.tenantName : t.ownerName}}</option>
   </select></label>
  <label>What needs fixing <input [(ngModel)]="form.title" name="title" maxlength="120" required placeholder="Kitchen tap leaking"></label>
  <div class="form-grid">
   <label>Category <select [(ngModel)]="form.category" name="cat"><option *ngFor="let c of categories" [value]="c[0]">{{c[1]}}</option></select></label>
   <label>Priority <select [(ngModel)]="form.priority" name="pri"><option *ngFor="let p of priorities" [value]="p[0]">{{p[1]}}</option></select></label>
  </div>
  <label>Details <textarea [(ngModel)]="form.description" name="desc" maxlength="2000" required placeholder="Where it is, since when, what you have tried"></textarea></label>
  <div class="actions" style="flex-wrap:wrap">
   <a *ngFor="let p of form.photos" [href]="p" target="_blank" rel="noopener"><img [src]="p" alt="Photo" class="thumb"></a>
   <label *ngIf="form.photos.length<6" class="btn secondary" style="cursor:pointer">+ Photo<input type="file" accept="image/jpeg,image/png,image/webp" style="display:none" (change)="upload($event)"></label>
   <button *ngIf="form.photos.length" type="button" class="secondary" (click)="form.photos.pop()">Remove last photo</button>
  </div>
  <div class="actions"><button type="submit" [disabled]="saving">Send request</button><button type="button" class="secondary" (click)="showForm=false">Cancel</button></div>
 </form>

 <div class="toolbar" *ngIf="requests.length" style="margin-bottom:12px">
  <label>Show <select [(ngModel)]="filter" name="filter" style="width:auto">
   <option value="OPEN">Open and in progress</option><option value="ALL">All requests</option></select></label>
 </div>
 <p class="muted" *ngIf="loaded && !visible.length">{{requests.length ? 'Nothing open. Choose "All requests" to see closed ones.' : tenancies.length ? 'No maintenance requests yet.' : 'Maintenance requests are available once you have an active tenancy.'}}</p>

 <section class="panel maint" *ngFor="let r of visible" style="margin-bottom:16px">
  <div class="section-head" style="margin-bottom:6px">
   <div><h2 style="margin:0;font-size:19px">{{r.title}}</h2>
    <p class="muted" style="margin:4px 0 0">{{r.propertyTitle}} · {{categoryText(r.category)}} · raised by {{r.raisedByMe?'you':r.raisedByName}} on {{r.createdAt|date:'d MMM y'}}</p></div>
   <div class="actions" style="gap:6px">
    <span class="chip" [ngClass]="priorityClass(r.priority)">{{r.priority}}</span>
    <span class="chip" [ngClass]="statusClass(r.status)">{{statusText(r.status)}}</span>
   </div>
  </div>
  <p *ngIf="r.overdue" class="error" style="margin:6px 0">Past the suggested response time ({{r.respondBy|date:'d MMM, h:mm a'}}).</p>
  <p class="preserve-lines" style="margin:8px 0">{{r.description}}</p>
  <div class="actions" *ngIf="r.photos.length" style="flex-wrap:wrap"><a *ngFor="let p of r.photos" [href]="p" target="_blank" rel="noopener"><img [src]="p" alt="Photo" class="thumb"></a></div>
  <p class="muted" *ngIf="r.vendorName || r.visitOn" style="margin:6px 0">
   <span *ngIf="r.vendorName">Vendor: <strong>{{r.vendorName}}</strong><span *ngIf="r.vendorPhone"> · <a [href]="'tel:'+r.vendorPhone">{{r.vendorPhone}}</a></span></span>
   <span *ngIf="r.visitOn"> · Visit {{r.visitOn|date:'EEE d MMM'}}</span></p>
  <p class="muted" *ngIf="r.cost!=null" style="margin:6px 0">Cost ₹{{r.cost|number:'1.0-2'}}, borne by {{(r.costBorneBy||'OWNER').toLowerCase()}}.</p>

  <details class="maint-thread" [open]="r.status!=='CLOSED' && r.status!=='CANCELLED'">
   <summary>{{r.updates.length}} update{{r.updates.length===1?'':'s'}}</summary>
   <ol class="timeline">
    <li *ngFor="let u of r.updates"><strong>{{u.mine?'You':u.authorName}}</strong>
     <span *ngIf="u.toStatus"> moved it to <em>{{statusText(u.toStatus)}}</em></span>
     <small class="muted"> · {{u.at|date:'d MMM, h:mm a'}}</small>
     <div *ngIf="u.body" class="preserve-lines">{{u.body}}</div></li>
   </ol>
  </details>

  <ng-container *ngIf="r.status!=='CLOSED' && r.status!=='CANCELLED'">
   <ng-container *ngIf="a(r) as f">
    <div class="maint-fields" *ngIf="can(r,'IN_PROGRESS') && r.myRole==='OWNER'">
     <select *ngIf="vendors.length" (change)="useVendor(f,$any($event.target).value);$any($event.target).value=''" aria-label="Choose a saved vendor">
      <option value="">Saved vendors…</option>
      <option *ngFor="let v of vendorsFor(r.category)" [value]="v.id">{{v.name}} · {{categoryText(v.trade)}}</option>
     </select>
     <input [(ngModel)]="f.vendorName" maxlength="120" placeholder="Vendor (optional)" aria-label="Vendor name">
     <input [(ngModel)]="f.vendorPhone" maxlength="20" placeholder="Vendor phone" aria-label="Vendor phone">
     <input type="date" [(ngModel)]="f.visitOn" aria-label="Visit date">
    </div>
    <div class="maint-fields" *ngIf="can(r,'RESOLVED') && r.status==='IN_PROGRESS'">
     <input type="number" min="0" [(ngModel)]="f.cost" placeholder="Cost ₹ (optional)" aria-label="Cost">
     <select [(ngModel)]="f.costBorneBy" aria-label="Cost borne by"><option value="OWNER">Owner pays</option><option value="TENANT">Tenant pays</option><option value="SHARED">Shared</option></select>
    </div>
    <textarea [(ngModel)]="f.comment" maxlength="1000" placeholder="Add an update or comment" style="width:100%;min-height:60px;margin-top:8px"></textarea>
    <div class="actions" style="flex-wrap:wrap;margin-top:8px">
     <button *ngIf="can(r,'IN_PROGRESS') && r.myRole==='OWNER'" (click)="move(r,'IN_PROGRESS')">Start work</button>
     <button *ngIf="can(r,'RESOLVED')" (click)="move(r,'RESOLVED')">Mark fixed</button>
     <button *ngIf="can(r,'CLOSED')" (click)="move(r,'CLOSED')">{{r.myRole==='TENANT'?'Confirm it is fixed':'Close request'}}</button>
     <button *ngIf="can(r,'IN_PROGRESS') && r.myRole==='TENANT'" class="secondary" (click)="move(r,'IN_PROGRESS')">Still not fixed: reopen</button>
     <button *ngIf="can(r,'CANCELLED')" class="secondary" (click)="move(r,'CANCELLED')">Cancel request</button>
     <button class="secondary" [disabled]="!f.comment.trim()" (click)="comment(r)">Post comment</button>
    </div>
    <p class="muted" *ngIf="r.status==='RESOLVED' && r.myRole==='OWNER' && !can(r,'CLOSED')" style="margin-top:6px">Waiting for {{r.tenantName}} to confirm. You can close it 7 days after marking it fixed.</p>
   </ng-container>
  </ng-container>
 </section>

 <section class="panel" *ngIf="role==='OWNER'" style="margin-top:22px">
  <div class="section-head"><div><h2>Your vendors</h2><p class="muted">Plumbers, electricians and others you trust. Pick one when you start a repair; the jobs and costs below come from your repair history.</p></div>
   <button class="secondary" *ngIf="!vendorForm" (click)="vendorForm={name:'',trade:'PLUMBING',phone:'',area:'',notes:''}">Add vendor</button></div>
  <form *ngIf="vendorForm as v" class="doc-upload" style="border-top:0;margin-top:0;padding-top:0" (ngSubmit)="saveVendor()">
   <label>Name <input [(ngModel)]="v.name" name="vn" maxlength="120" required></label>
   <label>Trade <select [(ngModel)]="v.trade" name="vt"><option *ngFor="let c of categories" [value]="c[0]">{{c[1]}}</option></select></label>
   <label>Phone <input [(ngModel)]="v.phone" name="vp" maxlength="20" required placeholder="98470 12345"></label>
   <label>Area <input [(ngModel)]="v.area" name="va" maxlength="120" placeholder="Kakkanad"></label>
   <label style="flex:1 1 200px">Notes <input [(ngModel)]="v.notes" name="vno" maxlength="500" placeholder="Charges ₹300 visit fee"></label>
   <button type="submit">{{v.id?'Save':'Add'}}</button><button type="button" class="secondary" (click)="vendorForm=null">Cancel</button>
  </form>
  <table class="data" *ngIf="vendors.length" style="margin-top:12px">
   <thead><tr><th>Vendor</th><th>Trade</th><th>Phone</th><th class="num">Jobs</th><th class="num">Spent</th><th></th></tr></thead>
   <tbody><tr *ngFor="let v of vendors">
    <td><strong>{{v.name}}</strong><small>{{v.area}}<span *ngIf="v.area && v.notes"> · </span>{{v.notes}}</small></td>
    <td>{{categoryText(v.trade)}}</td><td><a [href]="'tel:'+v.phone">{{v.phone}}</a></td>
    <td class="num">{{v.jobs}}<small *ngIf="v.lastJobAt">last {{v.lastJobAt|date:'d MMM y'}}</small></td>
    <td class="num">{{v.totalCost>0?'₹'+(v.totalCost|number:'1.0-0'):'–'}}</td>
    <td style="text-align:right;white-space:nowrap"><button class="secondary" (click)="vendorForm={id:v.id,name:v.name,trade:v.trade,phone:v.phone,area:v.area||'',notes:v.notes||''}">Edit</button>
     <button class="secondary danger-text" (click)="deleteVendor(v)">Remove</button></td></tr></tbody>
  </table>
  <p class="muted" *ngIf="!vendors.length && !vendorForm">No vendors saved yet.</p>
 </section>
</main>`
})
export class MaintenanceComponent {
  http = inject(HttpClient);
  requests: Request[] = []; tenancies: Tenancy[] = []; actions: Record<number, Action> = {};
  filter: 'OPEN' | 'ALL' = 'OPEN'; loaded = false; showForm = false; saving = false; notice = ''; error = '';
  role = getRole();
  categories = CATEGORIES; priorities = PRIORITIES;
  form = this.blank();

  constructor() { this.load(); if (this.role === 'OWNER') this.loadVendors(); }

  // ---- vendor directory (owners)
  vendors: Vendor[] = [];
  vendorForm: { id?: number; name: string; trade: string; phone: string; area: string; notes: string } | null = null;
  loadVendors() { this.http.get<Vendor[]>('/api/vendors').subscribe({ next: v => this.vendors = v, error: () => this.vendors = [] }); }
  /** Vendors of the request's trade first, then the rest. */
  vendorsFor(category: string) { return [...this.vendors].sort((a, b) => Number(b.trade === category) - Number(a.trade === category)); }
  useVendor(f: Action, id: string) { const v = this.vendors.find(x => String(x.id) === id); if (v) { f.vendorName = v.name; f.vendorPhone = v.phone; } }
  saveVendor() {
    const v = this.vendorForm; if (!v) return;
    const req = v.id ? this.http.put(`/api/vendors/${v.id}`, v) : this.http.post('/api/vendors', v);
    req.subscribe({ next: () => { this.vendorForm = null; this.notice = 'Vendor saved.'; this.error = ''; this.loadVendors(); }, error: this.fail('Could not save the vendor.') });
  }
  deleteVendor(v: Vendor) {
    if (!confirm(`Remove ${v.name} from your vendors? Past repairs keep their vendor details.`)) return;
    this.http.delete(`/api/vendors/${v.id}`).subscribe({ next: () => this.loadVendors(), error: this.fail('Could not remove the vendor.') });
  }

  get visible() { return this.filter === 'ALL' ? this.requests : this.requests.filter(r => r.status !== 'CLOSED' && r.status !== 'CANCELLED'); }
  private blank() { return { agreementId: null as number | null, title: '', description: '', category: 'PLUMBING', priority: 'NORMAL', photos: [] as string[] }; }

  load() {
    this.http.get<Request[]>(`${api}/maintenance`).subscribe({
      next: list => { this.requests = list; this.loaded = true; },
      error: e => { this.error = message(e, 'Please log in.'); this.loaded = true; }
    });
    this.http.get<(Tenancy & { ownerEmail: string })[]>(`${api}/agreements`).subscribe({
      next: list => {
        this.tenancies = list.filter(t => t.status === 'ACTIVE');
        if (this.form.agreementId == null && this.tenancies.length) this.form.agreementId = this.tenancies[0].id;
      }, error: () => this.tenancies = []
    });
  }

  a(r: Request): Action {
    return this.actions[r.id] ??= { comment: '', vendorName: r.vendorName || '', vendorPhone: r.vendorPhone || '', visitOn: r.visitOn || '', cost: r.cost ?? null, costBorneBy: r.costBorneBy || 'OWNER', note: '' };
  }
  can(r: Request, s: string) { return r.allowedStatuses.includes(s); }
  statusText(s: string) { return STATUS_TEXT[s] || s; }
  categoryText(c: string) { return CATEGORIES.find(x => x[0] === c)?.[1] || c; }
  statusClass(s: string) { return ({ OPEN: 'PENDING', IN_PROGRESS: 'ISSUED', RESOLVED: 'ACTIVE', CLOSED: 'PAID', CANCELLED: 'DRAFT' } as Record<string, string>)[s] || s; }
  priorityClass(p: string) { return ({ URGENT: 'OVERDUE', HIGH: 'PENDING', NORMAL: 'DRAFT', LOW: 'DRAFT' } as Record<string, string>)[p] || p; }

  private replace(r: Request) { const i = this.requests.findIndex(x => x.id === r.id); if (i >= 0) this.requests[i] = r; else this.requests.unshift(r); }
  private fail(fallback: string) { return (e: any) => { this.error = message(e, fallback); this.notice = ''; this.saving = false; }; }

  create() {
    if (!this.form.agreementId) { this.error = 'Choose the tenancy.'; return; }
    this.saving = true;
    this.http.post<Request>(`${api}/maintenance`, this.form).subscribe({
      next: r => { this.replace(r); this.form = this.blank(); this.form.agreementId = this.tenancies[0]?.id ?? null; this.showForm = false; this.saving = false;
        this.notice = 'Request sent. The other party has been emailed.'; this.error = ''; },
      error: this.fail('Could not send the request. Check the title and details.')
    });
  }
  move(r: Request, status: string) {
    const f = this.a(r);
    if (status === 'CANCELLED' && !confirm('Cancel this request?')) return;
    const body: any = { status, comment: f.comment };
    if (r.myRole === 'OWNER' && status === 'IN_PROGRESS') Object.assign(body, { vendorName: f.vendorName, vendorPhone: f.vendorPhone, visitOn: f.visitOn || null });
    if (status === 'RESOLVED' && f.cost != null && f.cost !== ('' as any)) Object.assign(body, { cost: f.cost, costBorneBy: f.costBorneBy });
    this.http.post<Request>(`${api}/maintenance/${r.id}/status`, body).subscribe({
      next: x => { this.replace(x); delete this.actions[r.id]; this.notice = `Moved to "${this.statusText(status)}". The other party has been emailed.`; this.error = ''; },
      error: this.fail('Could not update the request.')
    });
  }
  comment(r: Request) {
    const f = this.a(r);
    this.http.post<Request>(`${api}/maintenance/${r.id}/comments`, { body: f.comment }).subscribe({
      next: x => { this.replace(x); f.comment = ''; this.notice = 'Comment posted.'; this.error = ''; },
      error: this.fail('Could not post the comment.')
    });
  }
  upload(ev: Event) {
    const input = ev.target as HTMLInputElement; const file = input.files?.[0]; input.value = '';
    if (!file) return;
    const data = new FormData(); data.append('file', file);
    this.http.post<{ url: string }>(`${api}/uploads/images?private=true`, data).subscribe({
      next: r => { this.form.photos.push(r.url); this.error = ''; },
      error: this.fail('Could not upload the photo (JPG, PNG or WebP up to 8 MB).')
    });
  }
}
