CREATE EXTENSION IF NOT EXISTS btree_gist;
DROP INDEX uq_agreements_active_property;
ALTER TABLE agreements ADD CONSTRAINT agreements_no_active_overlap
  EXCLUDE USING gist (property_id WITH =, daterange(start_date, end_date, '[]') WITH &&)
  WHERE (status = 'ACTIVE');

CREATE TABLE calendar_blocks (
 id BIGSERIAL PRIMARY KEY,
 property_id BIGINT NOT NULL REFERENCES properties(id),
 agreement_id BIGINT REFERENCES agreements(id),
 kind VARCHAR(10) NOT NULL CHECK (kind IN ('BLOCK','HOLD')),
 start_date DATE NOT NULL,
 end_date DATE NOT NULL CHECK (end_date >= start_date),
 expires_at TIMESTAMPTZ,
 cancelled_at TIMESTAMPTZ,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CHECK ((kind = 'BLOCK' AND expires_at IS NULL AND agreement_id IS NULL) OR (kind = 'HOLD' AND expires_at IS NOT NULL AND agreement_id IS NOT NULL))
);
CREATE INDEX idx_calendar_blocks_property ON calendar_blocks(property_id, start_date, end_date);
