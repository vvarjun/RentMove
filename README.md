# RentMove — Rental operations for Kerala

Kerala-first rental platform for **short and long-term homes**. Owners list properties and run tenancies end to end; tenants get a clear agreement, rent invoices, utility bills and a payment trail in one place.

The app is a working MVP, not a production-ready commercial platform. Most payment flows are simulated ledger entries. An optional Razorpay test-mode checkout is available for rent invoices; e-signing and real collection are not implemented.

## What is implemented

**Marketplace**
- Spring Boot REST API with PostgreSQL, Flyway, Bean Validation, JWT auth and roles (`USER`, `OWNER`, `ADMIN`)
- Public listing search, property details, owner listing management, authenticated enquiries
- Rental search by short/long stay and an inclusive requested date range. Owners specify the stay type and one availability window when creating or editing a listing.
- Private enquiry conversations: owners and tenants can exchange messages about terms before the owner prepares an agreement. Use Refresh to check for replies; live notifications are not implemented.
- Multi-photo listings: owners upload up to 10 JPG/PNG/WebP/GIF photos per property (8 MB each); the first photo is the cover, and the detail page shows a thumbnail gallery
- Angular 19 standalone UI for browse, login, owner dashboard and listing creation with drag-free photo upload

**Rental operations**
- **Agreements / contracts** — owner creates a draft against a rental listing, sends it, tenant accepts or declines. States: `DRAFT → PENDING_TENANT → ACTIVE → TERMINATED/CANCELLED`. An active agreement locks the property to one tenancy.
- **Rent invoices** — monthly invoices generated from the agreement start date, anchored to the owner's billing day. Final partial periods are pro-rated by days.
- **Payments** — tenant "pay now" (UPI/card/net-banking, simulated) or owner "record payment" (cash/bank transfer). Partial rent payments supported. Every payment is written to a ledger.
- **Auto-debit** — tenant sets up a mock UPI AutoPay / eNACH / card mandate per agreement, can revoke it, and can run due auto-debits. Items over a mandate limit are skipped and reported.
- **Utility bills** — separate water/electricity/internet/maintenance bill module tied to the active agreement. Owner raises, voids or records an offline payment; tenant pays.
- **Commission** — one-time platform commission on each signed agreement, configurable (default **5% free / 2% Premium**). Owner settles it in the app (mock).
- **Premium subscription** — owner subscribes (default ₹499 / 30 days, mock) to unlock the full per-property outlook and the reduced commission rate.
- **Dashboards** — owner portfolio totals (rent roll, collected this month, outstanding/overdue rent, utility dues, deposits held, commission due) plus per-property outlook for Premium. Tenant home shows active rentals, next rent due, outstanding rent and bills.
- **Payment history** — role-aware ledger showing incoming and outgoing entries for owners, and outgoings for tenants.

## Run

1. Install Java 21+, Maven 3.9+, Node 20+ / npm, Docker.
2. `docker compose up -d db`
3. `cd backend && mvn spring-boot:run` (API on `http://localhost:8080`, Swagger at `/swagger-ui.html`)
4. `cd frontend && npm install && npm start` (UI on `http://localhost:4200`)

If port 8080 is already busy, run the API on another port with
`mvn spring-boot:run -Dspring-boot.run.arguments=--server.port=8081`, then start the UI with
`API_PROXY_TARGET=http://localhost:8081 npm start`. The dev proxy reads `API_PROXY_TARGET` and defaults to `http://localhost:8080`.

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

Demo photos use `picsum.photos` URLs, so an internet connection is needed to display them. Uploaded photos are stored locally under `uploads/` by default.

### Owner listing and photo editing

On the owner dashboard, choose **Edit listing & photos** to update a listing (including closed listings), upload or remove photos, and choose the cover. Changes take effect when saved. Removing a photo from a listing does not delete the underlying uploaded file.

For date-filtered search, owners must specify both availability dates. Existing listings default to an unspecified stay type and no dates until their owner edits them. Date search only returns rentals whose owner-provided window covers the entire requested range and does not overlap a confirmed agreement, owner block or unexpired hold. **Start and end dates are both inclusive**, preserving existing agreements and billing: a new stay can start the day after the previous end date. A blank agreement end date blocks indefinitely. Results are indicative until an agreement is confirmed.

