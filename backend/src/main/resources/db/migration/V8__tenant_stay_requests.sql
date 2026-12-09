ALTER TABLE properties ADD COLUMN security_deposit NUMERIC(14,2) CHECK (security_deposit >= 0);
ALTER TABLE properties ADD COLUMN rental_conditions VARCHAR(2000);
ALTER TABLE agreements DROP CONSTRAINT agreements_status_check;
ALTER TABLE agreements ADD CONSTRAINT agreements_status_check
 CHECK (status IN ('DRAFT','PENDING_TENANT','PENDING_OWNER','ACTIVE','TERMINATED','CANCELLED'));
ALTER TABLE agreements ADD COLUMN owner_terms_snapshot VARCHAR(2000);
ALTER TABLE agreements ADD COLUMN tenant_requests VARCHAR(2000);
ALTER TABLE agreements ADD COLUMN tenant_terms_accepted_at TIMESTAMPTZ;
