-- Existing monthly rents must never be interpreted as nightly prices.
ALTER TABLE properties ADD COLUMN nightly_rate NUMERIC(14,2)
 CHECK (nightly_rate IS NULL OR nightly_rate > 0);
