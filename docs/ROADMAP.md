# Roadmap

## What is built

- **Marketplace:** listings with photos (local disk or S3 via `PHOTOS_BUCKET`), search by city, type and dates, an owner availability calendar with short-stay holds, enquiries and messaging, admin moderation, and a Premium host badge with priority placement.
- **Tenancy operations:** 11-month agreements with a stamp-paper PDF and a sandbox eSign/e-stamp flow, rent invoices and payments, utility bills, commission and owner/tenant dashboards.
- **Payments:** Razorpay checkout, signed webhooks, refunds and reconciliation behind a live-key gate, plus a simulated mode for demos.
- **Deposits and inspections:** deposit receipt, move-in and move-out condition reports with photos, deductions (including unpaid rent and bills), settlement proposal, tenant accept or dispute, and a refund due 30 days after the tenancy ends.
- **Automation:** a daily job that creates upcoming rent invoices and sends email rent reminders, with optional SMS and WhatsApp copies through Twilio.
- **Repairs:** requests with photos, priorities and response targets, owner start and resolve with vendor and cost, tenant confirm or reopen, an update thread and email notices.
- **Compliance:** Kerala stamp duty estimates (Schedule No. 33 as substituted from 1 April 2024).
- **Insights:** a FastAPI service for price and occupancy estimates and listing-quality checks, and Premium analytics (six-month collections trend, per-property outlook and payout statements).
- **Engineering:** CI runs the backend tests, the frontend build, the insights tests against PostgreSQL and builds the Docker images. A staging deployment guide is in [DEPLOY.md](DEPLOY.md). Uploads are fully decoded and size-checked before they are stored. CORS is limited to one configured origin.

## Next

Work that can be built without outside providers:

1. **Deposits:** a reminder when a refund passes its due date, a PDF of each inspection to attach to the agreement, and private (signed-URL) inspection photos.
2. **Owner automation:** invoice generation for tenancies with reminders switched off (today those invoices are created when the rent page is opened), late-fee rules, renewal offers and notice-period tracking.
3. **Analytics:** occupancy history, forecasts, and statements exportable as CSV or PDF.
4. **Repairs and communication:** a reminder when a request passes its response target, in-app notifications, a vendor directory and a document vault.
5. **Compliance:** GST-ready invoices, TDS handling and an accounting export.
6. **Marketplace:** image resizing, PostGIS radius search, saved searches and verified-owner badges.
7. **Security and operations:** refresh tokens, rate limiting on sign-in and uploads, an audit log of money and agreement changes, and metrics and tracing.

## Needs providers, credentials or legal review

These cannot be finished in code alone:

- **Live payments:** merchant approval and live webhook validation, the UPI AutoPay/eNACH mandate lifecycle, automated marketplace settlement, disputes, and an independent financial and security review. See [PILOT-PLAN.md](PILOT-PLAN.md).
- **Agreements:** long-term listings are enquiry-only in the pilot and agreement writes are disabled in `prod`. Executing agreements for real needs a licensed eSign provider, real e-stamp purchase, identity verification and legal review. See [Production eSign and eStamp](#production-esign-and-estamp) below.
- **Deposit escrow:** needs a regulated partner.
- **Registration fee estimate:** waits until the Registration Department's current fee table is confirmed.
- **Upload malware scanning:** needs a scanning service.
- **SMS and WhatsApp:** need DLT registration and approved WhatsApp templates.
- **Production deployment:** see the gates in [PRODUCTION-GROUNDWORK.md](PRODUCTION-GROUNDWORK.md).

## Production eSign and eStamp

A **sandbox** flow is implemented: pending long-term agreements can be signed online by both parties, a demo e-stamp is recorded, the final PDF is sealed with a SHA-256 hash, and a public verification page confirms the record. Every artefact is labelled `SANDBOX` / `DEMO`; it is **not** an Aadhaar eSign, a government e-stamp or a legally binding contract. The manual path (owner uploads an externally signed PDF; both parties confirm the same version) remains available as an alternative.

The sandbox is deliberately excluded from production claims. Required work before launch:

1. **Stamp duty (Kerala)** — compute duty from rent, deposit and term using current Kerala rates; collect it through the state e-stamping / authorised challan service before execution; record the e-stamp certificate number and embed the stamp on the final PDF. An unstamped or under-stamped agreement may be inadmissible in court, so this must happen before signing.
2. **eSign** — onboard as an Application Service Provider with a licensed eSign Service Provider (Certifying Authority). Submit only the document hash, authenticate both parties via Aadhaar e-KYC/OTP or DSC with explicit consent, then attach the returned digital signature certificate to the PDF. Retain the provider audit trail for the statutory period.
3. **Integrity and evidence** — store the final stamped+signed PDF in private storage, record SHA-256, signer identities, timestamps and transaction IDs, and verify signatures on download. Keep the existing gate that both parties confirm the latest version before activation.
4. **Registration boundary** — the 11-month fixed term is intended to stay outside compulsory registration under the central Registration Act, but state rules vary. Renewal must be a fresh agreement with fresh stamp duty, never an automatic extension that could create a continuous 12-month+ lease. Obtain Indian legal counsel review of the template, Kerala stamp rules and tenancy law before launch.

This work requires production provider credentials, real Aadhaar-linked signers and legal review. The sandbox demonstrates the flow in the demo; none of the production steps above are implemented.
