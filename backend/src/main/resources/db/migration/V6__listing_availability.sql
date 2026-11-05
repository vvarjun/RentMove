ALTER TABLE properties ADD COLUMN stay_type VARCHAR(20) NOT NULL DEFAULT 'UNSPECIFIED'
  CHECK (stay_type IN ('UNSPECIFIED','SHORT_TERM','LONG_TERM','BOTH'));
ALTER TABLE properties ADD COLUMN available_from DATE;
ALTER TABLE properties ADD COLUMN available_until DATE;
ALTER TABLE properties ADD CONSTRAINT chk_property_availability CHECK (available_until IS NULL OR available_from IS NULL OR available_until >= available_from);
