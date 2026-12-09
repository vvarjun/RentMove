-- Internal reservation foundation; no payment or confirmation is implied by a hold.
CREATE TABLE short_stay_bookings (
 id BIGSERIAL PRIMARY KEY,
 property_id BIGINT NOT NULL REFERENCES properties(id),
 owner_id BIGINT NOT NULL REFERENCES app_users(id),
 guest_id BIGINT NOT NULL REFERENCES app_users(id),
 request_key UUID NOT NULL,
 check_in DATE NOT NULL,
 check_out DATE NOT NULL CHECK (check_out > check_in),
 nightly_rate NUMERIC(14,2) NOT NULL CHECK (nightly_rate > 0),
 total NUMERIC(16,2) NOT NULL CHECK (total > 0),
 status VARCHAR(24) NOT NULL CHECK (status IN ('HELD','CONFIRMED','CANCELLED')),
 hold_expires_at TIMESTAMPTZ NOT NULL,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 UNIQUE (guest_id, request_key),
 CHECK (owner_id <> guest_id)
);
CREATE INDEX idx_short_stay_property_dates ON short_stay_bookings(property_id,check_in,check_out);
