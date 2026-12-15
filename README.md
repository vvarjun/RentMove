# RentMove — Rental operations for Kerala

[![CI](https://github.com/vvarjun/RentMove/actions/workflows/ci.yml/badge.svg)](https://github.com/vvarjun/RentMove/actions/workflows/ci.yml) [![License: MIT](https://img.shields.io/badge/license-MIT-green.svg)](LICENSE)

A rental platform for Kerala: owners list homes, short stays and plots; tenants find them by place or distance; and once they agree, RentMove drafts the 11-month agreement to print on ₹500 stamp paper. It then runs the tenancy: rent, late fees, deposits, repairs, statements and tax.

**Live demo:** **[rentmove.13-127-242-184.sslip.io](https://rentmove.13-127-242-184.sslip.io/login)**. Sign in with one click as the owner, tenant or admin. It resets to fresh sample data every night, so click anything.

**Stack:** Spring Boot 3 (Java 21) · Angular 19 · FastAPI (Python 3.12) · PostgreSQL 16 + PostGIS · Flyway · Docker · GitHub Actions

## Highlights

- **Distance search with PostGIS.** "Within 10 km of Kakkanad" or "near me", closest first. Listings without an owner's pin are placed at their locality by a database trigger.
- **Stamp-paper agreements.** An 11-month lease laid out to print on Kerala ₹500 stamp paper, with the stamp duty worked out under the Kerala Stamp Act (Schedule 33, 2024).
- **Tenancy automation.** One daily job creates rent invoices, applies late fees, sends renewal offers and chases overdue deposit refunds and repairs. Every email goes through an outbox with a dedupe key, so a re-run never sends twice.
- **Sessions done properly.**
  - 15-minute access tokens, with refresh tokens in HttpOnly cookies that rotate on every use.
  - Replaying a used refresh token ends the whole session.
  - Per-account sign-in limits, and an append-only audit log enforced by a database trigger.
- **Money and tax rules as plain code.** Late fees, prorated rent, deposit settlement, GST on commercial rent, TDS under section 194-IB and PAN/GSTIN checksums are pure classes with direct unit tests.
- **Operable.**
  - Reports as CSV and PDF, with CSV cells protected against spreadsheet formula injection.
  - Prometheus metrics, health probes, and photo uploads re-encoded to strip GPS data.
  - CI runs 113 backend tests, the insights tests and a production frontend build.

## Screenshots

| | |
|---|---|
| ![Explore listings](docs/screenshots/explore.jpg) **Explore**: search by place and distance, closest first, with verified-owner badges. | ![Owner dashboard](docs/screenshots/owner-dashboard.png) **Owner dashboard**: rent roll, collections, overdue rent, bills and deposits held. |
| ![Reports](docs/screenshots/reports.png) **Reports**: occupancy by month, a rent forecast, statements as CSV or PDF, and GST/TDS guidance. | ![Notifications](docs/screenshots/notifications.jpg) **Notifications**: late fees, repair reminders and deposit updates from the daily jobs. |
| ![Agreements](docs/screenshots/agreements.png) **Agreements**: 11-month terms with late fees, notice period and the Kerala stamp duty worked out as you type. | ![Deposits and inspections](docs/screenshots/deposits.png) **Deposits**: deposit ledger plus move-in and move-out condition reports. |
| ![Repairs](docs/screenshots/repairs.png) **Repairs**: requests with priorities, response targets, saved vendors and an update thread. | ![Audit log](docs/screenshots/admin.png) **Admin audit log**: sign-ins, lockouts and every admin change, append-only. |

Screenshots use the seeded demo data (`DEMO_DATA=true`). Try it locally in a few minutes: see [Run](#run).

## Project status

This is a working MVP and a portfolio project, not a commercial service:

- **Payments.** Most internal payment flows are simulated ledger entries. Razorpay checkout for rent and short stays is built on the provider's API, with signed webhooks, refunds and reconciliation, but it has only been run against a local stub, never a live merchant account.
- **eSign and e-stamp.** The online signing flow is a sandbox and **not legally binding**.
- **Long-term agreements in production.** Agreement writes are switched off in the `prod` profile until the template has had legal review.

What a real launch would need is listed in [docs/ROADMAP.md](docs/ROADMAP.md).

## Architecture

```mermaid
flowchart LR
  user(["Owner / tenant browser"])
  subgraph web["web: nginx + Angular 19"]
    spa[Single-page app]
  end
  subgraph api["backend: Spring Boot 3, Java 21"]
    rest["REST API /api/**"]
    jobs["Daily jobs: invoices, late fees, reminders, alerts"]
  end
  subgraph py["insights: FastAPI, Python 3.12"]
    analytics["Analytics and agreement PDFs /insights/**"]
    notifier[Notifier worker]
  end
  db[("PostgreSQL 16 + PostGIS<br/>Flyway migrations")]
  outbox[[notification_outbox]]
  user --> spa
  spa -- "/api" --> rest
  spa -- "/insights" --> analytics
  rest --> db
  jobs --> db
  analytics -- read-only --> db
  rest -- queue emails and texts --> outbox
  outbox --- db
  notifier -- poll --> outbox
  notifier --> smtp[SMTP email]
  notifier --> twilio["Twilio SMS / WhatsApp"]
  rest -. optional .-> s3[("S3 photos")]
  rest -. test or live keys .-> razorpay[Razorpay]
```

- **One database, two services.** The Spring API owns writes and schema (Flyway). The FastAPI service reads the same database read-only and verifies the API's JWTs, so analytics and PDFs never need their own login.
- **Outbox for every message.** Features never send email or texts directly: they insert a row with a dedupe key into `notification_outbox` in the same transaction, and the notifier worker delivers it. A failed send cannot roll back a payment, and a retried job cannot send the same reminder twice.
- **Pure rule classes.** Money and state rules (`DepositRules`, `StampDuty`, `TenancyRules`, `TaxRules`, `AccountingRules`, `ReportRules`, `MaintenanceRules`, `RentReminderPlan`) have no database or Spring dependencies and are unit-tested directly; services wrap them with persistence and permissions.
- **CI** (`.github/workflows/ci.yml`) runs the backend tests, the production frontend build, and the insights tests against a PostGIS service.

## What is implemented

**Marketplace**
- Spring Boot REST API with PostgreSQL, Flyway, Bean Validation, JWT auth and roles (`USER`, `OWNER`, `ADMIN`)
- Public listing search, property details, owner listing management, authenticated enquiries
- Rental search by short/long stay and an inclusive requested date range. Owners specify the stay type and one availability window when creating or editing a listing.
- Owners can enter a separate nightly rate for short stays. Checkout uses Razorpay **test** keys in lower environments and **live** keys only in `prod`; the simulation remains available as a labelled demo. The platform commission is **retained from the owner payout** (default 10% free / 7% Premium) and is shown in the quote and owner dashboard. Owner payouts are recorded manually by an operator; no automatic bank transfers are made.
- Authenticated users can request an indicative quote at `GET /api/short-stays/quote?propertyId=...&checkIn=YYYY-MM-DD&checkOut=YYYY-MM-DD`. It prices nights and checks availability including the checkout-day cleaning buffer, but does not hold dates or initiate payment.
- A short-stay **simulation** remains available in non-production profiles: the guest accepts cancellation terms, receives a hold and can simulate payment to confirm a booking. Owners can cancel and record a simulated full refund; guests can cancel under the displayed policy. **No Razorpay call or real payment/refund occurs.** The simulation is disabled in `prod` and can be disabled elsewhere with `APP_SHORT_STAY_TEST_HOLDS=false`. Never use it with real customers or funds.
- A separate **Razorpay test-mode short-stay checkout** is available in non-production profiles when `rzp_test_...` keys are configured. It creates a test order, verifies the checkout signature and captured payment, then confirms the held dates. Test refunds and late-capture reconciliation remain manual. See [Razorpay test checkout for short stays](#razorpay-test-checkout-for-short-stays).
- **Land & plots section** — a dedicated home-page section lists plot ads for sale or lease, with a "See all plot ads" shortcut. Plots are advertising-only: no booking, agreement or payment, and the detail page tells buyers to verify title, approvals and boundaries directly with the owner.
- Private enquiry conversations: owners and tenants can exchange messages about terms before the owner prepares an agreement. Use Refresh to check for replies; the owner is also emailed and sees it under the notification bell (see below).
- Multi-photo listings: owners upload up to 10 JPG/PNG/WebP/GIF photos per property (8 MB each); the first photo is the cover, and the detail page shows a thumbnail gallery. JPEG and PNG uploads are turned upright, capped at 2000 px and stripped of EXIF metadata (which can include GPS), and search cards load 480 px thumbnails
- Angular 19 standalone UI for browse, login, owner dashboard and listing creation with drag-free photo upload

**Rental operations**
- **Long-term listings are advertising-only** — tenants send an enquiry with their dates and questions; an enquiry never reserves dates or creates an agreement. The agreement/eSign/renewal backend is still present for a later release, but every write under `/api/agreements/**` returns 503 in `prod` until legal, stamping and provider work is complete. Local/demo profiles keep the full agreement flow. Confirmed agreements (where enabled) cannot overlap.
- **Renewal on request** — within 90 days of an active 11-month agreement's end, either party can request renewal; the other party approves or declines. Approval creates a **fresh 11-month agreement** for the following term after a new availability check; the original stays active until the fresh one is signed and confirmed by both parties. Nothing renews automatically. Each term needs a fresh agreement and applicable stamp duty. This is product behaviour, not legal advice: a legally valid e-signature and government registration are not implemented, and state stamp/tenancy rules must be reviewed with counsel.
- Long-term agreement participants can download a **review-only PDF summary** of recorded terms. It is not the linked legal template, a complete agreement, or proof of signing. The initial PDF implementation supports Latin-1 text only and refuses unsupported characters rather than altering them.
- Executed PDFs are stored in a configured private S3-compatible bucket. Both parties can download the current document and must separately confirm its ID and SHA-256 hash; replacing it resets confirmations. RentMove does not independently verify signatures or stamping.
- **Sandbox online signing (demo/local only)** — pending long-term agreements show an Aadhaar-style eSign panel. Each party enters the last four Aadhaar digits, gives consent, receives a sandbox OTP on screen, and signs; the second signature records a demo e-stamp, seals the PDF and activates the agreement after a fresh availability check. Every record is labelled `SANDBOX` / `DEMO` and is **not** an Aadhaar eSign, a government e-stamp or a legally binding contract. A public `/verify/:code` page confirms the recorded code, parties (masked), document hash and e-stamp status. See [Sandbox eSign and e-stamp](#sandbox-esign-and-e-stamp).
- **Rent invoices** — monthly invoices generated from the agreement start date, anchored to the owner's billing day. Final partial periods are pro-rated by days.
- **Payments** — tenant "pay now" (UPI/card/net-banking, simulated) or owner "record payment" (cash/bank transfer). Partial rent payments supported. Every payment is written to a ledger.
- **Auto-debit** — tenant sets up a mock UPI AutoPay / eNACH / card mandate per agreement, can revoke it, and can run due auto-debits. Items over a mandate limit are skipped and reported.
- **Utility bills** — separate water/electricity/internet/maintenance bill module tied to the active agreement. Owner raises, voids or records an offline payment; tenant pays.
- **Commission** — one-time platform commission on each signed long-term agreement (default **5% free / 2% Premium**), settled by the owner in the app (mock); applies when the long-term backend is re-enabled. Short-stay commission is **retained from the owner payout** (default **10% free / 7% Premium**); the guest pays only the quoted stay total.
- **Premium subscription** — owner subscribes (default ₹499 / 30 days, mock) to unlock revenue and occupancy analytics, per-property and per-stay payout statements, priority marketplace placement with a **Premium host** badge, and reduced commission on short stays (and on long-term signings when that backend is re-enabled).
- Repeating a subscription purchase while Premium is active returns the existing plan without another ledger entry. A new purchase is allowed after cancellation or expiry; automatic renewal is not implemented.
- **Dashboards** — owner portfolio totals (rent roll, collected this month, outstanding/overdue rent, utility dues, deposits held, commission due, short-stay commission and payouts due) plus Premium analytics and payout detail. Tenant home shows active rentals, next rent due, outstanding rent and bills.
- **Payment history** — role-aware ledger showing incoming and outgoing entries for owners, and outgoings for tenants.

## Run

1. Install Java 21+, Maven 3.9+, Node 20+ / npm, Docker.
2. `docker compose up -d db`
3. `cd backend && mvn spring-boot:run` (API on `http://localhost:8080`, Swagger at `/swagger-ui.html`)
4. `cd frontend && npm install && npm start` (UI on `http://localhost:4200`)
5. Optional analytics service (Python / FastAPI): see [insights/README.md](insights/README.md). Run the API and the insights service with the same `JWT_SECRET`, then `cd insights && uvicorn app.main:app_factory --factory --port 8000`. The owner **Insights** page (nav bar) needs it.

If port 8080 is already busy, run the API on another port with
`mvn spring-boot:run -Dspring-boot.run.arguments=--server.port=8081`, then start the UI with
`API_PROXY_TARGET=http://localhost:8081 npm start`. The dev proxy reads `API_PROXY_TARGET` and defaults to `http://localhost:8080`.

To load the local Razorpay **test** keys and enable private local storage for executed agreements, start the API with the local profile:
`mvn spring-boot:run -Dspring-boot.run.profiles=local`. Uploaded signed PDFs are then kept in `backend/private-agreements/` (gitignored). Production must configure `app.agreement-bucket` (S3) instead; local disk storage is only used when no bucket is set.

### Reset short-stay test data

To clear short-stay holds, simulated bookings and Razorpay test orders for a fresh test, run:

```bash
CONFIRM_RESET=yes ./scripts/reset-short-stay-demo.sh
```

This does not delete users, properties, long-term agreements, invoices or payments.

### Demo listings and browser session

Add the curated, clearly illustrative Kerala listings (Fort Kochi, Kakkanad, Marine Drive, Munnar, Kumarakom, Varkala, Wayanad, Marari) with:

```bash
BASE=http://localhost:8080 python3 scripts/seed-demo-kerala-listings.py
```

The script is idempotent and skips titles that already exist. Titles, localities and rent levels are inspired by public Kerala rental/homestay listings; the photos are Unsplash images and the records are sample presentation data, not real offers.

Sign-in returns a **15-minute access token**, which the app keeps in the browser and sends as a bearer token, and sets a **30-day refresh token** as an `HttpOnly`, `SameSite=Strict` cookie scoped to `/api/auth`, which page scripts cannot read. When the access token expires the app gets a new one silently. Refresh tokens rotate on every use; if a used one is presented again, the whole session is revoked. Log out revokes the session on the server, and **Account details → Sign out on all devices** revokes every session. After **30 minutes of inactivity** the app shows a warning and then signs out automatically. For a shorter demo timeout set `localStorage.setItem('rentmove_idle_minutes','0.2')` before logging in.

### Google Sign-In

The login page supports Google Sign-In through Google Identity Services:

- Set `GOOGLE_CLIENT_ID=<your OAuth web client ID>` for the backend and restart it. `GET /api/auth/google/config` then reports `enabled: true`, and the official Google button is rendered. The ID token is verified with Google's tokeninfo endpoint (audience and email verification are checked) before RentMove issues its own JWT. New Google users are created as tenants; existing users keep their role.
- Without a Client ID, the **local** profile enables a clearly labelled **“Continue with Google (demo)”** button that signs in a sample account (no Google account or credentials needed). Choose Tenant or Property owner with the dropdown. This fallback is disabled automatically in `prod` and can be turned off with `GOOGLE_DEMO_ENABLED=false`.

The account menu in the header (avatar + display name) opens **Account details**, **Settings**, **Dashboard** and **Log out**. Settings includes the inactivity timeout used by the cookie-based session. Sign-in provider, name and email are stored with the session cookies. These are demo cookies, not server-issued HttpOnly sessions; production should use HttpOnly cookies and a proper OAuth backend flow.

### Live Aadhaar eSign with Digio (optional)

Off by default. When `DIGIO_ENABLED=true`, a pending long-term agreement also shows "Sign with Aadhaar eSign (Digio)". Either party gives consent and RentMove sends the agreement PDF to Digio. Digio emails each of the owner and the tenant a link to its hosted Aadhaar eSign page, so RentMove never sees an Aadhaar number or OTP. When Digio reports that **both** have signed, RentMove downloads the signed PDF, stores it privately, records its SHA-256, sets the agreement's signature mode and verification code, and activates the agreement after the usual availability recheck.

1. Create a Digio account and get the client id and client secret (use the sandbox first: `https://ext.digio.in:444`).
2. In the Digio dashboard, set the webhook URL to `https://<your-domain>/api/webhooks/digio`, subscribe to `doc.signed`, `doc.sign.failed` and `doc.sign.rejected`, and copy the webhook secret.
3. Set `DIGIO_ENABLED=true`, `DIGIO_CLIENT_ID`, `DIGIO_CLIENT_SECRET`, `DIGIO_WEBHOOK_SECRET`. Set `DIGIO_SANDBOX=false` and `DIGIO_BASE_URL=https://api.digio.in` only for production.
4. Optionally allow only Digio's webhook IPs at the proxy (listed in Digio's webhook FAQ).
5. **Check the three API paths** (`DIGIO_PATH_CREATE`, `DIGIO_PATH_DETAILS`, `DIGIO_PATH_DOWNLOAD`) and the per-signer fields in `DigioClient.createSignRequest` against your Digio account's API reference. They could not be confirmed from the public documentation when this was written.

Webhook requests are accepted only with a valid `X-Digio-Checksum` (HMAC-SHA256 of the raw body with the webhook secret). The payload is never trusted for the outcome: RentMove re-reads the document from Digio and seals only if Digio reports it `completed`. If a webhook is missed, "I have signed — check status" re-checks with Digio.

Not handled here: **e-stamp**. Digio is used for the signatures only; buy and attach the stamp paper separately. The existing `/api/agreements/**` write gate in `prod` also blocks starting a signing request until you lift it. This is not legal advice: have an advocate confirm the flow, consent text and stamping before real parties use it.

### Sandbox eSign and e-stamp

Pending long-term agreements expose an online signing panel in demo/local profiles (writes are disabled in `prod`). It is a **product demonstration**, not a legal signing service:

1. Each party enters the last four Aadhaar digits and gives explicit consent. The full Aadhaar number is never collected or stored.
2. `POST /api/agreements/{id}/esign/start` creates a six-digit OTP. In sandbox mode the OTP is returned in the response and shown on screen because no SMS or Aadhaar provider is connected. It expires after 10 minutes; five wrong attempts fail the request.
3. `POST /api/agreements/{id}/esign/verify` records the signature time, IP, user agent, consent version and a sandbox certificate serial in `agreement_esign_audit`.
4. After both parties sign, the API records a **demo** e-stamp, appends a signing and e-stamp page to the review PDF, stores it as the executed document with a SHA-256 hash, and activates the agreement after a fresh availability check.
5. `GET /api/verify/{code}` (public) confirms the record with masked names. The UI route is `/verify/:code`.

This is not an Aadhaar eSign. It does not use Aadhaar e-KYC, a DSC, a licensed ASP or a real e-stamp, and creates no legal obligation. The implementation is `SandboxEsignProvider`; `EsignProvider` is the adapter boundary for a licensed provider. To go live you must:

- contract a licensed eSign ASP (for example Digio, Leegality or NSDL) and implement its hosted Aadhaar eSign/e-KYC flow, consent, redirect/callback signature verification and DSC;
- integrate a real Kerala e-stamp purchase, including duty calculation, certificate number and embedding in the final PDF;
- add provider webhooks, idempotency, retention and reconciliation;
- obtain Indian legal review of the agreement template, stamp duty and the registration boundary.

Never present a sandbox record as legally signed, stamped or verified.

### Temporary public preview

Keep the API and UI running, then expose the UI (the UI proxies `/api` to the backend). Start the API with demo data and with forwarded headers turned on, so that rate limits and the audit log see each visitor's address rather than the proxy's:

```bash
cd backend && DEMO_DATA=true FORWARD_HEADERS_STRATEGY=native mvn spring-boot:run
```

Without `FORWARD_HEADERS_STRATEGY=native`, every visitor appears as `127.0.0.1` and shares one allowance of 20 sign-ins per 10 minutes.

**Current setup — Cloudflare quick tunnel (free, URL changes on restart):**

```bash
brew install cloudflared
./scripts/demo-tunnel.sh            # prints the public https://*.trycloudflare.com URL
./scripts/demo-tunnel.sh --restart  # same, but reconnects automatically if it drops
```

The script checks that the UI is up, writes the current URL to `/tmp/rentmove-tunnel-url.txt` and logs to `/tmp/cloudflared.log`. Each restart produces a new random URL, so re-share the link if the tunnel is restarted.

**Optional stable hostname (ngrok free plan):** every ngrok account gets one permanent dev domain, so the link survives restarts. This needs a free account and authtoken.

```bash
brew install ngrok/ngrok/ngrok
ngrok config add-authtoken <YOUR_TOKEN>   # once, from dashboard.ngrok.com
ngrok http 4200                            # reuses your account's <name>.ngrok-free.app
```

Free-plan ngrok visitors see a one-time "Visit site" interstitial that is suppressed for 7 days per browser. The Angular dev server allows both `.trycloudflare.com` and `.ngrok-free.app` hosts. Neither option has an uptime guarantee, and anyone with the link can access the demo accounts and create test records. Use test-mode Razorpay only, do not upload real documents or personal data, and stop the tunnel after the demo.

### Demo data

Seed a ready-made Kerala marketplace and full rental history by starting the API with demo seeding enabled:

```bash
DEMO_DATA=true mvn spring-boot:run
```

The seeder is idempotent and never touches existing accounts. It runs only when `demo.owner@rentmove.local` is absent, and adds 6 Kerala properties (rentals, a plot and a room), two active agreements (one long-term with a partial payment plus an overdue balance, one short-term with a settled commission), paid and unpaid utility bills, an auto-debit mandate, an owner enquiry and a Premium subscription.

Demo accounts (password `password123`):

| Email | Role |
|---|---|
| `demo.owner@rentmove.local` | OWNER (Premium) |
| `demo.tenant@rentmove.local` | USER (long-term tenancy) |
| `demo.tenant2@rentmove.local` | USER (short-term stay) |

Demo photos are Unsplash images loaded from `images.unsplash.com`, so an internet connection is needed to display them. Uploaded photos are stored locally under `uploads/` by default.

### Owner listing and photo editing

On the owner dashboard, choose **Edit listing & photos** to update a listing (including closed listings), upload or remove photos, and choose the cover. Changes take effect when saved. Removing a photo from a listing does not delete the underlying uploaded file.

For date-filtered search, owners must specify both availability dates. Existing listings default to an unspecified stay type and no dates until their owner edits them. Date search only returns rentals whose owner-provided window covers the entire requested range and does not overlap a confirmed agreement, owner block or unexpired hold. **Start and end dates are both inclusive**, preserving existing agreements and billing: a new stay can start the day after the previous end date. A blank agreement end date blocks indefinitely. Results are indicative until an agreement is confirmed.

On the owner dashboard, open **Calendar** for a property to see what reserves it: active agreements, short-stay bookings, owner blocks and temporary holds. An active agreement is shown as a derived entry — no separate `calendar_blocks` row is created, and it cannot be removed from the calendar; terminate the agreement to release the dates. Only owner blocks and temporary holds are removable. Cancelled and expired holds are hidden because they no longer reserve anything. Owners can block dates or place a 1–168 hour hold on the dates of a draft/pending agreement with an end date; the hold panel is only shown when such an agreement exists. Drafts and invitations alone do not reserve dates. A hold expires automatically and is released when its agreement is accepted, declined or closed. Confirmation rechecks conflicts under a per-property database lock; a PostgreSQL exclusion constraint additionally prevents overlapping confirmed agreements. Owners can currently set one broad availability window plus individual blocks, rather than recurring or multiple availability windows. Holds require manual creation and have no notifications or automated payment expiry workflow.

### Razorpay test checkout for rent

Create Razorpay **test-mode** API keys in the Razorpay dashboard; never commit them. Start the backend with `RAZORPAY_KEY_ID=rzp_test_...` and `RAZORPAY_KEY_SECRET=...` in its environment. Log in as a tenant with an outstanding invoice and choose **Razorpay test checkout** on Rent. Razorpay Checkout loads from Razorpay, so internet access is required. Use Razorpay's current test-payment instructions. The server creates the INR order for the invoice balance and verifies the checkout signature and the captured payment's order, currency and amount before writing a test ledger entry. Only test keys are accepted.

For local development, put `RAZORPAY_KEY_ID` and `RAZORPAY_KEY_SECRET` in the ignored `backend/.env` file, and start from the `backend` directory with `mvn spring-boot:run -Dspring-boot.run.profiles=local`. The local profile imports that file; the older `application-local-secrets.yml` file is no longer loaded. Do not share either file. The `prod` profile reads environment variables, which should be supplied by a deployment secret manager. Live keys are rejected outside `prod`, and test keys are rejected in `prod`; live mode also requires `RAZORPAY_WEBHOOK_SECRET`. Provider keys must come from a secret manager, and the production profile alone does not make this integration production-ready.

These keys identify RentMove's Razorpay merchant account, not each tenant. Automatically paying individual property owners would require a separate provider-supported marketplace onboarding and settlement integration; it is not implemented.

Without credentials, online checkout returns 503; the separately labelled mock payment remains available. Utility bills, subscriptions, commission and auto-debit remain simulations. Provider payments, signed webhooks, refunds and reconciliation are implemented for invoices and short stays, but owner transfers are recorded manually and a live launch still requires provider approval, security review and the release gates in [docs/PRODUCTION-GROUNDWORK.md](docs/PRODUCTION-GROUNDWORK.md). If an invoice changes while checkout is open, verification can fail after capture and requires operator reconciliation; do not retry blindly.

### Razorpay test checkout for short stays

Short stays use a separate test-only order table and API; they are not part of the rent-invoice ledger. With `rzp_test_...` keys configured in a non-production profile:

1. The guest selects dates, accepts the cancellation terms and chooses **Pay with Razorpay test checkout**.
2. RentMove creates a 15-minute hold, then asks the server to create an INR test order for `nightly rate × nights`. There is no short-stay deposit.
3. Razorpay Checkout opens in test mode. The server verifies the checkout signature and then fetches the payment to confirm it is **captured**, uses the same order, is in INR, and matches the order amount.
4. Only then is the booking confirmed. The checkout date stays blocked for cleaning.

A test order is reused if checkout is reopened while the hold is valid. Duplicate callbacks are idempotent. If payment is captured after the hold expired or the listing changed, the booking is **not** confirmed; the order is marked `LATE_CAPTURE` and shown to the guest and owner as **NOT CONFIRMED** for manual reconciliation in the Razorpay test dashboard. Closing checkout or an ambiguous provider response locks the page out of retrying to avoid a duplicate payment; reconcile first.

The UI now uses the generic checkout endpoints in both modes; the separate test-only order API remains for the isolated regression. Provider refunds follow the displayed policy (full at least 24 hours before 2 PM IST check-in, 50% within 24 hours, no guest self-service at or after check-in, owner cancellation full) and use a provider idempotency key. Signed webhooks can settle a capture after the browser closes, and event replays are deduplicated. Manual owner settlement records the external bank transfer; nothing is transferred automatically. Live mode still requires a real merchant account, webhook configuration and operational review. Never describe test payments as real.

The isolated regression is `scripts/test-short-stay-razorpay.py`. It defaults to `BASE=http://localhost:8087` and can start a local fake provider with `--fake-provider`; that fake is not Razorpay and cannot validate real provider behaviour. Start the API with `SPRING_PROFILES_ACTIVE=test`, `APP_RAZORPAY_TEST_API_URL=http://127.0.0.1:9099/v1`, `RAZORPAY_KEY_ID=rzp_test_fake`, `RAZORPAY_KEY_SECRET=fake_secret` and an isolated database. Set `TEST_DB` to that database name to exercise late capture with `docker exec`. The override URL is restricted to a loopback stub in the `test` profile.


### Provider payments (live pilot)

Configure `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` and `RAZORPAY_WEBHOOK_SECRET` in the environment. In `prod`, a `rzp_live_...` key and a webhook secret of at least 16 characters are required; other profiles accept only `rzp_test_...` keys. `GET /api/payments/checkout/config` reports the active mode so the UI can label checkout correctly. `RAZORPAY_API_URL` may only be overridden to a loopback stub in the `test` profile.

- `POST /api/payments/checkout/orders` — `{kind: RENT_INVOICE|SHORT_STAY, referenceId, requestKey}`. The server derives the amount and creates a provider order; the same request key reuses the same order.
- `POST /api/payments/checkout/verify` — `{intentId, orderId, paymentId, signature}`. Verifies the checkout signature and the captured provider payment before writing the ledger entry or confirming the stay.
- `POST /api/webhooks/razorpay` — public endpoint; verifies `X-Razorpay-Signature` against the raw body and deduplicates events. `payment.captured`, `payment.failed` and `refund.processed` are handled.
- `POST /api/short-stays/{id}/cancel` — requests a provider refund under the cancellation policy (full for owners, full/50% for guests based on the 24-hour rule).
- `GET /api/payments/bookings`, `GET /api/payments/intents` — per-user view of online bookings and payment state.
- `GET /api/payments/admin/stuck`, `POST /api/payments/admin/reconcile/{id}`, `GET /api/payments/admin/payouts`, `POST /api/payments/admin/payouts/{bookingId}/mark-paid` — `ADMIN` operator tools for ambiguous payments and manual owner settlement. Owners see their own pending amounts at `GET /api/payouts/pending` and history at `GET /api/payouts`.

Amounts are always paise from the server; the client never supplies a price. Webhook events are recorded before processing, so replays cannot apply a transition twice. Refunds carry a provider idempotency key. The flow was verified with a local fake provider via `scripts` in the test workspace; it has not been run against a live Razorpay account.

### Smoke test

With the API running and `curl` + `jq` installed, exercise the whole flow (register → listing → agreement → invoices → payments → utility bill → auto-debit → commission → Premium → dashboards):

```bash
BASE=http://localhost:8080 ./scripts/smoke-flow.sh
```

For overlap, hold, block, search and concurrent-confirmation checks, run `BASE=http://localhost:8080 python3 scripts/test-calendar.py`. It creates labelled test accounts and records and does not delete existing data.

For concurrent mock utility payment, commission and subscription checks, run `BASE=http://localhost:8080 python3 scripts/test-payment-races.py` against an isolated test database. It creates test accounts and records and does not delete them.

`scripts/test-executed-agreements.py` checks private-document permissions, version replacement and activation against an isolated API and S3-compatible store. Its `--fake-s3` mode is an unauthenticated in-memory test stub and must only run locally; it is not suitable for production or real documents.

Run `BASE=http://localhost:8080 python3 scripts/test-search-pagination.py` against an isolated database to check paginated date search. It creates labelled records and does not delete them.

On an isolated database, `BASE=http://localhost:8080 python3 scripts/test-short-stay-holds.py` checks competing holds, idempotency, cleaning buffer, simulated booking and owner cancellation. It creates records and does not delete them.

To add clearly labelled short-stay demo listings to an existing demo database, run `BASE=http://localhost:8080 python3 scripts/seed-demo-short-stays.py`. It logs in as `demo.owner@rentmove.local`, skips titles that already exist, and prints the guest account `demo.tenant@rentmove.local` / `password123`. These listings are for test bookings only; no real property or payment is involved.

### Try the full flow
1. Register an **OWNER**, add a residential `RENT` property and set its stay type, deposit and conditions. Existing listings need these fields set before direct requests are enabled.
2. Register a **USER** (tenant) with a second email. On the listing, select dates, review the terms and request owner approval. Questions and requests for changes are optional and do not themselves change the listed terms.
3. In a local/demo profile, long-term requests can still be made: choose an end date within 11 months of the start. Either use the **sandbox eSign** panel (both parties sign with a screen-shown OTP; clearly not legally binding) or complete signing externally and have the owner upload the executed PDF. In the manual path, both parties download, review and confirm the same version. Agree any changes separately, update the listing and have the tenant submit a new request. Do not upload real documents until storage and privacy controls are reviewed.
4. When both confirm, availability is rechecked and, if free, the tenancy activates, invoices are generated and commission becomes due. Separately, short stays offer instant booking through the simulation or Razorpay test checkout in non-production profiles; neither moves real money.
5. Near the end of an active term, either party can request renewal on the **Agreements** page. The other party approves or declines; approval creates a fresh 11-month agreement after a new availability check, and it activates only after both parties confirm its executed PDF.
6. As the tenant: enable auto-debit, pay an invoice and a utility bill (mock).
7. As the owner: create a utility bill, record a cash payment, settle commission, open **Premium** and subscribe.
8. Compare the owner dashboard before/after Premium: the per-property outlook unlocks.

## Moderation, notifications, ranking and draft agreements

- **Admin moderation** — an `ADMIN` can flag a listing (with a reason) to hide it from search and its public page, and approve it again. Listings are published immediately; flagging is after the fact. API: `GET /api/admin/properties?moderation=ALL|FLAGGED|APPROVED`, `POST /api/admin/properties/{id}/flag`, `POST /api/admin/properties/{id}/approve`. The Angular **Moderation** page uses it. A flagged listing also rejects new enquiries, short-stay holds and agreements (a database rule, Flyway V20; the API answers 409), while existing holds, conversations and agreements continue. There is no sign-up path for admins; promote a user in the database (see `docs/DEPLOY.md`).
- **Email notifications** — database triggers (Flyway V19) queue an email to `notification_outbox` for a new enquiry, a confirmed or cancelled short stay, and a flagged or restored listing. The `notifier` worker (`python -m app.notifier`, in `insights/`) delivers them: `NOTIFY_MODE=console` logs them, `smtp` sends them. A notification failure never breaks the action that triggered it. Delivery is at-least-once.
- **Rent reminders** — a daily job in the API (09:00 India time, Flyway V22) emails the tenant about each unpaid rent invoice on an active tenancy: once 1-3 days before the due date, once on the due date, then up to 3 times a week apart while it is overdue. The owner gets one email when an invoice first goes overdue. On **Rent & bills** an owner can turn automatic reminders off per tenancy and press **Send reminder** on any open invoice (once a day per invoice). Every reminder has a dedupe key in `notification_outbox`, so re-runs, missed days and several API instances never send the same one twice; the `notifier` worker delivers them. Invoices more than 3 weeks overdue when reminders first see them get no automatic email. API: `POST /api/invoices/{id}/remind`, `PUT /api/invoices/reminders/agreements/{agreementId}` `{"enabled":false}`.
- **SMS and WhatsApp reminders (optional, off by default)** — a user can add an Indian mobile number and opt in to SMS and/or WhatsApp under **Settings** (`GET`/`PUT /api/account/messaging`, Flyway V23). Opted-in tenants then also get a short text for each rent reminder above. The notifier sends them through Twilio (`MESSAGING_MODE=twilio`); SMS to Indian numbers needs DLT registration and WhatsApp needs approved templates. Setup: `docs/DEPLOY.md` section 9. Not yet tried against a live Twilio account.
- **Repairs and maintenance** — on the **Repairs** page (Flyway V25) either party raises a request on an active tenancy with a category, priority and up to 6 photos. The owner starts the work (optionally with a vendor, phone and visit date) and marks it fixed (optionally with the cost and who bears it); the tenant confirms the fix or reopens it with a reason. The owner can close a fixed request if the tenant has not responded in 7 days; the person who raised it can cancel it before work starts. Both parties post updates in a thread, and each step emails the other party. Requests still open past RentMove's suggested response time (urgent 1 day, high 3, normal 7, low 14) are flagged; these are guidance, not legal deadlines. API: `GET`/`POST /api/maintenance`, `GET /api/maintenance/{id}`, `POST /api/maintenance/{id}/status`, `POST /api/maintenance/{id}/comments`.
- **Stamp duty guide** — each long-term agreement, and the new-agreement form, shows its stamp duty from the Kerala Stamp Act, 1959, Schedule No. 33 as substituted by the Kerala Finance Act, 2024 (from 1 April 2024): a flat ₹500 for a lease of less than one year, which every RentMove agreement is (11 months at most). For a year or more it names the band (duty as a conveyance on 10% to 90% of the property's value) and says registration is required, without inventing a figure that needs a valuation. Other states get no figure. The stamp-paper PDF cites the same schedule entry. Public API: `GET /api/stamp-duty?state=Kerala&startDate=2027-01-01&endDate=2027-11-30`. Guidance only, not legal advice.
- **Security deposits and inspections** — on the **Deposits** page (Flyway V24) the owner records the deposit received (also written to payment history). Either party starts a move-in or move-out inspection from a room-by-room checklist, marks each item's condition with notes and up to 6 photos, and submits it; the other party acknowledges or disputes it with a comment. Once the tenancy has ended (terminated, or past its end date) the owner lists deductions, with one button to add every unpaid rent invoice and utility bill and a **Deduct** button on damaged move-out items, then proposes the settlement. The tenant accepts it or disputes it with reasons; changing a deduction withdraws the proposal. The owner records the refund, which is due 30 days after the tenancy ends; deductions beyond the deposit show as a shortfall rather than a negative refund. Each step emails the other party through the outbox. RentMove keeps the record only: it does not hold the deposit in escrow. API: `/api/deposits/{agreementId}` (`/receipt`, `/deductions`, `/deductions/unpaid`, `/propose`, `/respond`, `/refund`) and `/api/inspections` (`POST`, `PUT /{id}`, `/{id}/submit`, `/{id}/respond`, `DELETE /{id}`).
- **Agreement for stamp paper** — on a long-term agreement, **Stamp-paper copy (PDF)** lays out the 11-month agreement to print on Rs. 500 non-judicial stamp paper: page 1 starts below the printed stamp (120 mm on A4, 140 mm on Legal), every page has initial lines for both parties, and it ends with an attestation and two witness blocks. `GET /insights/agreements/{id}/document.pdf?layout=stamp_paper&paper=A4|LEGAL&stamp_space_mm=60..200`. It uses the same switch as the draft, so it is off in production until the template has had legal review.
- **Search ranking** — results are ordered Premium hosts first, then by a 0-100 listing-completeness score (`listing_quality_score`, kept in step with `insights/app/analytics/quality.py` by a parity test), then newest.
- **Draft rent agreement** — the **Download draft agreement (PDF)** button on the Agreements page asks the insights service to generate a clause-based draft of an 11-month residential rent agreement. It is a starting draft with default clauses labelled as such, not legal advice, not stamped and not a legal instrument. Disabled by default in production (`INSIGHTS_ENV=prod`) until the template has had legal review.
- **Deployment** — Dockerfiles for every service, `docker-compose.prod.yml` and `docs/DEPLOY.md` for a staging/demo deployment on AWS.

## Owner tools, reports and compliance

- **Daily jobs** — one scheduled run (also `POST /api/admin/jobs/daily?date=` for admins) creates upcoming rent invoices for every active tenancy, applies late fees, sends renewal offers, reminds owners of deposit refunds past their due date, chases repairs past their response target, emails saved-search alerts and clears expired sessions. Every email has a dedupe key, so re-runs never send twice.
- **Late fees and notice** — an agreement can carry a flat or percentage late fee with a grace period (capped at 10% of the month's rent) and a notice period. Either party can give notice with a move-out date, and withdraw it. Both appear in the stamp-paper PDF. API: `POST`/`DELETE /api/agreements/{id}/notice`.
- **Renewal offers** — 45 days before an 11-month term ends, both parties are emailed to start a fresh agreement (never an automatic extension).
- **Inspections** — each submitted inspection downloads as a PDF to attach to the agreement (`GET /api/inspections/{id}/pdf`). Inspection and repair photos are served only through signed links that expire within about 6 hours.
- **Reports** — on the **Reports** page: occupancy by month, a rent forecast from signed agreements, and statements for any date range as JSON, CSV or PDF (the tenant's statement doubles as rent receipts for an HRA claim). API: `GET /api/reports/occupancy?months=12`, `/forecast?months=6`, `/statement?from=&to=&format=json|csv|pdf`. CSV cells are protected against spreadsheet formula injection.
- **Notifications, vendors and documents** — a notification bell in the header lists every email the app has sent you. Owners keep a vendor directory (plumbers, electricians) to pick from on repairs. Each tenancy has a document vault for PDFs and photos, checked by real file type and visible only to its two parties. API: `/api/notifications`, `/api/vendors`, `/api/documents`, `POST /api/agreements/{id}/documents`.
- **GST and TDS guidance** — owners record their PAN (and GSTIN, if registered) with checksum validation. The Tax section of Reports shows, per financial year, whether residential rent is GST-exempt, the GST on commercial rent, and when a tenant paying over ₹50,000 a month must deduct TDS under section 194-IB. It also exports balanced accounting vouchers as CSV. API: `GET`/`PUT /api/tax/profile`, `GET /api/tax/summary?fy=2026-27`, `GET /api/tax/accounting.csv`. Guidance only, not tax advice.

## Search and marketplace

- **Distance search** — search within 2–50 km of a Kerala place (41 cities and localities, `GET /api/places`) or of the browser's location, closest first, with the distance on each card. It uses PostGIS. Owners can pin a listing's exact location; without a pin it is placed at its locality's or city's centre.
- **Saved searches** — a signed-in user saves the current search and gets one email a day listing new matches (up to 10 saved searches). API: `GET`/`POST /api/saved-searches`, `PATCH /api/saved-searches/{id}` (`{"alerts":false}`), `DELETE /api/saved-searches/{id}`.
- **Verified owners** — an admin who has seen an owner's ID and proof of ownership marks them verified, with a note. Their listings show a **Verified owner** badge. API: `GET /api/admin/owners`, `POST`/`DELETE /api/admin/owners/{id}/verify`.

## Security and operations

- **Sessions** — short-lived access tokens with rotating refresh tokens and reuse detection (see *Demo listings and browser session* above). Only a SHA-256 of each refresh token is stored.
- **Rate limits** — nginx limits raw request rates per IP. The API adds limits nginx cannot apply:
  - 8 failed sign-ins per account per 15 minutes, from any number of addresses (successful sign-ins don't count, and the shared demo accounts are exempt while `DEMO_DATA` is on, so visitors cannot lock each other out);
  - 20 sign-ins per IP per 10 minutes, and 5 sign-ups per IP per hour;
  - 60 uploads and 20 enquiries per user per hour.

  Over the limit, the API returns `429` with `Retry-After`. Limits are kept in memory, so each API instance applies them separately. A wrong email takes as long to reject as a wrong password, so timing does not reveal which emails have accounts.
- **Audit log** — sign-ins, failed sign-ins, sign-outs, token reuse, rate limiting and every admin change (any non-GET request under `/api/admin`) are written to an append-only table: a database trigger rejects updates and deletes. Admins browse and filter it on the Admin page (`GET /api/admin/audit?kind=ALL|AUTH|PROBLEMS|ADMIN`).
- **Metrics** — `GET /actuator/health` (with liveness and readiness groups) is public. `GET /actuator/prometheus` serves HTTP, JVM and database-pool metrics plus RentMove's own: sign-ins by outcome, rate-limit rejections, refresh-token reuse, the email backlog and active listings. Prometheus scrapes it with basic auth, using `METRICS_TOKEN` as the password; without a token it answers only requests from the same machine. nginx does not proxy `/actuator`.

## Insights service (FastAPI)

`insights/` is a separate Python service for owner analytics: a nightly-rate suggestion from comparable listings, a monthly occupancy forecast, a listing-quality score, and a views-to-enquiries-to-bookings funnel. It reads the same PostgreSQL database read-only, verifies the JWTs this API issues, and is reached by the Angular app under `/insights`. Its seasonality figures are documented assumptions, not learned from RentMove data, and its backtest uses synthetic data only. Details and limits are in [insights/README.md](insights/README.md).

## API overview

Auth: `POST /api/auth/register`, `POST /api/auth/login`, `POST /api/auth/refresh` (refresh cookie), `POST /api/auth/logout`, `POST /api/account/sign-out-everywhere`

Listings: `GET /api/properties`, `GET /api/properties/{id}`, `POST /api/properties` (OWNER, accepts `imageUrls: []`), `GET /api/properties/mine` (OWNER), `PATCH /api/properties/{id}/status` (OWNER), `POST /api/properties/{id}/images` (OWNER), `DELETE /api/properties/{id}/images/{imageId}` (OWNER)

Rental search accepts `stayType=SHORT_TERM|LONG_TERM` and a paired `startDate` and `endDate` (`YYYY-MM-DD`, both inclusive). For distance search pass `near=<place>` or `lat` and `lng`, with `radiusKm` (1–100, default 10); results then include `distanceKm`. Listing writes accept optional `latitude` and `longitude` for a pin. Listing writes accept `stayType=UNSPECIFIED|SHORT_TERM|LONG_TERM|BOTH`, `availableFrom` and `availableUntil`.

Public search returns an array, now limited to 24 results by default. Use zero-based `page` and `size` (1–100) and inspect the `X-Has-More` response header to fetch subsequent pages. This is a change for clients that previously expected the complete catalogue in one response. Results can shift between pages as listings change.

For `stayType=LONG_TERM` without date filters, search returns residential long-stay listings with a known next open date as `nextAvailableDate`. It uses the owner's availability window and excludes dates covered by confirmed agreements, calendar blocks and unexpired holds, including short-stay checkout-day buffers. Listings without an availability start date or with no open day in their window are omitted. The date is indicative only: it does not reserve the property or guarantee availability for a whole tenancy.

Owner calendar: `GET /api/properties/{id}/calendar`, `POST /api/properties/{id}/calendar/blocks` (`startDate`, `endDate`), `POST /api/properties/{id}/calendar/holds` (`agreementId`, `hours`), `DELETE /api/properties/{id}/calendar/blocks/{blockId}`.

Owner editing: `GET /api/properties/mine/{id}`, `PUT /api/properties/{id}`. The PUT replaces the ordered `imageUrls` list; its first item is the cover.

Uploads: `POST /api/uploads/images` (OWNER, `multipart/form-data` field `file`), public file serving at `GET /api/uploads/files/{filename}`; append `-w480` before the extension, as `{id}-w480.jpg`, for a 480 px thumbnail, made on first request. Maximum 10 images per property, 8 MB per image; allowed types are JPG, PNG, WebP and GIF.

Enquiries: `POST /api/enquiries`, `GET /api/enquiries/received` (OWNER), `GET /api/enquiries/sent`

Conversation replies: `GET /api/enquiries/{id}/messages`, `POST /api/enquiries/{id}/messages` (`{"body":"..."}`); only the property owner and original enquirer can access a thread.

Agreements: `GET /api/agreements`, `GET /api/agreements/{id}`, `POST /api/agreements` (OWNER), `POST /api/agreements/{id}/send` (OWNER), `/accept`, `/decline`, `/terminate`, `/mandate`, `/mandate/revoke`, `/commission/settle` (OWNER)

`GET /api/agreements/{id}/draft.pdf` downloads the review-only terms summary for an agreement's owner or tenant. It does not create an executed document or activate the tenancy.

Executed documents: `POST /api/agreements/{id}/executed-document` (owner, multipart `file`, PDF up to 8 MB); `GET /api/agreements/{id}/executed-document` (metadata); `GET /api/agreements/{id}/executed-document/file` (participants only); `POST /api/agreements/{id}/executed-document/confirm` with `documentId` and `sha256`. Both confirmations of the latest version are required; a conflicting calendar causes activation and the final confirmation to roll back.

Direct stays: `POST /api/agreements/requests` (tenant), `POST /api/agreements/{id}/approve` and `/owner-decline` (listing owner). A request includes the dates, term type, explicit acceptance and the expected rent, deposit and owner conditions; the server rejects changed terms rather than silently accepting a different offer. Owner approval checks date conflicts again. Long-term requests must include an end date no later than 11 months after the start. These click-to-accept flows do not provide a legally verified signature or government registration.

Renewals (11-month fixed terms only): `GET /api/agreements/renewals`, `GET /api/agreements/renewals/agreement/{agreementId}`, `POST /api/agreements/renewals/request` (`agreementId`, optional `note`), `POST /api/agreements/renewals/{id}/approve`, `/decline` and `/cancel`. Requests open within 90 days of expiry; the counterparty decides, and approval creates a fresh pending agreement for the next 11 months after another availability check. The original agreement remains active until the new one completes the executed-document confirmation flow.

Short stays: `GET /api/short-stays/quote`, `POST /api/short-stays/holds`, `DELETE /api/short-stays/holds/{id}`, `POST /api/short-stays/simulated/holds/{id}/confirm`, `POST /api/short-stays/simulated/bookings/{id}/cancel`, `GET /api/short-stays/simulated/bookings`.

Razorpay test short stays: `POST /api/sandbox/razorpay/short-stays/orders` (`holdId`), `POST /api/sandbox/razorpay/short-stays/verify` (`holdId`, `orderId`, `paymentId`, `signature`), `GET /api/sandbox/razorpay/short-stays/bookings`. Test keys and a non-production profile are required; the endpoints return 503 otherwise.

Rent: `GET /api/invoices`, `POST /api/invoices/{id}/pay`, `POST /api/invoices/{id}/record-payment`

Utilities: `GET /api/bills`, `POST /api/bills` (OWNER), `POST /api/bills/{id}/pay`, `POST /api/bills/{id}/record-payment`, `POST /api/bills/{id}/void` (OWNER)

Payments: `GET /api/payments`, `POST /api/payments/auto-debit/run`

Premium & dashboards: `GET /api/subscription`, `POST /api/subscription/subscribe`, `POST /api/subscription/cancel`, `GET /api/dashboard/owner` (OWNER), `GET /api/dashboard/tenant`

## Configuration

| Env var | Default | Purpose |
|---|---|---|
| `COMMISSION_FREE_PERCENT` | `5` | long-term signing commission, free plan |
| `COMMISSION_PREMIUM_PERCENT` | `2` | long-term signing commission for Premium owners |
| `STAY_COMMISSION_FREE_PERCENT` | `10` | short-stay commission retained from owner payout, free plan |
| `STAY_COMMISSION_PREMIUM_PERCENT` | `7` | short-stay commission for Premium owners |
| `PREMIUM_PRICE` | `499` | monthly Premium price (INR) |
| `PREMIUM_DAYS` | `30` | Premium period length |
| `ESIGN_PROVIDER` | `sandbox` | eSign adapter. Only `sandbox` is bundled; it is not legally binding. |
| `ESIGN_OTP_TTL_MINUTES` | `10` | sandbox OTP lifetime |
| `ESIGN_MAX_OTP_ATTEMPTS` | `5` | wrong OTP attempts before the request fails |
| `ESIGN_SANDBOX_STAMP_DUTY` | `500` | demo e-stamp duty recorded, not purchased or remitted |
| `ESIGN_STAMP_STATE` | `Kerala` | state label on the demo e-stamp |
| `ESIGN_CONSENT_VERSION` | `ESIGN-CONSENT-2026-11` | consent text version stored with each signature |
| `JWT_SECRET` | dev-only value | change before deploying |
| `AUTH_ACCESS_MINUTES` | `15` | access-token lifetime |
| `AUTH_REFRESH_DAYS` | `30` | refresh-token lifetime |
| `AUTH_COOKIE_SECURE` | `false` | mark the refresh cookie `Secure`; required in `prod` |
| `RATE_LIMITS_ENABLED` | `true` | apply the API's sign-in, upload and enquiry limits |
| `FORWARD_HEADERS_STRATEGY` | `none` | `native` behind a trusted proxy, so rate limits and the audit log see the client's address |
| `METRICS_TOKEN` | empty | basic-auth password for `/actuator/prometheus`; empty allows local requests only |
| `PUBLIC_URL` | `http://localhost:4200` | site address used in email links |
| `RENT_REMINDERS_ENABLED` | `true` | run the daily rent reminder job |
| `RENT_REMINDERS_CRON` | `0 0 9 * * *` | when it runs (Spring cron, with seconds) |
| `RENT_REMINDERS_ZONE` | `Asia/Kolkata` | time zone for the schedule and for "today" |
| `RENT_REMINDERS_LEAD_DAYS` | `3` | how many days before the due date the "due soon" email can go (0 turns it off) |
| `RENT_REMINDERS_OVERDUE_EVERY_DAYS` | `7` | gap between overdue reminders |
| `RENT_REMINDERS_MAX_OVERDUE` | `3` | overdue reminders per invoice (0 turns them off) |
| `RENT_REMINDERS_SMS` | `false` | also queue SMS copies for tenants who opted in |
| `RENT_REMINDERS_WHATSAPP` | `false` | also queue WhatsApp copies for tenants who opted in |
| `UPLOAD_DIR` | `uploads` | directory for uploaded property photos when no bucket is set (served at `/api/uploads/files/**`) |
| `PHOTOS_BUCKET` | empty | S3 bucket for listing photos; empty keeps them in `UPLOAD_DIR`. The bucket stays private: the API serves photos at the same URLs |
| `PHOTOS_REGION` | `ap-south-1` | region of the photo bucket |
| `PHOTOS_S3_ENDPOINT` | empty | S3-compatible endpoint (MinIO, R2) instead of AWS |
| `PHOTOS_PREFIX` | `photos/` | key prefix inside the bucket |
| `DEMO_DATA` | `false` | seed the demo accounts, listings and rental history on startup |
| `RAZORPAY_KEY_ID` | empty | Razorpay **test** key ID (`rzp_test_...`) |
| `RAZORPAY_KEY_SECRET` | empty | corresponding test key secret; backend only |
| `APP_RAZORPAY_TEST_API_URL` | Razorpay API | test-only override, restricted to a loopback stub in the `test` profile |
| `APP_AGREEMENT_BUCKET` | empty | private S3-compatible bucket for executed agreements; upload disabled when unset |
| `APP_AGREEMENT_REGION` | `ap-south-1` | S3 bucket region |
| `APP_AGREEMENT_S3_ENDPOINT` | empty | optional S3-compatible endpoint; use HTTPS outside local testing |

## Important limitations

The `prod` profile refuses the known development JWT secret, secrets shorter than 32 bytes, enabled demo data, and a refresh cookie not marked `Secure`. Supply a randomly generated secret through a secret manager; this guard alone does not make a deployment secure.

- **Internal payments are mock; provider payments are gated.** Card/UPI "pay now", auto-debit, commission and subscriptions are mock ledger entries. The provider-backed checkout supports Razorpay test keys in lower environments and live keys only in `prod`, with signed webhooks, refunds, reconciliation and manual owner settlement. A real-money launch still requires merchant/marketplace approval, mandate APIs and independent security/financial review.
- **Provider payments are implemented but not live-validated.** A capture after the hold expires becomes `LATE_CAPTURE` and needs operator refund/reconciliation; an unknown provider outcome locks retries until reconciled. The refund policy, webhook signatures and dupe protection are implemented and tested against a loopback stub only — no live merchant account has been used.
- Mock payment writes now use durable idempotency keys, so concurrent bill/commission/subscription settlements create one ledger row. Provider checkout uses its own intent idempotency key and webhook event dedupe. Retries after an ambiguous provider outcome still require operator reconciliation.
- **Agreements are click-to-accept, and the bundled eSign is a sandbox.** The owner can upload an externally signed PDF and both parties confirm that exact version, or both parties can use the sandbox eSign panel. The sandbox is **not** an Aadhaar eSign, contains a **demo** e-stamp and is **not legally binding**. Do not describe the demo as legally stamped or digitally signed. The production path (licence with an eSign ASP, Kerala e-stamping before execution, provider audit trail, registration boundary for 11-month terms and legal review) is documented in [docs/ROADMAP.md](docs/ROADMAP.md#production-esign-and-estamp).
- Commission is charged once per signed agreement at the rate in force when the tenant accepts. Short-stay commission is retained from the owner payout at booking time; actual owner payouts are not transferred. GST and TDS figures are guidance; RentMove does not file returns or issue GST tax invoices.
- Uploaded property photos are public by design. They are checked by real file type (magic bytes) and decoded in full (JPEG, PNG, GIF; WebP structurally) and served as inert images (`nosniff`, a locked-down CSP, rate limit). Set `PHOTOS_BUCKET` to keep them in a private S3 bucket (see `docs/DEPLOY.md` section 3); they are resized and stripped of metadata but not malware-scanned. The platform stores no identity documents and must not until a privacy, security and regulatory review is done. Operations scripts (backup, restore test, health alerts, load test) are in `scripts/ops/`; see `docs/DEPLOY.md` sections 5-7.
- Executed PDF uploads are private and encrypted at rest when supported by the configured S3 provider, but are not malware-scanned. Bucket policy, TLS, least-privilege credentials, lifecycle/retention, monitoring and backup/restore must be independently configured and reviewed before storing real documents. An object upload can succeed while its database transaction fails, leaving an orphan requiring controlled cleanup. Replaced versions remain in the bucket for retention review. The local demo seeder uses synthetic data and bypasses the document gate solely to create historical demo records; it cannot run with the `prod` profile.
- **Long-term tenancies are advertising-only in the pilot.** Enquiries are the supported path. The agreement, eSign, renewal and invoicing code is retained for a later release but writes under `/api/agreements/**` are disabled in the `prod` profile; legal counsel, Kerala stamp duty/e-stamping and a licensed signing provider are still required.
- Deposit escrow (holding the money) is not implemented; deposits are a shared record between owner and tenant. The notification bell refreshes every minute rather than pushing live. Inspection and repair photos need a signed link, but anyone given a link can open it until it expires. SMS/WhatsApp reminders are built but need a Twilio account, DLT registration and WhatsApp templates before they send anything. See `docs/ROADMAP.md`. Admin moderation and email notifications are implemented (see below) but have had no legal or operational review.
