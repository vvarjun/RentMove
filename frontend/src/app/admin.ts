import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';

const api = '/api';
const message = (e: any, fallback: string) => e?.error?.detail || e?.error?.message || e?.error?.title || fallback;

interface AuditEvent { id: number; at: string; actorEmail: string | null; action: string; targetType: string | null; targetId: string | null; ip: string | null; detail: string | null; }

/** Plain-English names for audit actions; admin actions fall back to their generated name. */
const ACTIONS: Record<string, string> = {
  'auth.login': 'Signed in', 'auth.login_failed': 'Failed sign-in', 'auth.register': 'Signed up', 'auth.logout': 'Signed out',
  'auth.sign_out_everywhere': 'Signed out everywhere', 'auth.refresh_reuse': 'Session token reused', 'auth.rate_limited': 'Rate limited',
  'admin.properties.flag': 'Flagged listing', 'admin.properties.approve': 'Approved listing', 'admin.owners.verify': 'Verified owner',
  'admin.owners.verify.remove': 'Removed owner badge', 'admin.jobs.daily': 'Ran daily jobs',
};

/** Java writes IPv6 in full ("0:0:0:0:0:0:0:1"); show the usual short form ("::1"). */
export function compactIp(ip: string | null): string {
  if (!ip || !ip.includes(':') || ip.includes('::')) return ip || '';
  const groups = ip.split(':').map(g => g.replace(/^0+(?=.)/, ''));
  let best = -1, bestLen = 1;
  for (let i = 0; i < groups.length;) {
    if (groups[i] !== '0') { i++; continue; }
    let j = i; while (j < groups.length && groups[j] === '0') j++;
    if (j - i > bestLen) { best = i; bestLen = j - i; }
    i = j;
  }
  if (best < 0) return groups.join(':');
  return groups.slice(0, best).join(':') + '::' + groups.slice(best + bestLen).join(':');
}

interface OwnerRow { id: number; name: string; email: string; listings: number; verifiedAt: string | null; verifiedBy: string | null; note: string | null; }

interface ModItem {
  id: number; title: string; city: string; ownerName: string; status: string;
  moderationStatus: 'APPROVED' | 'FLAGGED'; moderationReason: string | null; moderatedAt: string | null;
}

