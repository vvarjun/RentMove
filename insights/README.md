# RentMove Insights (FastAPI)

A small analytics service that sits beside the Spring Boot API. It reads the marketplace
database (read-only) and answers three owner questions: *what should I charge*, *how full will I be*,
and *how good is my listing*. It also records page-view / enquiry / booking events for a simple funnel.

It does **not** replace the Spring API and never writes to application tables. Its only writes go to its own
`insights.events` table (created on startup).

## Endpoints (all under `/insights`)

| Method and path | Who | What |
|---|---|---|
| `GET /insights/health` | public | liveness and database check |
| `POST /insights/pricing/suggest` | OWNER/ADMIN | nightly rate, likely range and stay total from comparable listings |
| `GET /insights/properties/{id}/forecast?months=6` | owner of the listing / ADMIN | expected occupancy per month with a likely range |
| `GET /insights/properties/{id}/quality` | owner of the listing / ADMIN | 0-100 score and ranked fixes |
| `POST /insights/events` | anyone | record a browser-side `SEARCH` or `VIEW` event (enquiries and bookings are not accepted here) |
| `GET /insights/funnel?days=30` | OWNER (own listings) / ADMIN (all) | views, enquiries, bookings, conversion % (enquiries and bookings are counted from the database) |
| `GET /insights/agreements/{id}/document.pdf` | owner or tenant of the agreement / ADMIN | draft 11-month rent agreement as a PDF (see below) |

Interactive docs: `/insights/docs`. Tokens are the JWTs issued by the Spring API (HS256, issuer `rentmove`);
this service only verifies them. A listing that belongs to someone else returns 404, not 403.

## How the numbers are produced

* **Pricing** — weighted median of active short-stay listings in the same city (same locality and type
  weight 1.0, same city and type 0.6, same city other type 0.25), then multiplied by a seasonal and weekend factor
  for the requested dates. Confidence is `low` / `medium` / `high` by effective number of comparables.
* **Forecast** — a de-seasonalised occupancy level from the listing's last 180 days, shrunk toward the city's level
  (or a default if the city has fewer than 3 short-stay listings) so a new listing does not swing on a few days.
  Nights already confirmed are counted exactly; open nights use `level x seasonal index`.
* **Quality** — rules-based completeness score; weights are in `app/analytics/quality.py`.

### What is assumed, not learned

The seasonal and weekend factors (`app/analytics/seasonality.py`) are **hand-set assumptions** about Kerala tourism
(peak Dec-Jan, monsoon trough Jun-Aug). RentMove does not yet have a year of real bookings to estimate them from, and
API responses say so. The forecast shifts toward each listing's real history as bookings accumulate; the seasonal
shape stays an assumption until you replace it with one estimated from real data.

### Backtest (synthetic data only)

`python -m app.analytics.backtest` simulates 60 listings with a seasonal pattern that differs from the prior and compares
the forecast against a flat trailing-mean baseline (mean absolute error of monthly occupancy, lower is better). A recent run:

| | model | naive |
|---|---|---|
| established listings | 0.120 | 0.127 |
| new listings (30 days of history) | 0.125 | 0.151 |

This checks the *mechanics* (seasonality and shrinkage help, most for new listings). It says nothing about real-world
accuracy because the data is simulated. Do not quote it as a result on real data.

## Draft rent agreement

`app/agreement.py` builds a clause-based PDF (parties, premises, term, rent with amount in words, security deposit,
utilities, use, repairs, inspection, notice and termination, the owner's listing conditions, the tenant's recorded requests,
governing law, signature and witness blocks). Rules it enforces: long-term only, an end date, a term within 11 months (the same
rule as the Angular/Spring code), a positive rent, and Latin-1 text only (it refuses other scripts rather than altering them).
Personal addresses and ID numbers are not stored by RentMove, so the document leaves fill-in lines. Clauses that are RentMove's
standard starting terms are marked *(Default)*. It is a draft for review, not legal advice, and is not stamped or registered.
Disabled by default when `INSIGHTS_ENV=prod` (override with `AGREEMENT_GENERATION_ENABLED=true`).

## Notifier worker

`python -m app.notifier` delivers rows from `notification_outbox` (queued by database triggers, see Flyway V19). Modes: `NOTIFY_MODE=console`
(default, logs) or `smtp` (`SMTP_HOST`, `SMTP_PORT`, `SMTP_USER`, `SMTP_PASSWORD`, `MAIL_FROM`). Rows are claimed with `FOR UPDATE SKIP LOCKED`,
failures are recorded and retried up to 5 times, and header injection is refused. Delivery is at-least-once.

## Run locally

```bash
cd insights
python -m venv .venv && source .venv/bin/activate
pip install -r requirements-dev.txt

export JWT_SECRET=<same value the Spring API uses>      # required
export DATABASE_URL=postgresql://rentmove:rentmove_dev@localhost:5432/rentmove
uvicorn app.main:app_factory --factory --port 8000
```

Start the Spring API first (it creates the tables) with the same `JWT_SECRET`. The Angular dev server proxies
`/insights` to `localhost:8000` (override with `INSIGHTS_PROXY_TARGET`). With Docker: `JWT_SECRET=... docker compose up -d db insights`.

## Tests

```bash
python -m pytest -q                      # unit tests (analytics, auth); API tests run if fastapi+httpx are installed
TEST_DATABASE_URL=postgresql://postgres:postgres@localhost:5432/rentmove_test python -m pytest -q
```

The database test builds the real schema from the Flyway migrations and runs every query. It **drops the public schema**, so
it refuses to run unless the database name contains `test`. CI (`.github/workflows/ci.yml`) runs all of this against a Postgres service.

## Limitations

* The API itself does not rate-limit `POST /insights/events`; anonymous `VIEW`/`SEARCH` events can be spammed. The bundled nginx config limits it
  (10 requests/second per IP); keep a limit in front of the service in any other setup.
* Views are reported by browsers, so they are an estimate: they are counted once per visitor session, listing and day, but bots and cleared sessions still distort them. Enquiries and bookings are counted from the `enquiries` and `short_stay_bookings` tables and cannot be inflated by a browser.
* Search ranking happens in the Spring API using the SQL function `listing_quality_score`, not in this service; a parity test keeps it in step with the Python score.
* Pricing needs at least one comparable listing with a nightly rate in the same city; otherwise it returns 404 with a reason.
