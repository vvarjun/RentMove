-- Simulated checkout only. These fields do not represent provider transactions.
ALTER TABLE short_stay_bookings ADD COLUMN confirmed_at TIMESTAMPTZ;
ALTER TABLE short_stay_bookings ADD COLUMN cancelled_at TIMESTAMPTZ;
ALTER TABLE short_stay_bookings ADD COLUMN cancelled_by BIGINT REFERENCES app_users(id);
ALTER TABLE short_stay_bookings ADD COLUMN simulated_refund_amount NUMERIC(16,2);
ALTER TABLE short_stay_bookings ADD CONSTRAINT simulated_refund_nonnegative CHECK (simulated_refund_amount IS NULL OR simulated_refund_amount >= 0);
