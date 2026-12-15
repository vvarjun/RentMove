-- Photos uploaded for inspections and repair requests show the inside of someone's home, so they are not
-- served from the public photo URL. They are listed here and only served through short-lived signed links.
CREATE TABLE private_uploads (
  name        VARCHAR(64) PRIMARY KEY,
  uploaded_by BIGINT NOT NULL REFERENCES app_users(id),
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
