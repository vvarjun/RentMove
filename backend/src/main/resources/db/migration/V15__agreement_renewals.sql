CREATE TABLE agreement_renewals (
 id BIGSERIAL PRIMARY KEY,
 agreement_id BIGINT NOT NULL REFERENCES agreements(id),
 requested_by BIGINT NOT NULL REFERENCES app_users(id),
 status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
 note VARCHAR(2000),
 proposed_start DATE NOT NULL,
 proposed_end DATE NOT NULL,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 decided_at TIMESTAMPTZ,
 decided_by BIGINT REFERENCES app_users(id),
 new_agreement_id BIGINT REFERENCES agreements(id),
 CONSTRAINT agreement_renewals_status_check CHECK (status IN ('PENDING','APPROVED','DECLINED','CANCELLED')),
 CONSTRAINT agreement_renewals_dates_check CHECK (proposed_end > proposed_start)
);
CREATE INDEX idx_agreement_renewals_agreement ON agreement_renewals(agreement_id, status);
