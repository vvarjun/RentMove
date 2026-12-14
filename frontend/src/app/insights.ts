import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { RouterLink } from '@angular/router';

const insights = '/insights';
const apiBase = '/api';
const message = (e: any, fallback: string) => e?.error?.detail || e?.error?.message || fallback;

/** Fire-and-forget analytics event. Never throws and never blocks the UI. */
export function trackEvent(http: HttpClient, eventType: 'SEARCH' | 'VIEW', propertyId?: number): void {
  let session = '';
  try {
    session = sessionStorage.getItem('rm_sid') || '';
    if (!session) { session = Math.random().toString(36).slice(2, 12); sessionStorage.setItem('rm_sid', session); }
  } catch { /* storage unavailable: send without a session id */ }
  http.post(`${insights}/events`, { event_type: eventType, property_id: propertyId ?? null, session_id: session || null })
    .subscribe({ error: () => { /* analytics must never break the page */ } });
}

interface MyListing { id: number; title: string; city: string; locality: string; stayType: string; propertyType: string; status: string; }
interface PriceResult {
  suggested_nightly_rate: number; low_nightly_rate: number; high_nightly_rate: number; stay_total: number; nights: number;
  comparable_count: number; confidence: string; season_factor: number; notes: string[];
  own_rate_position?: string; own_rate_vs_suggestion_pct?: number;
}
interface MonthRow { month: string; days_counted: number; already_booked_nights: number; expected_nights: number; expected_occupancy: number; low_occupancy: number; high_occupancy: number; }
interface Forecast { months: MonthRow[]; confidence: string; observed_days: number; prior_source: string; assumption_note: string; }
interface Quality { score: number; grade: string; suggestions: string[]; }
interface Funnel { days: number; counts: Record<string, number>; view_to_enquiry_pct: number | null; view_to_booking_pct: number | null; scope: string; note: string; }

@Component({
  standalone: true, imports: [CommonModule, FormsModule, RouterLink], template: `
<main class="wrap narrow">
 <p class="eyebrow">OWNER INSIGHTS</p>
 <h1>Price, occupancy and listing quality.</h1>
 <p class="muted">Estimates from comparable listings and your own bookings. Seasonal patterns are assumptions until RentMove has a year of real bookings, and each result says how confident it is.</p>
 <p class="error" *ngIf="error">{{error}}</p>

 <section class="panel pad">
  <h2>Suggest a nightly rate</h2>
  <div class="form-grid">
   <label>City <input [(ngModel)]="price.city" name="city"></label>
   <label>Locality <input [(ngModel)]="price.locality" name="locality"></label>
   <label>Type <select [(ngModel)]="price.property_type" name="ptype"><option value="HOUSE">House</option><option value="APARTMENT">Apartment</option><option value="ROOM">Room</option></select></label>
   <label>Check-in <input type="date" [(ngModel)]="price.check_in" name="ci"></label>
   <label>Check-out <input type="date" [(ngModel)]="price.check_out" name="co"></label>
  </div>
  <button (click)="suggest()" [disabled]="priceBusy">{{priceBusy ? 'Working…' : 'Suggest rate'}}</button>
  <div *ngIf="priceResult as r" class="stat-grid">
   <div class="stat"><span class="muted">Suggested per night</span><strong>₹{{r.suggested_nightly_rate | number:'1.0-0'}}</strong></div>
   <div class="stat"><span class="muted">Likely range</span><strong>₹{{r.low_nightly_rate | number:'1.0-0'}} – ₹{{r.high_nightly_rate | number:'1.0-0'}}</strong></div>
   <div class="stat"><span class="muted">Stay total ({{r.nights}} nights)</span><strong>₹{{r.stay_total | number:'1.0-0'}}</strong></div>
   <div class="stat"><span class="muted">Confidence</span><strong>{{r.confidence}} · {{r.comparable_count}} comparables</strong></div>
  </div>
  <ul *ngIf="priceResult"><li *ngFor="let n of priceResult.notes" class="muted">{{n}}</li></ul>
 </section>

 <section class="panel pad">
  <h2>Your listings</h2>
  <p class="muted" *ngIf="!listings.length">No listings yet. <a routerLink="/new">Create one</a>.</p>
  <label *ngIf="listings.length">Listing
   <select [(ngModel)]="selectedId" (ngModelChange)="loadListing()" name="listing">
    <option [ngValue]="null">Choose a listing…</option>
    <option *ngFor="let l of listings" [ngValue]="l.id">{{l.title}} · {{l.city}}</option>
   </select></label>

  <div *ngIf="quality as q">
   <h3>Listing quality: {{q.score}}/100 (grade {{q.grade}})</h3>
   <ol *ngIf="q.suggestions.length"><li *ngFor="let s of q.suggestions">{{s}}</li></ol>
   <p class="muted" *ngIf="!q.suggestions.length">Nothing to fix. This listing is complete.</p>
  </div>

  <div *ngIf="forecast as f">
   <h3>Expected occupancy</h3>
   <p class="muted">Confidence {{f.confidence}} ({{f.observed_days}} days of history; baseline from {{f.prior_source === 'city' ? 'similar listings in your city' : 'a default assumption'}}).</p>
   <table>
    <thead><tr><th>Month</th><th>Already booked</th><th>Expected occupancy</th><th>Likely range</th></tr></thead>
    <tbody><tr *ngFor="let m of f.months">
     <td>{{m.month}}</td><td>{{m.already_booked_nights}} nights</td>
     <td>{{m.expected_occupancy * 100 | number:'1.0-0'}}%</td>
     <td>{{m.low_occupancy * 100 | number:'1.0-0'}}–{{m.high_occupancy * 100 | number:'1.0-0'}}%</td></tr></tbody>
   </table>
   <p class="muted">{{f.assumption_note}}</p>
  </div>
  <p class="muted" *ngIf="forecastNote">{{forecastNote}}</p>
 </section>

 <section class="panel pad" *ngIf="funnel as fn">
  <h2>Last {{fn.days}} days: views to enquiries to bookings</h2>
  <div class="stat-grid">
   <div class="stat"><span class="muted">Listing views</span><strong>{{fn.counts['VIEW']}}</strong></div>
   <div class="stat"><span class="muted">Enquiries</span><strong>{{fn.counts['ENQUIRY']}}</strong></div>
   <div class="stat"><span class="muted">Bookings</span><strong>{{fn.counts['BOOKING']}}</strong></div>
   <div class="stat"><span class="muted">View to enquiry</span><strong>{{fn.view_to_enquiry_pct === null ? 'n/a' : fn.view_to_enquiry_pct + '%'}}</strong></div>
  </div>
  <p class="muted">{{fn.note}}</p>
 </section>
</main>`
})
export class InsightsComponent {
  http = inject(HttpClient);
  error = ''; priceBusy = false; forecastNote = '';
  listings: MyListing[] = []; selectedId: number | null = null;
  price = { city: '', locality: '', property_type: 'HOUSE', check_in: '', check_out: '' };
  priceResult?: PriceResult; quality?: Quality; forecast?: Forecast; funnel?: Funnel;

