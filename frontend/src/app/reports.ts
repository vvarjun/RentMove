import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { downloadFile } from './download';
import { getRole } from './session';

const api = '/api/reports';
const message = (e: any, fallback: string) => e?.error?.detail || e?.error?.message || e?.error?.title || fallback;
const today = () => new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' });
/** 1 April of the current Indian financial year. */
const fyStart = () => { const t = today(); const y = Number(t.slice(0, 4)), m = Number(t.slice(5, 7)); return `${m >= 4 ? y : y - 1}-04-01`; };

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
/** Shows at least six months, starting where the first home has data. */
const firstMonthWithData = (o: { months: string[]; portfolio: (number | null)[] }) => {
  const i = o.portfolio.findIndex(v => v != null);
  return i < 0 ? o.months.length - 6 : Math.min(i, o.months.length - 6);
};

interface Cell { occupiedDays: number; countedDays: number; percent: number | null }
interface OccupancyReport { months: string[]; properties: { propertyId: number; title: string; city: string; months: Cell[]; average: number | null }[]; portfolio: (number | null)[]; note: string }
interface ForecastReport {
  months: { month: string; expectedRent: number; leasesEnding: number }[]; total: number; note: string;
  leases: { agreementId: number; propertyTitle: string; tenantName: string; rent: number; start: string; end?: string; noticeGiven: boolean }[];
}
interface Line { date: string; entry: string; reference?: string; property?: string; party?: string; billed?: number; moneyIn?: number; moneyOut?: number }
interface Statement { from: string; to: string; lines: Line[]; billed: number; moneyIn: number; moneyOut: number; rentPaid: { property: string; address: string; landlord: string; paid: number }[] }