@Component({
  standalone: true, imports: [CommonModule, FormsModule], template: `
<main class="wrap">
 
 <h1>Admin</h1>
 <h2 class="admin-section">Listing moderation</h2>
 <p class="muted">Listings go live immediately. Flag one to hide it from search and its public page; the owner is emailed with your reason. Approve it to restore it.</p>
 <p class="notice" *ngIf="notice">{{notice}}</p><p class="error" *ngIf="error">{{error}}</p>
 <label class="admin-filter">Show
  <select [(ngModel)]="filter" (ngModelChange)="load()" name="filter">
   <option value="ALL">All listings</option><option value="FLAGGED">Flagged only</option><option value="APPROVED">Approved only</option>
  </select></label>
 <p class="muted" *ngIf="loaded && !items.length">Nothing to show.</p>
 <div class="table-scroll"><table class="data" *ngIf="items.length">
  <thead><tr><th>Listing</th><th>Owner</th><th>Status</th><th>Moderation</th><th>Action</th></tr></thead>
  <tbody>
   <tr *ngFor="let m of items">
    <td><strong>{{m.title}}</strong><br><span class="muted">{{m.city}} · #{{m.id}}</span></td>
    <td>{{m.ownerName}}</td>
    <td>{{m.status}}</td>
    <td><span class="chip" [ngClass]="m.moderationStatus === 'FLAGGED' ? 'FREE' : 'PREMIUM'">{{m.moderationStatus}}</span>
     <div class="muted" *ngIf="m.moderationReason">{{m.moderationReason}}</div></td>
    <td>
     <ng-container *ngIf="m.moderationStatus === 'APPROVED'">
      <input [(ngModel)]="reasons[m.id]" [name]="'reason' + m.id" placeholder="Reason (3+ characters)" maxlength="500">
      <button class="secondary" [disabled]="busy === m.id" (click)="flag(m)">Flag</button>
     </ng-container>
     <button *ngIf="m.moderationStatus === 'FLAGGED'" [disabled]="busy === m.id" (click)="approve(m)">Approve</button>
    </td>
   </tr>
  </tbody>
 </table></div>

 <h2 class="admin-section">Verified owners</h2>
 <p class="muted">Verify an owner after seeing their ID and proof that they own or manage the property (sale deed, tax receipt or a letter of authority). Their listings then show a "Verified owner" badge.</p>
 <p class="muted" *ngIf="ownersLoaded && !owners.length">No owner accounts yet.</p>
 <div class="table-scroll"><table class="data" *ngIf="owners.length">
  <thead><tr><th>Owner</th><th>Active listings</th><th>Status</th><th>Action</th></tr></thead>
  <tbody>
   <tr *ngFor="let o of owners">
    <td><strong>{{o.name}}</strong><br><span class="muted">{{o.email}}</span></td>
    <td>{{o.listings}}</td>
    <td><ng-container *ngIf="o.verifiedAt; else unverified"><span class="chip PREMIUM">Verified</span>
      <div class="muted">{{o.verifiedAt | date:'d MMM y'}}{{o.verifiedBy ? ' by ' + o.verifiedBy : ''}}</div><div class="muted" *ngIf="o.note">{{o.note}}</div></ng-container>
     <ng-template #unverified><span class="chip FREE">Not verified</span></ng-template></td>
    <td>
     <ng-container *ngIf="!o.verifiedAt">
      <input [(ngModel)]="notes[o.id]" [name]="'note' + o.id" placeholder="What you checked" maxlength="300">
      <button [disabled]="busy === -o.id" (click)="verify(o)">Verify</button>
     </ng-container>
     <button *ngIf="o.verifiedAt" class="secondary" [disabled]="busy === -o.id" (click)="unverify(o)">Remove badge</button>
    </td>
   </tr>
  </tbody>
 </table></div>

 <h2 class="admin-section">Audit log</h2>
 <p class="muted">Sign-ins, failed sign-ins, reused session tokens, rate limiting and every change made by an admin. Entries cannot be edited or deleted.
  <strong *ngIf="failed24h" class="audit-alert">{{failed24h}} failed sign-in{{failed24h === 1 ? '' : 's'}} in the last 24 hours.</strong></p>
 <label class="admin-filter">Show
  <select [(ngModel)]="auditKind" (ngModelChange)="loadAudit()" name="auditKind">
   <option value="ALL">Everything</option><option value="PROBLEMS">Problems only</option><option value="AUTH">Sign-ins</option><option value="ADMIN">Admin changes</option>
  </select></label>
 <p class="muted" *ngIf="auditLoaded && !audit.length">Nothing recorded yet.</p>
 <div class="table-scroll"><table class="data audit-table" *ngIf="audit.length">
  <thead><tr><th>When</th><th>What</th><th>Who</th><th>Details</th><th>IP address</th></tr></thead>
  <tbody>
   <tr *ngFor="let e of audit" [class.audit-problem]="problem(e.action)">
    <td class="nowrap">{{e.at | date:'d MMM, HH:mm:ss'}}</td>
    <td><strong>{{label(e.action)}}</strong><div class="muted" *ngIf="e.targetType">{{e.targetType}}{{e.targetId ? (isId(e.targetId) ? ' #' : ': ') + e.targetId : ''}}</div></td>
    <td>{{e.actorEmail || '—'}}</td>
    <td class="audit-detail">{{e.detail || ''}}</td>
    <td class="nowrap muted">{{shortIp(e.ip)}}</td>
   </tr>
  </tbody>
 </table></div>
 <button *ngIf="auditNext" class="secondary" (click)="loadAudit(true)">Show older entries</button>
</main>`
})
export class AdminComponent {
  http = inject(HttpClient);
  items: ModItem[] = []; filter = 'ALL'; loaded = false; busy: number | null = null;
  reasons: Record<number, string> = {}; notice = ''; error = '';

