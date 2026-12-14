# Planned roadmap (not yet implemented)

The rental-ops MVP now covers agreements, rent invoicing, payments/manual collection, mock auto-debit, utility bills, commission, Premium subscription and owner/tenant dashboards. Next:

1. **Real payments** — provider-backed checkout, signed webhooks, full/50% refunds, reconciliation and manual owner settlement are implemented behind a strict live-key gate and passed a fake-provider regression. Still required for launch: live merchant approval and webhook validation, UPI AutoPay/eNACH mandate lifecycle, automated marketplace settlement, disputes, and independent financial/security review. See [PILOT-PLAN.md](PILOT-PLAN.md).
2. **Legally robust contracts (deferred)** — long-term listings are advertising/enquiry-only in the pilot and all agreement writes are disabled in `prod`. Versioned agreement PDFs and a sandbox eSign/e-stamp flow remain in the codebase for a later release, but a licensed eSign ASP, real e-stamp purchase, KYC/identity verification and legal review are still required. See [Production eSign and eStamp](#production-esign-and-estamp) below.
3. **Deposits & inspections** — the ledger is shipped: deposit receipt, move-in/move-out condition reports with photos, deductions (including unpaid rent and bills), settlement proposal, tenant accept/dispute, and refund with a 30-day due date. Next: real escrow through a regulated partner, an overdue-refund reminder, private (signed-URL) inspection photos and a PDF of the inspection to attach to the agreement.
4. **Owner automation** — email rent reminders are shipped (daily job, per-tenancy switch, manual "Send reminder"), with optional SMS/WhatsApp copies through Twilio (needs DLT registration and WhatsApp templates). Next: auto-invoice scheduling, late-fee rules, renewal offers and notice-period tracking.
5. **Premium analytics** — first version shipped: six-month rent/stay revenue trend, per-property outlook and per-stay payout statements, plus priority placement and a Premium host badge. Next: forecasts, occupancy history and exportable statements.
6. **Compliance** — Kerala stamp duty guidance is shipped (₹500 flat under one year, bands above it). Next: GST-ready invoices, TDS handling, accounting exports, and a registration fee estimate once the Registration Department's current fee table is confirmed.
7. **Maintenance & communication** — tickets, vendor assignments, in-app messaging/notifications, document vault.
8. **Marketplace depth** — S3 photo storage is built (`PHOTOS_BUCKET`); still to do: image resizing and malware scanning, PostGIS radius search, saved searches, moderation, verification badges, short-stay availability calendar.
9. **Security & scale** — refresh tokens, rate limiting, audit logs, stricter CORS, automated tests, observability and cloud deployment.

## Production eSign and eStamp

A **sandbox** flow is implemented: pending long-term agreements can be signed online by both parties, a demo e-stamp is recorded, the final PDF is sealed with a SHA-256 hash, and a public verification page confirms the record. Every artefact is labelled `SANDBOX` / `DEMO`; it is **not** an Aadhaar eSign, a government e-stamp or a legally binding contract. The manual path (owner uploads an externally signed PDF; both parties confirm the same version) remains available as an alternative.

The sandbox is deliberately excluded from production claims. Required work before launch:

1. **Stamp duty (Kerala)** — compute duty from rent, deposit and term using current Kerala rates; collect it through the state e-stamping / authorised challan service before execution; record the e-stamp certificate number and embed the stamp on the final PDF. An unstamped or under-stamped agreement may be inadmissible in court, so this must happen before signing.
2. **eSign** — onboard as an Application Service Provider with a licensed eSign Service Provider (Certifying Authority). Submit only the document hash, authenticate both parties via Aadhaar e-KYC/OTP or DSC with explicit consent, then attach the returned digital signature certificate to the PDF. Retain the provider audit trail for the statutory period.
3. **Integrity and evidence** — store the final stamped+signed PDF in private storage, record SHA-256, signer identities, timestamps and transaction IDs, and verify signatures on download. Keep the existing gate that both parties confirm the latest version before activation.
4. **Registration boundary** — the 11-month fixed term is intended to stay outside compulsory registration under the central Registration Act, but state rules vary. Renewal must be a fresh agreement with fresh stamp duty, never an automatic extension that could create a continuous 12-month+ lease. Obtain Indian legal counsel review of the template, Kerala stamp rules and tenancy law before launch.

This work requires production provider credentials, real Aadhaar-linked signers and legal review. The sandbox demonstrates the flow in the demo; none of the production steps above are implemented.
