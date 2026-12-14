-- V25: maintenance requests on a tenancy.
--
-- Flow: OPEN (raised by either party) -> IN_PROGRESS (owner, optionally with vendor and visit date)
-- -> RESOLVED (owner, optionally with the cost and who bears it) -> CLOSED (the other party confirms).
-- The tenant may reopen a RESOLVED request (back to IN_PROGRESS, with a reason). Whoever raised it can
-- cancel it while it is OPEN. Every change and comment is kept in maintenance_updates.

CREATE TABLE maintenance_requests (
  id              BIGSERIAL PRIMARY KEY,
  agreement_id    BIGINT NOT NULL REFERENCES agreements(id),
  raised_by       BIGINT NOT NULL REFERENCES app_users(id),
  title           VARCHAR(120) NOT NULL,
  description     VARCHAR(2000) NOT NULL,
  category        VARCHAR(16) NOT NULL CHECK (category IN
                  ('PLUMBING','ELECTRICAL','LEAK_DAMP','APPLIANCE','CARPENTRY','PAINTING','PEST_CONTROL','SECURITY','OTHER')),
  priority        VARCHAR(8) NOT NULL CHECK (priority IN ('URGENT','HIGH','NORMAL','LOW')),
  status          VARCHAR(12) NOT NULL DEFAULT 'OPEN'
                  CHECK (status IN ('OPEN','IN_PROGRESS','RESOLVED','CLOSED','CANCELLED')),
  photos          VARCHAR(1000),           -- newline-separated /api/uploads/files/... URLs, at most 6
  vendor_name     VARCHAR(120),
  vendor_phone    VARCHAR(20),
  visit_on        DATE,
  cost            NUMERIC(12,2) CHECK (cost IS NULL OR cost >= 0),
  cost_borne_by   VARCHAR(8) CHECK (cost_borne_by IS NULL OR cost_borne_by IN ('OWNER','TENANT','SHARED')),
  started_at      TIMESTAMPTZ,
  resolved_at     TIMESTAMPTZ,
  closed_at       TIMESTAMPTZ,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (cost_borne_by IS NULL OR cost IS NOT NULL)
);
CREATE INDEX idx_maintenance_agreement ON maintenance_requests(agreement_id, status);

CREATE TABLE maintenance_updates (
  id           BIGSERIAL PRIMARY KEY,
  request_id   BIGINT NOT NULL REFERENCES maintenance_requests(id) ON DELETE CASCADE,
  author_id    BIGINT NOT NULL REFERENCES app_users(id),
  body         VARCHAR(1000),
  from_status  VARCHAR(12),
  to_status    VARCHAR(12),
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (body IS NOT NULL OR to_status IS NOT NULL)
);
CREATE INDEX idx_maintenance_updates_request ON maintenance_updates(request_id, id);
