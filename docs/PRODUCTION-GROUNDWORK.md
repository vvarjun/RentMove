# Production groundwork and release gates

This MVP must not be used for real collection or represented as providing legally verified signatures. The production profile is not a release certification.

## Payment provider decisions and release gates

- Select a provider and obtain merchant, marketplace settlement and compliance approvals before enabling live credentials. Current checkout deliberately accepts test keys only.
- Persistent idempotency keys for payment initiation, refunds and ledger writes, plus signed webhooks with replay dedupe, are implemented in `payment_intents`, `payment_webhook_events` and `payment_refunds`. Validate the fields and event ordering against the live provider before enabling live keys.
- Provider captures are reconciled against invoices/bookings; refunds follow the short-stay policy; owner settlement is recorded by an operator (`owner_payouts`). Dispute handling and automated marketplace settlement are still open. Confirm operator procedures and audit trails with finance.
- The flow passed a local fake-provider regression (checkout, webhook-first settlement, replay, full/50% refunds, reconciliation, concurrent settlement) but has not been tested against a live merchant account. Independently review security, RBI requirements and financial controls. Do not treat mock ledger entries as evidence of payment.

## Product release scope

- Short stays: separate nightly rate; charge nightly rate × number of nights, no short-stay deposit; checkout date blocked for cleaning; confirmed provider payment required before production confirmation. Check-in is 2 PM Asia/Kolkata. Guest cancellation: full refund at least 24 hours before check-in, otherwise 50% until check-in; no guest self-service cancellation at or after check-in. Owner cancellation: full refund. Half refunds round to the nearest paisa, half up. A non-production simulation creates 15-minute holds, confirms demo bookings and records simulated cancellations/refunds, without contacting Razorpay or transferring money. It is disabled in `prod`. A provider-backed checkout (`/api/payments/checkout/*`) now serves both test and live modes. It verifies the checkout signature and captured payment, confirms the hold under the property lock, records `LATE_CAPTURE` when dates are no longer valid, executes policy-based provider refunds with idempotency keys, and accepts signed webhooks with replay dedupe. Legacy test-only order endpoints remain for the isolated regression. Manual owner settlement records an external bank transfer; automated marketplace settlement, disputes and live-provider validation remain release blockers.
- Long stays: a review-only summary PDF is available; it is not a complete agreement template and supports Latin-1 text only. The owner can upload an executed PDF to configured S3-compatible storage, both parties can confirm the same version, and activation rechecks availability. Integration tests used a local fake S3, not a real provider. Production still requires a legally reviewed template, secure bucket and IAM configuration, malware scanning, retention and privacy review, operator recovery, backup/restore testing, and end-to-end real-storage security verification.
- Long-term homes and land plots: advertising and enquiries only in the pilot; negotiations and signing happen outside RentMove. Long-term agreement/eSign/renewal writes under `/api/agreements/**` are disabled in the `prod` profile and remain in the codebase for a later release. New residential agreement drafts and stay requests cannot be created for plots.

## Contracts and legal review

- Obtain Kerala-specific legal advice on contract language, stamp duty, registration, privacy, retention and the enforceability of the proposed signing process.
- Implement immutable, versioned agreement documents, auditable party confirmations and secure retention. The proposed external-signing workflow does not require an in-app e-signature provider, but confirmations must not be described as independent signature or stamping verification.
- Confirmations do not verify signatures, stamping or registration. The legacy short-stay click-to-accept flow is not a legally verified signature and does not produce a registered contract.

## Security and operations

- Before deployment: threat model and independent security review; authentication rate limits, token lifecycle/revocation, secure storage, secret rotation, security headers and abuse monitoring.
- Configure TLS, restricted CORS, database access controls, backups and restore drills, centralized logs/metrics/alerts, incident response and a tested deployment process.
- Replace public local image storage with appropriately protected and scanned object storage. Assess privacy and data retention obligations before storing sensitive documents.
- Expand automated integration, authorization and concurrency tests; run production-like profiling, query analysis and load/soak tests. Search is paginated but performance has not been rebenchmarked.
