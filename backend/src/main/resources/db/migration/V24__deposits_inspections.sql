-- V24: security deposit ledger and move-in / move-out inspections.
--
-- Deposit flow (one account per agreement):
--   AWAITING -> HELD (owner records receipt) -> SETTLEMENT_PROPOSED (owner lists deductions after the
--   tenancy ends) -> tenant ACCEPTED or DISPUTED (owner may revise and propose again) -> SETTLED (owner
--   records the refund, which may be zero). Money movements are also written to `payments` (type DEPOSIT)
--   so they appear in both parties' payment history.

CREATE TABLE deposit_accounts (
  agreement_id      BIGINT PRIMARY KEY REFERENCES agreements(id),
  agreed_amount     NUMERIC(14,2) NOT NULL CHECK (agreed_amount >= 0),
  received_amount   NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (received_amount >= 0),
  received_on       DATE,
  status            VARCHAR(20) NOT NULL DEFAULT 'AWAITING'
                    CHECK (status IN ('AWAITING','HELD','SETTLEMENT_PROPOSED','ACCEPTED','DISPUTED','SETTLED')),
  proposed_at       TIMESTAMPTZ,
  proposed_refund   NUMERIC(14,2) CHECK (proposed_refund IS NULL OR proposed_refund >= 0),
  tenant_note       VARCHAR(1000),
  tenant_responded_at TIMESTAMPTZ,
  refunded_amount   NUMERIC(14,2) CHECK (refunded_amount IS NULL OR refunded_amount >= 0),
  refunded_on       DATE,
  refund_method     VARCHAR(24),
  refund_reference  VARCHAR(120),
  created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (received_amount <= agreed_amount OR agreed_amount = 0),
  CHECK (status <> 'SETTLED' OR refunded_amount IS NOT NULL)
);

-- ----------------------------------------------------------------- inspections
CREATE TABLE inspections (
  id             BIGSERIAL PRIMARY KEY,
  agreement_id   BIGINT NOT NULL REFERENCES agreements(id),
  kind           VARCHAR(10) NOT NULL CHECK (kind IN ('MOVE_IN','MOVE_OUT')),
  inspected_on   DATE NOT NULL,
  status         VARCHAR(12) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','SUBMITTED','ACKNOWLEDGED','DISPUTED')),
  created_by     BIGINT NOT NULL REFERENCES app_users(id),
  meter_readings VARCHAR(500),
  general_notes  VARCHAR(2000),
  submitted_at   TIMESTAMPTZ,
  response_comment VARCHAR(1000),
  responded_by   BIGINT REFERENCES app_users(id),
  responded_at   TIMESTAMPTZ,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (agreement_id, kind)
);

CREATE TABLE inspection_items (
  id            BIGSERIAL PRIMARY KEY,
  inspection_id BIGINT NOT NULL REFERENCES inspections(id) ON DELETE CASCADE,
  sort_order    INT NOT NULL,
  area          VARCHAR(60) NOT NULL,
  item          VARCHAR(80) NOT NULL,
  condition     VARCHAR(16) NOT NULL DEFAULT 'GOOD'
                CHECK (condition IN ('GOOD','FAIR','DAMAGED','MISSING','NOT_APPLICABLE')),
  notes         VARCHAR(1000),
  -- Up to 6 photo URLs (/api/uploads/files/<name>), one per line.
  photos        VARCHAR(1000)
);
CREATE INDEX idx_inspection_items ON inspection_items(inspection_id, sort_order);

-- --------------------------------------------------------------- deductions
CREATE TABLE deposit_deductions (
  id            BIGSERIAL PRIMARY KEY,
  agreement_id  BIGINT NOT NULL REFERENCES deposit_accounts(agreement_id),
  category      VARCHAR(16) NOT NULL CHECK (category IN ('UNPAID_RENT','UNPAID_BILLS','DAMAGE','CLEANING','OTHER')),
  description   VARCHAR(300) NOT NULL,
  amount        NUMERIC(14,2) NOT NULL CHECK (amount > 0),
  -- The move-out item that shows the damage, when there is one.
  inspection_item_id BIGINT REFERENCES inspection_items(id) ON DELETE SET NULL,
  -- Set for deductions added from an unpaid invoice or bill, so they are not added twice.
  source_key    VARCHAR(40) UNIQUE,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_deposit_deductions ON deposit_deductions(agreement_id);
