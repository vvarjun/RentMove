import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';

const api = '/api';
const message = (e: any, fallback: string) => e?.error?.detail || e?.error?.message || e?.error?.title || fallback;

interface ModItem {
  id: number; title: string; city: string; ownerName: string; status: string;
  moderationStatus: 'APPROVED' | 'FLAGGED'; moderationReason: string | null; moderatedAt: string | null;
}

@Component({
  standalone: true, imports: [CommonModule, FormsModule], template: `
<main class="wrap">
 <p class="eyebrow">ADMIN</p>
 <h1>Listing moderation</h1>
 <p class="muted">Listings go live immediately. Flag one to hide it from search and its public page; the owner is emailed with your reason. Approve it to restore it.</p>
 <p class="notice" *ngIf="notice">{{notice}}</p><p class="error" *ngIf="error">{{error}}</p>
 <label>Show
  <select [(ngModel)]="filter" (ngModelChange)="load()" name="filter">
   <option value="ALL">All listings</option><option value="FLAGGED">Flagged only</option><option value="APPROVED">Approved only</option>
  </select></label>
 <p class="muted" *ngIf="loaded && !items.length">Nothing to show.</p>
 <table *ngIf="items.length">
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
 </table>
</main>`
})
export class AdminComponent {
  http = inject(HttpClient);
  items: ModItem[] = []; filter = 'ALL'; loaded = false; busy: number | null = null;
  reasons: Record<number, string> = {}; notice = ''; error = '';

  constructor() { this.load(); }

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
      next: () => { this.busy = null; this.notice = done; delete this.reasons[m.id]; this.load(); },
      error: e => { this.busy = null; this.error = message(e, 'Could not update the listing.'); } });
  }
}
