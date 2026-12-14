-- Live Aadhaar eSign through Digio (hosted signing: Digio emails each party a signing link).
-- Kept separate from agreement_esign_requests, which is shaped for the sandbox OTP flow
-- (it requires an Aadhaar last-4 and an OTP hash that Digio never gives us).
CREATE TABLE agreement_digio_requests (
 id BIGSERIAL PRIMARY KEY,
 agreement_id BIGINT NOT NULL REFERENCES agreements(id),
 digio_document_id VARCHAR(64) UNIQUE,
 callback_id VARCHAR(80) NOT NULL UNIQUE,
 mode VARCHAR(16) NOT NULL CHECK (mode IN ('SANDBOX','LIVE')),
 status VARCHAR(16) NOT NULL CHECK (status IN ('REQUESTED','SIGNED','FAILED','REJECTED','CANCELLED')),
 requested_by BIGINT NOT NULL REFERENCES app_users(id),
 consent_version VARCHAR(40) NOT NULL,
 consent_at TIMESTAMPTZ NOT NULL,
 draft_sha256 CHAR(64) NOT NULL,
 signed_at TIMESTAMPTZ,
 signed_object_key VARCHAR(200),
 signed_sha256 CHAR(64),
 error_detail VARCHAR(400),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- Only one open signing request per agreement at a time.
CREATE UNIQUE INDEX uq_digio_open_request ON agreement_digio_requests(agreement_id) WHERE status = 'REQUESTED';
CREATE INDEX idx_digio_requests_agreement ON agreement_digio_requests(agreement_id, id);

-- Digio delivers webhooks at least once; this makes handling idempotent.
CREATE TABLE digio_webhook_events (
 event_id VARCHAR(80) PRIMARY KEY,
 event VARCHAR(40) NOT NULL,
 document_id VARCHAR(64),
 received_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
