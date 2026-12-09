# Real pilot plan

Assumptions: 1–2 engineers, a small closed cohort of owners/tenants in Kerala, and a **real-money** pilot on Razorpay live mode. Estimates are engineer-weeks; external approvals are elapsed time and can run in parallel. The figures are planning ranges, not commitments.

**Status:** Phase 1 (payments core) and Phase 2 (manual owner settlement) are implemented in code and passed a fake-provider regression. They are *not* live-validated. Remaining work is concentrated in Phase 0 approvals, Phase 3–4 security/storage/deployment, Phase 6 independent review, and provider-side webhook/config verification with live test events.

## Recommended scope: short stays first

A short-stay pilot avoids the two slowest external dependencies:

- No 11-month agreement, stamp duty, eSign ASP or registration review is needed for a nightly booking.
- `ShortStayCancellationPolicy` already implements the refund rules (full ≥24h before 2 PM IST, 50% within 24h, none at/after check-in, owner cancellation full, half refunds rounded half-up).

Long-term tenancies can be added to the pilot in a second wave once legal review and stamping are resolved. This keeps the first launch date driven by engineering, not by a licensed provider.

## Phases and effort

| # | Work | Effort | Depends on |
|---|---|---|---|
| 0 | **Decisions & external lead time** — Razorpay merchant + marketplace/settlement approval, legal review of short-stay booking terms and refund policy, domain and hosting, privacy/retention notice | 1–2 weeks elapsed, 0.5 eng-week | — |
| 1 | **Payments core** — DONE in code: live-key gate, signed webhooks with replay dedupe, persistent idempotency, reconciliation of captures, full/50% provider refunds, interrupted-checkout recovery. Remaining: live-provider webhook/event validation and an operator runbook | 4–6 eng-weeks (implementation complete) | 0 |
| 2 | **Owner payouts** — DONE in code: operator records an external bank reference per confirmed stay (`owner_payouts`); owners see pending amounts. Remaining: collect payout account details and automate marketplace settlement later | 0.5–1 eng-week (implementation complete) | 1 |
| 3 | **Security & sessions** — server-issued HttpOnly cookies, refresh/revocation, auth rate limits, strict CORS, security headers, role/authz tests for every endpoint, secret rotation | 3–4 eng-weeks | 0 |
| 4 | **Storage & deployment** — private S3-compatible bucket for agreements/photos with signed access, malware scanning, retention policy, TLS, restricted DB access, backups with a tested restore, logs/metrics/alerts | 3–4 eng-weeks | 0 |
| 5 | **Pilot product gaps** — SMS/email booking reminders and owner notification (manual process is acceptable for a very small cohort), support/refund audit trail, Premium invoice display, terms acceptance record | 1–2 eng-weeks | 1 |
| 6 | **QA, load and security review** — integration tests with provider sandbox, concurrency on holds/captures, authorization matrix, independent security review, negative/refund-path testing | 3–4 eng-weeks | 1–4 |
| 7 | **Long-term wave (deferred)** — listings are advertising/enquiry-only and agreement writes are gated off in `prod`; remaining: Kerala stamp-duty calculation/purchase, licensed eSign ASP with audit trail, legal-reviewed template, registration-boundary sign-off | 4–8 eng-weeks elapsed; 3–5 eng-weeks build | 0, legal counsel |

**Short-stay-only pilot:** phases 0–6, roughly **12–19 eng-weeks** (about 6–10 calendar weeks with two engineers, allowing for review and approval latency).

**Including long-term tenancies:** add phase 7, roughly **4–6 months elapsed** total, with the licensed provider and counsel on the critical path.

## Defer until after the pilot

- Automated marketplace settlement and payout transfers (manual batch is enough for a closed cohort).
- Deposit escrow, move-in/out inspections and deduction disputes.
- Real Aadhaar eSign/e-stamp; keep the sandbox labelled as a demo or remove it from the pilot build.
- Rent reminders, auto-invoicing, late-fee rules and notice tracking outside short stays.
- GST/TDS and accounting exports (get an accountant's view on pilot invoices, but defer automation).
- PostGIS radius search, saved searches, moderation, verification badges.
- Premium forecasts, occupancy history, exportable statements.

## Go/no-go gates

Do not enable live keys until all of these are demonstrably true:

1. Production profile contains no demo seeder, demo OAuth fallback, sandbox checkout, `@test.local` users or known dev secret.
2. Webhook signature verification passes replay, duplicate and out-of-order tests; no capture is confirmed without a verified event.
3. Full and 50% refunds execute at the provider, round half-up to paisa, and are auditable; owner cancellation always refunds in full.
4. Reconciliation finds no orphaned captures or held dates; late captures are flagged and never auto-confirm a booking.
5. A tenant cannot read or modify another tenant's data; an owner cannot act on another owner's property or booking; tests cover each role boundary.
6. Private documents are unguessable, access-controlled, malware-scanned and retained per policy; a backup restore has been rehearsed.
7. TLS, restricted CORS, rate limits, monitoring and on-call alerting are live; secrets come from a secret manager.
8. Legal sign-off on the booking terms, cancellation policy and privacy notice shown to pilot users.
9. The refund policy, nightly rate, cleaning buffer, check-in time and commission are displayed exactly as implemented — no test-mode wording in a live-money flow.

## Immediate next decisions needed

1. Is the first cohort short stays only, or must long-term tenancies be live too?
2. Manual owner settlement for the pilot, or provider marketplace settlement from day one?
3. Team size and target launch date, so the phases above can be sequenced against real capacity.
