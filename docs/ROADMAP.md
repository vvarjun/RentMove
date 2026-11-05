# Planned roadmap (not yet implemented)

The rental-ops MVP now covers agreements, rent invoicing, payments/manual collection, mock auto-debit, utility bills, commission, Premium subscription and owner/tenant dashboards. Next:

1. **Real payments** — integrate an RBI-compliant aggregator (Razorpay or similar): orders, signed webhooks, UPI AutoPay/eNACH mandate lifecycle, refunds, reconciliation, payout/settlement reports.
2. **Legally robust contracts** — versioned agreement PDFs, Aadhaar eSign via a compliant provider, KYC/identity verification, consent and audit trails.
3. **Deposits & inspections** — deposit escrow/ledger, move-in/move-out condition reports, deductions, settlement and dispute notes.
4. **Owner automation** — rent reminders (email/SMS/WhatsApp), auto-invoice scheduling, late-fee rules, renewal offers and notice-period tracking.
5. **Premium analytics** — collection trends, occupancy history, forecast vs actual, maintenance spend, exportable statements; per-property and portfolio-level charts.
6. **Compliance** — GST-ready invoices, TDS handling, accounting exports, Kerala-specific stamp duty/registration guidance.
7. **Maintenance & communication** — tickets, vendor assignments, in-app messaging/notifications, document vault.
8. **Marketplace depth** — S3 image uploads, PostGIS radius search, saved searches, moderation, verification badges, short-stay availability calendar.
9. **Security & scale** — refresh tokens, rate limiting, audit logs, stricter CORS, automated tests, observability and cloud deployment.
