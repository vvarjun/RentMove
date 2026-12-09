CREATE TABLE executed_agreement_documents (
 id BIGSERIAL PRIMARY KEY,
 agreement_id BIGINT NOT NULL REFERENCES agreements(id),
 object_key VARCHAR(200) NOT NULL UNIQUE,
 sha256 CHAR(64) NOT NULL,
 uploaded_by BIGINT NOT NULL REFERENCES app_users(id),
 uploaded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 owner_confirmed_at TIMESTAMPTZ,
 tenant_confirmed_at TIMESTAMPTZ
);
CREATE INDEX idx_executed_agreement_latest ON executed_agreement_documents(agreement_id, id DESC);