On the owner dashboard, open **Calendar** for a property to see confirmed agreements, block or unblock dates, or place a 1–168 hour hold on the dates of a draft/pending agreement with an end date. Drafts and invitations alone do not reserve dates. A hold expires automatically and is released when its agreement is accepted, declined or closed. Confirmation rechecks conflicts under a per-property database lock; a PostgreSQL exclusion constraint additionally prevents overlapping confirmed agreements. Owners can currently set one broad availability window plus individual blocks, rather than recurring or multiple availability windows. Holds require manual creation and have no notifications or automated payment expiry workflow.

### Razorpay test checkout for rent

Create Razorpay **test-mode** API keys in the Razorpay dashboard; never commit them. Start the backend with `RAZORPAY_KEY_ID=rzp_test_...` and `RAZORPAY_KEY_SECRET=...` in its environment. Log in as a tenant with an outstanding invoice and choose **Razorpay test checkout** on Rent. Razorpay Checkout loads from Razorpay, so internet access is required. Use Razorpay's current test-payment instructions. The server creates the INR order for the invoice balance and verifies the checkout signature and the captured payment's order, currency and amount before writing a test ledger entry. Only test keys are accepted.

For local development, put `RAZORPAY_KEY_ID` and `RAZORPAY_KEY_SECRET` in the ignored `backend/.env` file, and start from the `backend` directory with `mvn spring-boot:run -Dspring-boot.run.profiles=local`. The local profile imports that file; the older `application-local-secrets.yml` file is no longer loaded. Do not share either file. The `prod` profile reads environment variables, which should be supplied by a deployment secret manager. **The current checkout still rejects live keys in every profile**; the production profile does not make this integration production-ready.

These keys identify RentMove's Razorpay merchant account, not each tenant. Automatically paying individual property owners would require a separate provider-supported marketplace onboarding and settlement integration; it is not implemented.

Without test credentials, checkout returns 503; the separately labelled mock payment remains available. Utility bills, subscriptions, commission and auto-debit remain simulations. This integration does not transfer money to owners and is not production-ready: webhooks, reconciliation/recovery for interrupted checkout, refunds, settlement and other operational controls are still needed. If an invoice changes while checkout is open, verification can fail after capture and requires manual test reconciliation; do not retry blindly.


### Smoke test

With the API running and `curl` + `jq` installed, exercise the whole flow (register → listing → agreement → invoices → payments → utility bill → auto-debit → commission → Premium → dashboards):

```bash
BASE=http://localhost:8080 ./scripts/smoke-flow.sh
```

For overlap, hold, block, search and concurrent-confirmation checks, run `BASE=http://localhost:8080 python3 scripts/test-calendar.py`. It creates labelled test accounts and records and does not delete existing data.

### Try the full flow
1. Register an **OWNER**, add a `RENT` property.
2. Register a **USER** (tenant) with a second email.
3. As the owner: **Agreements → create draft → send**.
4. As the tenant: **My rentals → accept**. Rent invoices are generated and commission becomes due.
5. As the tenant: enable auto-debit, pay an invoice and a utility bill (mock).
6. As the owner: create a utility bill, record a cash payment, settle commission, open **Premium** and subscribe.
7. Compare the owner dashboard before/after Premium: the per-property outlook unlocks.

## API overview

Auth: `POST /api/auth/register`, `POST /api/auth/login`

Listings: `GET /api/properties`, `GET /api/properties/{id}`, `POST /api/properties` (OWNER, accepts `imageUrls: []`), `GET /api/properties/mine` (OWNER), `PATCH /api/properties/{id}/status` (OWNER), `POST /api/properties/{id}/images` (OWNER), `DELETE /api/properties/{id}/images/{imageId}` (OWNER)

