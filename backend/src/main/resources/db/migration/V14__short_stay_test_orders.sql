-- Razorpay test-mode orders are separate from simulated bookings and live payments.
CREATE TABLE short_stay_test_orders (
 id BIGSERIAL PRIMARY KEY,
 booking_id BIGINT NOT NULL UNIQUE REFERENCES short_stay_bookings(id),
 receipt VARCHAR(40) NOT NULL UNIQUE,
 amount_paise BIGINT NOT NULL CHECK (amount_paise >= 100),
 provider_order_id VARCHAR(100) UNIQUE,
 provider_payment_id VARCHAR(100) UNIQUE,
 state VARCHAR(24) NOT NULL CHECK (state IN ('CREATING','READY','UNKNOWN','CAPTURED','LATE_CAPTURE')),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
