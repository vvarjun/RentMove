# Payment regression (local stub only)

## Browser regression against the running demo

The Angular UI check needs Playwright installed (`npm i -D playwright` in a scratch directory, or reuse an existing install):

```sh
NODE_PATH=/path/to/node_modules BASE=http://localhost:4200 node scripts/ui_check.js
```

It exercises search, login, quote, Razorpay test checkout, dashboards, Premium analytics, eSign verification and long-term search. It creates one HELD booking and a test order; clean them afterwards:

```sh
docker exec rentmove-db-1 psql -U rentmove -d rentmove -c \
  "delete from short_stay_test_orders where booking_id in (select id from short_stay_bookings where status='HELD'); delete from short_stay_bookings where status='HELD'; delete from payment_intents where state='READY' and mode='TEST';"
```

These scripts exercise the provider-backed payment core against a **local fake provider**, not Razorpay. They are a regression aid, not evidence that a live merchant account works.

## Setup

1. Start PostgreSQL and copy the demo database to an isolated database (the scripts create bookings, refunds and an ADMIN user):

```sh
docker exec rentmove-db-1 psql -U rentmove -d postgres -c "drop database if exists rentmove_paytest;" -c "create database rentmove_paytest;"
docker exec rentmove-db-1 pg_dump -U rentmove rentmove | docker exec -i rentmove-db-1 psql -U rentmove -d rentmove_paytest
```

2. Start the fake provider and the API in `test` profile on port 8083:

```sh
python3 scripts/fake_razorpay.py &
cd backend && SPRING_PROFILES_ACTIVE=test SERVER_PORT=8083 \
  DB_URL='jdbc:postgresql://localhost:5432/rentmove_paytest' \
  RAZORPAY_KEY_ID='rzp_test_fake123' RAZORPAY_KEY_SECRET='fake_test_secret_1234567890' \
  RAZORPAY_WEBHOOK_SECRET='fake_webhook_secret_1234567890' \
  RAZORPAY_API_URL='http://127.0.0.1:9099/v1' mvn -q spring-boot:run
```

`RAZORPAY_API_URL` is restricted to a loopback stub in the `test` profile. Never point a production profile at a fake provider.

3. Run the checks (reset the isolated database between runs so date windows are free):

```sh
BASE=http://localhost:8083 python3 scripts/test-live-payments.py
BASE=http://localhost:8083 python3 scripts/test-live-payments-2.py
```

## What they cover

- Mode config; order idempotency; checkout signature and captured-payment validation; repeat verify
- Signed webhook settlement before browser verification; replay deduplication; `payment.failed`
- Full and 50% refunds with provider idempotency keys; owner cancellation
- Rent-invoice checkout and ledger linkage; invalid signatures rejected
- Operator reconciliation of an ambiguous intent; manual owner payout
- Ten concurrent bill payments producing exactly one ledger row

Before a live pilot, repeat the critical paths against Razorpay's test/live merchant account and validate webhook delivery, event ordering and refund settlement with finance/legal review.
