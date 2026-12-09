-- Aadhaar-style eSign and e-stamp records.
-- The only implementation in this build is a clearly labelled SANDBOX. Live rows require a
-- licensed eSign ASP and a real e-stamp purchase, so they must never be written by the sandbox.
CREATE TABLE agreement_esign_requests (
 id BIGSERIAL PRIMARY KEY,
 agreement_id BIGINT NOT NULL REFERENCES agreements(id),
 provider VARCHAR(32) NOT NULL,
 mode VARCHAR(16) NOT NULL CHECK (mode IN ('SANDBOX','LIVE')),
 signer_role VARCHAR(16) NOT NULL CHECK (signer_role IN ('OWNER','TENANT')),
 signer_user_id BIGINT NOT NULL REFERENCES app_users(id),
 signer_name VARCHAR(160) NOT NULL,
 signer_email VARCHAR(254) NOT NULL,
 aadhaar_last4 CHAR(4) NOT NULL,
 consent_version VARCHAR(40) NOT NULL,
 consent_at TIMESTAMPTZ NOT NULL,
 otp_hash CHAR(64) NOT NULL,
 otp_expires_at TIMESTAMPTZ NOT NULL,
 otp_attempts INT NOT NULL DEFAULT 0,
 status VARCHAR(24) NOT NULL CHECK (status IN ('OTP_PENDING','SIGNED','EXPIRED','FAILED','CANCELLED')),
 signed_at TIMESTAMPTZ,
 signing_ip VARCHAR(64),
 user_agent VARCHAR(400),
 certificate_serial VARCHAR(80),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 UNIQUE (agreement_id, signer_role)
);

CREATE TABLE agreement_estamps (
 id BIGSERIAL PRIMARY KEY,
 agreement_id BIGINT NOT NULL UNIQUE REFERENCES agreements(id),
 provider VARCHAR(32) NOT NULL,
 mode VARCHAR(16) NOT NULL CHECK (mode IN ('SANDBOX','LIVE')),
 state VARCHAR(64) NOT NULL,
 stamp_duty_amount NUMERIC(12,2) NOT NULL CHECK (stamp_duty_amount >= 0),
 certificate_number VARCHAR(80) NOT NULL,
 issued_at TIMESTAMPTZ NOT NULL,
 status VARCHAR(16) NOT NULL CHECK (status IN ('ISSUED','DEMO','VOID')),
 certificate_ref VARCHAR(200)
);

CREATE TABLE agreement_esign_audit (
 id BIGSERIAL PRIMARY KEY,
 agreement_id BIGINT NOT NULL REFERENCES agreements(id),
 event VARCHAR(64) NOT NULL,
 actor_role VARCHAR(16),
 actor_email VARCHAR(254),
 detail VARCHAR(1000),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_esign_audit_agreement ON agreement_esign_audit(agreement_id, id);

ALTER TABLE agreements
 ADD COLUMN signature_mode VARCHAR(24) NOT NULL DEFAULT 'MANUAL_UPLOAD',
 ADD COLUMN verification_code VARCHAR(24) UNIQUE;

ALTER TABLE executed_agreement_documents
 ADD COLUMN source VARCHAR(16) NOT NULL DEFAULT 'OWNER_UPLOAD',
 ADD COLUMN esign_request_id BIGINT REFERENCES agreement_esign_requests(id);

ALTER TABLE agreements
 ADD CONSTRAINT agreement_signature_mode CHECK (signature_mode IN ('MANUAL_UPLOAD','ESIGN_SANDBOX','ESIGN_LIVE'));