  constructor() {
    this.http.get<MyListing[]>(`${apiBase}/properties/mine`).subscribe({
      next: x => { this.listings = x; if (x.length && !this.price.city) this.price.city = x[0].city; },
      error: () => this.error = 'Log in with an OWNER account to see insights.' });
    this.http.get<Funnel>(`${insights}/funnel?days=30`).subscribe({ next: x => this.funnel = x, error: () => { /* optional panel */ } });
  }

  suggest() {
    this.error = ''; this.priceResult = undefined;
    const p = this.price;
    if (!p.city || !p.check_in || !p.check_out) { this.error = 'Enter a city and both dates.'; return; }
    this.priceBusy = true;
    const body: any = { city: p.city, locality: p.locality || null, property_type: p.property_type, check_in: p.check_in, check_out: p.check_out };
    if (this.selectedId) body.property_id = this.selectedId;
    this.http.post<PriceResult>(`${insights}/pricing/suggest`, body).subscribe({
      next: r => { this.priceResult = r; this.priceBusy = false; },
      error: e => { this.priceBusy = false; this.error = message(e, 'Could not get a suggestion.'); } });
  }

  loadListing() {
    this.quality = undefined; this.forecast = undefined; this.forecastNote = ''; this.error = '';
    const id = this.selectedId;
    if (!id) return;
    const l = this.listings.find(x => x.id === id);
    if (l) { this.price.city = l.city; this.price.locality = l.locality || ''; if (l.propertyType !== 'PLOT') this.price.property_type = l.propertyType; }
    this.http.get<Quality>(`${insights}/properties/${id}/quality`).subscribe({
      next: q => this.quality = q, error: e => this.error = message(e, 'Could not score this listing.') });
    this.http.get<Forecast>(`${insights}/properties/${id}/forecast?months=6`).subscribe({
      next: f => this.forecast = f,
      error: e => { if (e?.status === 409) this.forecastNote = 'Occupancy forecasts apply to short-stay listings only.'; else this.error = message(e, 'Could not forecast occupancy.'); } });
  }
}
