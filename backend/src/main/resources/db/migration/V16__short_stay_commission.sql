-- Platform commission is retained from the owner's short-stay payout.
-- The guest always pays the quoted stay total; no fee is added on top.
ALTER TABLE short_stay_bookings
  ADD COLUMN commission_percent NUMERIC(5,2) NOT NULL DEFAULT 0,
  ADD COLUMN commission_amount NUMERIC(12,2) NOT NULL DEFAULT 0,
  ADD COLUMN owner_payout NUMERIC(12,2) NOT NULL DEFAULT 0,
  ADD COLUMN commission_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  ADD COLUMN payout_status VARCHAR(16) NOT NULL DEFAULT 'PENDING';

-- Existing bookings predate commission tracking; record them with a zero commission.
UPDATE short_stay_bookings
SET commission_percent = 0,
    commission_amount = 0,
    owner_payout = total
WHERE owner_payout = 0;

ALTER TABLE short_stay_bookings
  ADD CONSTRAINT short_stay_commission_non_negative CHECK (commission_amount >= 0 AND owner_payout >= 0),
  ADD CONSTRAINT short_stay_commission_status CHECK (commission_status IN ('PENDING','COLLECTED','REFUNDED')),
  ADD CONSTRAINT short_stay_payout_status CHECK (payout_status IN ('PENDING','PAID','WITHHELD'));
