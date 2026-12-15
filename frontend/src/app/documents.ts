import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { ActivatedRoute } from '@angular/router';
import { downloadFile } from './download';

const message = (e: any, fallback: string) => e?.error?.detail || e?.error?.message || e?.error?.title || fallback;
const KINDS: Record<string, string> = {
  ID_PROOF: 'ID proof', POLICE_VERIFICATION: 'Police verification', RENT_RECEIPT: 'Rent receipt', UTILITY_BILL: 'Utility bill',
  NOC: 'NOC', INSURANCE: 'Insurance', OTHER: 'Other'
};

interface Doc { id: number; agreementId: number; kind: string; title: string; contentType: string; sizeBytes: number; sha256: string; uploadedByName: string; mine: boolean; createdAt: string }
interface Folder { agreementId: number; propertyTitle: string; otherParty: string; myRole: string; agreementStatus: string; documents: Doc[] }
interface Upload { kind: string; title: string; file?: File; busy: boolean }

@Component({
  standalone: true, imports: [CommonModule, FormsModule], template: `
<main class="wrap">
 <div class="page-intro"><h1>Documents</h1>
  <p class="muted">Keep the papers for each tenancy in one private place: ID proof, the police verification form, receipts and NOCs. Only you and the other party to the agreement can open them.</p></div>
 <p class="notice" *ngIf="notice">{{notice}}</p><p class="error" *ngIf="error">{{error}}</p>
 <p class="muted" *ngIf="loaded && !folders.length">No agreements yet. Each agreement gets a document folder here.</p>

 <section class="panel" *ngFor="let f of folders" [id]="'agreement-'+f.agreementId">
  <div class="section-head"><div><h2>{{f.propertyTitle}}</h2>
   <p class="muted">Agreement #{{f.agreementId}} · {{f.myRole==='OWNER'?'Tenant':'Owner'}}: {{f.otherParty}} · {{f.agreementStatus.replace('_',' ').toLowerCase()}}</p></div>
   <span class="chip">{{f.documents.length}} {{f.documents.length===1?'document':'documents'}}</span></div>

  <table class="data" *ngIf="f.documents.length">
   <thead><tr><th>Document</th><th>Type</th><th>Added</th><th class="num">Size</th><th></th></tr></thead>
   <tbody><tr *ngFor="let d of f.documents">
    <td><strong>{{d.title}}</strong><small>{{d.contentType==='application/pdf'?'PDF':'Image'}} · SHA-256 {{d.sha256.slice(0,12)}}…</small></td>
    <td>{{kind(d.kind)}}</td>
    <td>{{d.createdAt|date:'d MMM y'}}<small>by {{d.mine?'you':d.uploadedByName}}</small></td>
    <td class="num">{{size(d.sizeBytes)}}</td>
    <td style="text-align:right;white-space:nowrap"><button class="secondary" (click)="download(d)">Download</button>
     <button class="secondary danger-text" *ngIf="d.mine" (click)="remove(d)">Remove</button></td></tr></tbody>
  </table>
  <p class="muted" *ngIf="!f.documents.length">No documents yet.</p>

  <div class="doc-upload" *ngIf="f.agreementStatus!=='CANCELLED'">
   <label>Type <select [(ngModel)]="form(f).kind"><option *ngFor="let k of kindKeys" [value]="k">{{kind(k)}}</option></select></label>
   <label>Name <input [(ngModel)]="form(f).title" maxlength="120" placeholder="e.g. Aadhaar (masked) - Arun"></label>
   <label>File <input type="file" accept="application/pdf,image/jpeg,image/png" (change)="pick(f,$event)"></label>
   <button (click)="upload(f)" [disabled]="!form(f).file||form(f).busy">{{form(f).busy?'Uploading…':'Add document'}}</button>
  </div>
  <p class="muted" style="margin:8px 0 0"><small>PDF, JPEG or PNG up to 5 MB. Mask all but the last four digits of an Aadhaar number before sharing it.</small></p>
 </section>
</main>`
})
export class DocumentsComponent {
  http = inject(HttpClient); route = inject(ActivatedRoute);
  folders: Folder[] = []; loaded = false; notice = ''; error = '';
  kindKeys = Object.keys(KINDS);
  private forms: Record<number, Upload> = {};

  constructor() { this.load(); }
  load() {
    this.http.get<Folder[]>('/api/documents').subscribe({
      next: x => {
        this.folders = x; this.loaded = true;
        const id = this.route.snapshot.queryParamMap.get('agreement');
        if (id) setTimeout(() => document.getElementById('agreement-' + id)?.scrollIntoView({ behavior: 'smooth' }), 50);
      },
      error: e => this.error = message(e, 'Please log in.')
    });
  }
  form(f: Folder) { return this.forms[f.agreementId] ??= { kind: 'ID_PROOF', title: '', busy: false }; }
  pick(f: Folder, e: Event) { this.form(f).file = (e.target as HTMLInputElement).files?.[0]; }
  upload(f: Folder) {
    const u = this.form(f); if (!u.file) return;
    if (u.file.size > 5 * 1024 * 1024) { this.error = 'A document can be at most 5 MB.'; return; }
    const body = new FormData(); body.append('file', u.file); body.append('kind', u.kind); if (u.title.trim()) body.append('title', u.title.trim());
    u.busy = true;
    this.http.post<Doc>(`/api/agreements/${f.agreementId}/documents`, body).subscribe({
      next: d => { u.busy = false; u.title = ''; u.file = undefined; f.documents = [d, ...f.documents]; this.notice = `Added "${d.title}". ${f.otherParty} has been told.`; this.error = ''; },
      error: e => { u.busy = false; this.error = message(e, 'Could not upload the document.'); }
    });
  }
  download(d: Doc) {
    downloadFile(this.http, `/api/documents/${d.id}/file`, d.title + (d.contentType === 'application/pdf' ? '.pdf' : d.contentType === 'image/png' ? '.png' : '.jpg'), m => this.error = m);
  }
  remove(d: Doc) {
    if (!confirm(`Remove "${d.title}"? The other party will no longer see it.`)) return;
    this.http.delete(`/api/documents/${d.id}`).subscribe({
      next: () => { this.folders.forEach(f => f.documents = f.documents.filter(x => x.id !== d.id)); this.notice = 'Document removed.'; },
      error: e => this.error = message(e, 'Could not remove the document.')
    });
  }
  kind(k: string) { return KINDS[k] || k; }
  size(b: number) { return b < 1024 * 1024 ? Math.max(1, Math.round(b / 1024)) + ' KB' : (b / 1024 / 1024).toFixed(1) + ' MB'; }
}