  owners: OwnerRow[] = []; ownersLoaded = false; notes: Record<number, string> = {};

  audit: AuditEvent[] = []; auditKind = 'ALL'; auditNext: number | null = null; auditLoaded = false; failed24h = 0;

  constructor() { this.load(); this.loadOwners(); this.loadAudit(); }

  loadAudit(more = false) {
    const q = new URLSearchParams({ kind: this.auditKind, limit: '25' });
    if (more && this.auditNext) q.set('before', String(this.auditNext));
    this.http.get<{ events: AuditEvent[]; nextBefore: number | null; failedSignInsLast24h: number }>(`${api}/admin/audit?${q}`).subscribe({
      next: x => { this.audit = more ? [...this.audit, ...x.events] : x.events; this.auditNext = x.nextBefore; this.failed24h = x.failedSignInsLast24h; this.auditLoaded = true; },
      error: () => { this.auditLoaded = true; } });
  }
  label(action: string) { return ACTIONS[action] || action; }
  shortIp(ip: string | null) { return compactIp(ip); }
  isId(target: string) { return /^\d+$/.test(target); }
  problem(action: string) { return action === 'auth.login_failed' || action === 'auth.refresh_reuse' || action === 'auth.rate_limited'; }

  loadOwners() {
    this.http.get<OwnerRow[]>(`${api}/admin/owners`).subscribe({
      next: x => { this.owners = x; this.ownersLoaded = true; }, error: () => { this.ownersLoaded = true; } });
  }

  verify(o: OwnerRow) {
    this.busy = -o.id; this.error = ''; this.notice = '';
    this.http.post(`${api}/admin/owners/${o.id}/verify`, { note: (this.notes[o.id] || '').trim() || null }).subscribe({
      next: () => { this.busy = null; this.notice = `${o.name} is now a verified owner.`; delete this.notes[o.id]; this.loadOwners(); this.loadAudit(); },
      error: e => { this.busy = null; this.error = message(e, 'Could not verify the owner.'); } });
  }

  unverify(o: OwnerRow) {
    this.busy = -o.id; this.error = ''; this.notice = '';
    this.http.delete(`${api}/admin/owners/${o.id}/verify`).subscribe({
      next: () => { this.busy = null; this.notice = `Removed the verified badge from ${o.name}.`; this.loadOwners(); this.loadAudit(); },
      error: e => { this.busy = null; this.error = message(e, 'Could not update the owner.'); } });
  }

  load() {
    this.error = '';
    this.http.get<ModItem[]>(`${api}/admin/properties?moderation=${this.filter}`).subscribe({
      next: x => { this.items = x; this.loaded = true; },
      error: e => { this.loaded = true; this.error = e?.status === 403 ? 'Admin access required.' : message(e, 'Could not load listings.'); } });
  }

  flag(m: ModItem) {
    const reason = (this.reasons[m.id] || '').trim();
    if (reason.length < 3) { this.error = 'Enter a reason of at least 3 characters before flagging.'; return; }
    this.act(m, 'flag', { reason }, `Flagged "${m.title}". The owner has been emailed.`);
  }

  approve(m: ModItem) { this.act(m, 'approve', {}, `Approved "${m.title}". It is visible in search again.`); }

  private act(m: ModItem, verb: 'flag' | 'approve', body: object, done: string) {
    this.busy = m.id; this.error = ''; this.notice = '';
    this.http.post<ModItem>(`${api}/admin/properties/${m.id}/${verb}`, body).subscribe({
      next: () => { this.busy = null; this.notice = done; delete this.reasons[m.id]; this.load(); this.loadAudit(); },
      error: e => { this.busy = null; this.error = message(e, 'Could not update the listing.'); } });
  }
}
