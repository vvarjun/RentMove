-- Live payment core: provider intents, signed webhook events, refunds and manual owner payouts.
-- Demo/test checkout tables (sandbox_orders, short_stay_test_orders) are deliberately separate.
CREATE TABLE payment_intents (
  id BIGSERIAL PRIMARY KEY,
  kind VARCHAR(20) NOT NULL CHECK (kind IN ('RENT_INVOICE','SHORT_STAY')),
  reference_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL REFERENCES app_users(id),
  attempt_no INT NOT NULL DEFAULT 1,
  amount_paise BIGINT NOT NULL CHECK (amount_paise >= 100),
  currency VARCHAR(3) NOT NULL DEFAULT 'INR',
  receipt VARCHAR(100) NOT NULL UNIQUE,
  idempotency_key VARCHAR(120) NOT NULL UNIQUE,
  provider_order_id VARCHAR(120) UNIQUE,
  provider_payment_id VARCHAR(120),
  mode VARCHAR(8) NOT NULL CHECK (mode IN ('TEST','LIVE')),
  state VARCHAR(24) NOT NULL CHECK (state IN
    ('CREATING','UNKNOWN','READY','CAPTURED','LATE_CAPTURE','FAILED','REFUNDED','PARTIALLY_REFUNDED')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (kind, reference_id, attempt_no)
);
CREATE INDEX idx_payment_intents_order ON payment_intents(provider_order_id);
CREATE INDEX idx_payment_intents_payment ON payment_intents(provider_payment_id);
CREATE INDEX idx_payment_intents_state ON payment_intents(state, updated_at);

-- A provider event is recorded before it is processed, so replays and out-of-order
-- deliveries cannot apply the same transition twice. event_key is derived from the
-- event type, payment/refund id and status (Razorpay webhook bodies have no event id).
CREATE TABLE payment_webhook_events (
  event_key VARCHAR(200) PRIMARY KEY,
  event_type VARCHAR(80) NOT NULL,
  order_id VARCHAR(120),
  payment_id VARCHAR(120),
  payload JSONB NOT NULL,
  status VARCHAR(20) NOT NULL CHECK (status IN ('RECEIVED','PROCESSED','IGNORED','FAILED')),
  error TEXT,
  received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  processed_at TIMESTAMPTZ
);

CREATE TABLE payment_refunds (
  id BIGSERIAL PRIMARY KEY,
  intent_id BIGINT NOT NULL REFERENCES payment_intents(id),
  payment_id VARCHAR(120) NOT NULL,
  idempotency_key VARCHAR(120) NOT NULL UNIQUE,
  refund_id VARCHAR(120) UNIQUE,
  amount_paise BIGINT NOT NULL CHECK (amount_paise >= 100),
  reason VARCHAR(200) NOT NULL,
  kind VARCHAR(16) NOT NULL CHECK (kind IN ('FULL','PARTIAL')),
  status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING','PROCESSED','FAILED')),
  requested_by BIGINT NOT NULL REFERENCES app_users(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  processed_at TIMESTAMPTZ
);

CREATE TABLE owner_payouts (
  id BIGSERIAL PRIMARY KEY,
  owner_id BIGINT NOT NULL REFERENCES app_users(id),
  booking_id BIGINT NOT NULL UNIQUE REFERENCES short_stay_bookings(id),
  gross NUMERIC(14,2) NOT NULL,
  commission NUMERIC(14,2) NOT NULL,
  net NUMERIC(14,2) NOT NULL CHECK (net >= 0),
  reference VARCHAR(120) NOT NULL,
  recorded_by BIGINT NOT NULL REFERENCES app_users(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  paid_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Link ledger entries to provider records and protect against duplicate settlement.
ALTER TABLE payments
  ADD COLUMN provider_order_id VARCHAR(120),
  ADD COLUMN provider_payment_id VARCHAR(120),
  ADD COLUMN intent_id BIGINT REFERENCES payment_intents(id),
  ADD COLUMN idempotency_key VARCHAR(120) UNIQUE;
CREATE UNIQUE INDEX uq_payments_bill ON payments(bill_id) WHERE payment_type='BILL' AND status='SUCCESS';
CREATE UNIQUE INDEX uq_payments_commission ON payments(agreement_id) WHERE payment_type='COMMISSION' AND status='SUCCESS';
CREATE UNIQUE INDEX uq_payments_subscription ON payments(subscription_id) WHERE payment_type='SUBSCRIPTION' AND status='SUCCESS';
