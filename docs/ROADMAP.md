# Roadmap

## What is built

- **Marketplace:** listings with photos (local disk or S3 via `PHOTOS_BUCKET`), resized and stripped of metadata on upload, with thumbnails for search cards. Search by city, type and dates, or within a distance of a Kerala place or the browser's location (PostGIS). Saved searches with daily email alerts, an owner availability calendar with short-stay holds, enquiries and messaging, admin moderation, verified-owner badges, and a Premium host badge with priority placement.
- **Tenancy operations:** 11-month agreements with a stamp-paper PDF and a sandbox eSign/e-stamp flow, late-fee rules with a grace period, notice periods and move-out dates, renewal offers 45 days before the end, rent invoices and payments, utility bills, commission and owner/tenant dashboards.
- **Payments:** Razorpay checkout, signed webhooks, refunds and reconciliation behind a live-key gate, plus a simulated mode for demos.
- **Deposits and inspections:** deposit receipt, move-in and move-out condition reports with photos (served only through expiring signed links) and a PDF of each, deductions (including unpaid rent and bills), settlement proposal, tenant accept or dispute, a refund due 30 days after the tenancy ends, and a reminder when it is overdue.
- **Automation:** a daily job that creates upcoming rent invoices, applies late fees, sends renewal offers and email rent reminders (with optional SMS and WhatsApp copies through Twilio), chases overdue deposit refunds and repairs, and sends saved-search alerts.
- **Repairs and communication:** requests with photos, priorities and response targets, owner start and resolve with vendor and cost, tenant confirm or reopen, an update thread, reminders past the response target, a vendor directory, a per-tenancy document vault and an in-app notification bell.
- **Reports:** occupancy history, a rent forecast, and statements as CSV or PDF (including rent receipts for HRA).
- **Compliance:** Kerala stamp duty estimates (Schedule No. 33 as substituted from 1 April 2024), PAN and GSTIN validation, GST on commercial rent, TDS under section 194-IB, and an accounting export. All are guidance, not tax or legal advice.
- **Insights:** a FastAPI service for price and occupancy estimates and listing-quality checks, and Premium analytics (six-month collections trend, per-property outlook and payout statements).
- **Security and operations:** 15-minute access tokens with rotating HttpOnly refresh tokens and reuse detection, sign-out on all devices, per-account sign-in and per-user upload limits on top of nginx's per-IP limits, an append-only audit log of sign-ins and admin changes, and Actuator health and Prometheus metrics.
- **Engineering:** CI runs the backend tests, the frontend build, the insights tests against PostgreSQL and builds the Docker images. A staging deployment guide is in [DEPLOY.md](DEPLOY.md). Uploads are fully decoded and size-checked before they are stored. CORS is limited to one configured origin.

## Next

Work that can be built without outside providers:

1. **Audit of money and agreement changes:** extend the audit log beyond sign-ins and admin actions to payments, refunds, deposit settlements and agreement status changes.
2. **Tracing:** OpenTelemetry traces across the Spring API, the insights service and the notifier.
3. **Shared rate limits:** keep rate-limit buckets in PostgreSQL or Redis so several API instances share them.
4. **Map view:** a map on search results and a map picker for an owner's location pin (needs a tile provider's terms checked).
5. **Live notifications:** push the notification bell over Server-Sent Events instead of polling every minute.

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