Rental search accepts `stayType=SHORT_TERM|LONG_TERM` and a paired `startDate` and `endDate` (`YYYY-MM-DD`, both inclusive). Listing writes accept `stayType=UNSPECIFIED|SHORT_TERM|LONG_TERM|BOTH`, `availableFrom` and `availableUntil`.

Owner calendar: `GET /api/properties/{id}/calendar`, `POST /api/properties/{id}/calendar/blocks` (`startDate`, `endDate`), `POST /api/properties/{id}/calendar/holds` (`agreementId`, `hours`), `DELETE /api/properties/{id}/calendar/blocks/{blockId}`.

Owner editing: `GET /api/properties/mine/{id}`, `PUT /api/properties/{id}`. The PUT replaces the ordered `imageUrls` list; its first item is the cover.

Uploads: `POST /api/uploads/images` (OWNER, `multipart/form-data` field `file`), public file serving at `GET /api/uploads/files/{filename}`. Maximum 10 images per property, 8 MB per image; allowed types are JPG, PNG, WebP and GIF.

Enquiries: `POST /api/enquiries`, `GET /api/enquiries/received` (OWNER), `GET /api/enquiries/sent`

Conversation replies: `GET /api/enquiries/{id}/messages`, `POST /api/enquiries/{id}/messages` (`{"body":"..."}`); only the property owner and original enquirer can access a thread.

Agreements: `GET /api/agreements`, `GET /api/agreements/{id}`, `POST /api/agreements` (OWNER), `POST /api/agreements/{id}/send` (OWNER), `/accept`, `/decline`, `/terminate`, `/mandate`, `/mandate/revoke`, `/commission/settle` (OWNER)

Rent: `GET /api/invoices`, `POST /api/invoices/{id}/pay`, `POST /api/invoices/{id}/record-payment`

Utilities: `GET /api/bills`, `POST /api/bills` (OWNER), `POST /api/bills/{id}/pay`, `POST /api/bills/{id}/record-payment`, `POST /api/bills/{id}/void` (OWNER)

Payments: `GET /api/payments`, `POST /api/payments/auto-debit/run`

Premium & dashboards: `GET /api/subscription`, `POST /api/subscription/subscribe`, `POST /api/subscription/cancel`, `GET /api/dashboard/owner` (OWNER), `GET /api/dashboard/tenant`

## Configuration

| Env var | Default | Purpose |
|---|---|---|
| `COMMISSION_FREE_PERCENT` | `5` | commission on a signed agreement, free plan |
| `COMMISSION_PREMIUM_PERCENT` | `2` | commission for Premium owners |
| `PREMIUM_PRICE` | `499` | monthly Premium price (INR) |
| `PREMIUM_DAYS` | `30` | Premium period length |
| `JWT_SECRET` | dev-only value | change before deploying |
| `UPLOAD_DIR` | `uploads` | directory for uploaded property photos (served at `/api/uploads/files/**`) |
| `DEMO_DATA` | `false` | seed the demo accounts, listings and rental history on startup |
| `RAZORPAY_KEY_ID` | empty | Razorpay **test** key ID (`rzp_test_...`) |
| `RAZORPAY_KEY_SECRET` | empty | corresponding test key secret; backend only |

## Important limitations

- **No real money moves.** Card/UPI "pay now", auto-debit and commission/subscription settlement are mock ledger entries. A production build must integrate an RBI-compliant payment aggregator (e.g. Razorpay) with webhook signature verification, eNACH/UPI AutoPay mandate APIs, reconciliation, refunds and settlement reporting.
- **Agreements are click-to-accept, not legally binding e-signatures.** Integrate Aadhaar eSign / a compliant e-sign provider and generate versioned PDFs before claiming legal enforceability.
- Commission is charged once per signed agreement at the rate in force when the tenant accepts. Renewals, GST/TDS and invoice compliance are not implemented.
- Uploaded property photos are stored on the local filesystem and served without authentication. For production, use object storage (S3 or similar) with image resizing, malware scanning and access controls. Avoid storing real identity documents until privacy, security and regulatory review.
- `ADMIN` moderation, reminders/notifications, deposit escrow and move-in/out inspections are not implemented. See `docs/ROADMAP.md`.
