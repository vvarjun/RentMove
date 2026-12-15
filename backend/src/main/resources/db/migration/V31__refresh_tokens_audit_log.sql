-- Refresh tokens: the browser holds the raw value in an HttpOnly cookie; only its SHA-256 is stored.
-- Each sign-in starts a family. Using a token marks it used and issues the next one in the same family;
-- presenting a used token again (outside a short grace period) revokes the whole family.
CREATE TABLE refresh_tokens (
  id          BIGSERIAL PRIMARY KEY,
  user_id     BIGINT NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
  token_hash  CHAR(64) NOT NULL UNIQUE,
  family      UUID NOT NULL,
  provider    VARCHAR(16) NOT NULL,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  expires_at  TIMESTAMPTZ NOT NULL,
  used_at     TIMESTAMPTZ,
  revoked_at  TIMESTAMPTZ
);
CREATE INDEX idx_refresh_tokens_family ON refresh_tokens(family);
CREATE INDEX idx_refresh_tokens_user ON refresh_tokens(user_id);

-- Security-relevant events: sign-ins, failed sign-ins, token reuse, rate limiting and every admin change.
-- actor_id is not a foreign key so events outlive the account they describe.
CREATE TABLE audit_events (
  id          BIGSERIAL PRIMARY KEY,
  at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  actor_id    BIGINT,
  actor_email VARCHAR(255),
  action      VARCHAR(60) NOT NULL,
  target_type VARCHAR(40),
  target_id   VARCHAR(64),
  ip          VARCHAR(45),
  detail      VARCHAR(500)
);
CREATE INDEX idx_audit_events_at ON audit_events(at DESC);
CREATE INDEX idx_audit_events_action ON audit_events(action, id DESC);

-- The log is append-only: the application cannot edit or remove entries.
CREATE FUNCTION audit_events_append_only() RETURNS trigger AS $$
BEGIN
  RAISE EXCEPTION 'audit_events is append-only';
END $$ LANGUAGE plpgsql;
CREATE TRIGGER audit_events_no_change BEFORE UPDATE OR DELETE ON audit_events
  FOR EACH ROW EXECUTE FUNCTION audit_events_append_only();