@Component({
  standalone: true, imports: [CommonModule, FormsModule], template: `
<main class="wrap">
 <div class="page-intro"><h1>Reports</h1>
  <p class="muted">{{owner ? 'How full your homes have been, the rent your signed agreements will bring in, and statements to download.' : 'Statements of rent and bills charged and paid, with rent paid per landlord for HRA claims.'}}</p></div>
 <p class="error" *ngIf="error">{{error}}</p>

 <section class="panel" *ngIf="owner && occupancy as o">
  <div class="section-head"><div><h2>Occupancy by month</h2><p class="muted">{{o.note}}</p></div></div>
  <p class="muted" *ngIf="!o.properties.length">Add a property to see its occupancy.</p>
  <div style="overflow-x:auto" *ngIf="o.properties.length">
   <table class="data occupancy">
    <thead><tr><th>Property</th><th *ngFor="let m of o.months.slice(first)" class="num">{{label(m)}}</th><th class="num">Average</th></tr></thead>
    <tbody>
     <tr *ngFor="let p of o.properties"><td><strong>{{p.title}}</strong><small>{{p.city}}</small></td>
      <td *ngFor="let c of p.months.slice(first)" class="num heat" [style.background]="heat(c.percent)" [class.dark]="(c.percent||0)>55"
          [title]="c.countedDays ? c.occupiedDays+' of '+c.countedDays+' days let' : ''">{{c.percent==null?'':(c.percent|number:'1.0-0')+'%'}}</td>
      <td class="num"><strong>{{p.average==null?'–':(p.average|number:'1.0-0')+'%'}}</strong></td></tr>
     <tr *ngIf="o.properties.length>1"><td><strong>All homes</strong></td><td *ngFor="let v of o.portfolio.slice(first)" class="num">{{v==null?'':(v|number:'1.0-0')+'%'}}</td><td></td></tr>
    </tbody>
   </table>
  </div>
 </section>

 <section class="panel" *ngIf="owner && forecast as f">
  <div class="section-head"><div><h2>Rent forecast, next 6 months</h2><p class="muted">{{f.note}}</p></div>
   <div class="stat" style="text-align:right"><span class="muted">Expected</span><strong style="display:block;font-size:22px">₹{{f.total|number:'1.0-0'}}</strong></div></div>
  <div class="forecast">
   <div class="forecast-row" *ngFor="let m of f.months">
    <span class="forecast-month">{{label(m.month)}}</span>
    <span class="forecast-track"><span class="forecast-bar" [style.width.%]="barPct(m.expectedRent)"></span></span>
    <span class="forecast-value">₹{{m.expectedRent|number:'1.0-0'}}<small *ngIf="m.leasesEnding" class="warn"> · {{m.leasesEnding}} ending</small></span>
   </div>
  </div>
  <table class="data" *ngIf="f.leases.length" style="margin-top:14px">
   <thead><tr><th>Property</th><th>Tenant</th><th class="num">Rent</th><th>Agreement</th></tr></thead>
   <tbody><tr *ngFor="let l of f.leases"><td>{{l.propertyTitle}}</td><td>{{l.tenantName}}</td><td class="num">₹{{l.rent|number:'1.0-0'}}</td>
    <td>{{l.start|date:'d MMM y'}} – {{l.end ? (l.end|date:'d MMM y') : 'open'}}<small *ngIf="l.noticeGiven" class="warn">Notice given</small></td></tr></tbody>
  </table>
  <p class="muted" *ngIf="!f.leases.length">No active agreements, so no rent is expected yet.</p>
 </section>

 <section class="panel">
  <div class="section-head"><div><h2>Statement</h2><p class="muted">Rent and bills billed by due date, and payments in and out on the day they were paid. The default is this financial year so far.</p></div></div>
  <div class="filters" style="display:flex;gap:12px;flex-wrap:wrap;align-items:flex-end">
   <label>From <input type="date" [(ngModel)]="from" [max]="to"></label>
   <label>To <input type="date" [(ngModel)]="to" [min]="from" [max]="todayDate"></label>
   <button (click)="loadStatement()">Show</button>
   <button class="secondary" (click)="download('csv')">Download CSV</button>
   <button class="secondary" (click)="download('pdf')">Download PDF</button>
  </div>
  <ng-container *ngIf="statement as s">
   <div class="stat-grid" style="margin-top:16px">
    <div class="stat"><span>Billed</span><strong>₹{{s.billed|number:'1.0-0'}}</strong></div>
    <div class="stat"><span>Money in</span><strong>₹{{s.moneyIn|number:'1.0-0'}}</strong></div>
    <div class="stat"><span>Money out</span><strong>₹{{s.moneyOut|number:'1.0-0'}}</strong></div>
    <div class="stat"><span>Entries</span><strong>{{s.lines.length}}</strong></div>
   </div>
   <p class="muted" *ngIf="!s.lines.length">Nothing was billed or paid between {{s.from|date:'d MMM y'}} and {{s.to|date:'d MMM y'}}.</p>
   <div style="overflow-x:auto" *ngIf="s.lines.length">
    <table class="data">
     <thead><tr><th>Date</th><th>Entry</th><th>Property</th><th class="num">Billed</th><th class="num">In</th><th class="num">Out</th></tr></thead>
     <tbody><tr *ngFor="let l of s.lines.slice(0, shown)">
      <td style="white-space:nowrap">{{l.date|date:'d MMM y'}}</td><td>{{l.entry}}<small>{{l.reference}}<span *ngIf="l.party"> · {{l.party}}</span></small></td>
      <td>{{l.property}}</td><td class="num">{{l.billed==null?'':'₹'+(l.billed|number:'1.0-0')}}</td>
      <td class="num">{{l.moneyIn==null?'':'₹'+(l.moneyIn|number:'1.0-0')}}</td><td class="num">{{l.moneyOut==null?'':'₹'+(l.moneyOut|number:'1.0-0')}}</td></tr></tbody>
    </table>
    <button class="secondary" *ngIf="s.lines.length>shown" (click)="shown=shown+50" style="margin-top:10px">Show {{s.lines.length-shown}} more</button>
   </div>
   <ng-container *ngIf="s.rentPaid.length">
    <h3>Rent paid, for HRA</h3>
    <table class="data"><thead><tr><th>Property</th><th>Landlord</th><th class="num">Rent paid</th></tr></thead>
     <tbody><tr *ngFor="let r of s.rentPaid"><td>{{r.property}}<small>{{r.address}}</small></td><td>{{r.landlord}}</td><td class="num"><strong>₹{{r.paid|number:'1.0-0'}}</strong></td></tr></tbody></table>
    <p class="muted"><small>If you pay more than ₹1,00,000 rent in a financial year, your employer also needs the landlord's PAN.</small></p>
   </ng-container>
  </ng-container>
 </section>
</main>`
})
export class ReportsComponent {
  http = inject(HttpClient);
  owner = getRole() === 'OWNER';
  occupancy?: OccupancyReport; forecast?: ForecastReport; statement?: Statement;
  /** Index of the first month to show: earlier months, before any home was listed, would be blank. */
  first = 0;
  from = fyStart(); to = today(); todayDate = today(); shown = 50; error = '';

  constructor() {
    if (this.owner) {
      this.http.get<OccupancyReport>(`${api}/occupancy?months=12`).subscribe({ next: x => { this.occupancy = x; this.first = firstMonthWithData(x); }, error: e => this.error = message(e, 'Could not load occupancy.') });
      this.http.get<ForecastReport>(`${api}/forecast?months=6`).subscribe({ next: x => this.forecast = x, error: e => this.error = message(e, 'Could not load the forecast.') });
    }
    this.loadStatement();
  }
  private query() { return `from=${this.from}&to=${this.to}`; }
  loadStatement() {
    this.http.get<Statement>(`${api}/statement?${this.query()}`).subscribe({
      next: x => { this.statement = x; this.shown = 50; this.error = ''; }, error: e => this.error = message(e, 'Could not load the statement.')
    });
  }
  download(format: 'csv' | 'pdf') {
    downloadFile(this.http, `${api}/statement?${this.query()}&format=${format}`, `rentmove-statement-${this.from}-to-${this.to}.${format}`, m => this.error = m);
  }
  label(ym: string) { return MONTHS[Number(ym.slice(5, 7)) - 1] + ' ' + ym.slice(2, 4); }
  heat(p: number | null) { return p == null ? 'transparent' : `rgba(29,107,79,${(0.06 + 0.84 * p / 100).toFixed(2)})`; }
  barPct(v: number) { const max = Math.max(1, ...(this.forecast?.months || []).map(m => m.expectedRent)); return v <= 0 ? 0 : Math.max(2, 100 * v / max); }
}
