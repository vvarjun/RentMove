-- Late fees and notice periods are agreement terms: set when the owner drafts the agreement, shown to the
-- tenant before they accept, and printed in the agreement PDF.
ALTER TABLE agreements
  ADD COLUMN late_fee_type       VARCHAR(10)   NOT NULL DEFAULT 'NONE' CHECK (late_fee_type IN ('NONE','FLAT','PERCENT')),
  ADD COLUMN late_fee_value      NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (late_fee_value >= 0),
  ADD COLUMN late_fee_grace_days INT           NOT NULL DEFAULT 5 CHECK (late_fee_grace_days BETWEEN 0 AND 30),
  ADD COLUMN notice_days         INT           NOT NULL DEFAULT 30 CHECK (notice_days BETWEEN 0 AND 90),
  ADD COLUMN notice_given_at     TIMESTAMPTZ,
  ADD COLUMN notice_given_by     BIGINT REFERENCES app_users(id),
  ADD COLUMN notice_reason       VARCHAR(500),
  ADD COLUMN move_out_date       DATE,
  -- The end date before notice moved it earlier, so a withdrawn notice can restore it.
  ADD COLUMN original_end_date   DATE;

-- A late fee is added to the invoice once, after the grace period; amount includes it.
ALTER TABLE rent_invoices
  ADD COLUMN late_fee            NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (late_fee >= 0),
  ADD COLUMN late_fee_applied_on DATE;
