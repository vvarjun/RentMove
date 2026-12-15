-- In-app notifications: a copy of each email RentMove queues for a registered user, shown under the bell.
CREATE TABLE notifications (
  id          BIGSERIAL PRIMARY KEY,
  user_id     BIGINT NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
  kind        VARCHAR(40) NOT NULL,
  title       VARCHAR(200) NOT NULL,
  body        VARCHAR(400),
  link        VARCHAR(200),
  dedupe_key  VARCHAR(120) NOT NULL UNIQUE,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  read_at     TIMESTAMPTZ
);
CREATE INDEX idx_notifications_user ON notifications(user_id, id DESC);
CREATE INDEX idx_notifications_unread ON notifications(user_id) WHERE read_at IS NULL;

-- An owner's own list of trusted tradespeople, offered when assigning a repair.
CREATE TABLE vendors (
  id          BIGSERIAL PRIMARY KEY,
  owner_id    BIGINT NOT NULL REFERENCES app_users(id),
  name        VARCHAR(120) NOT NULL,
  trade       VARCHAR(16) NOT NULL CHECK (trade IN
              ('PLUMBING','ELECTRICAL','LEAK_DAMP','APPLIANCE','CARPENTRY','PAINTING','PEST_CONTROL','SECURITY','OTHER')),
  phone       VARCHAR(20) NOT NULL,
  area        VARCHAR(120),
  notes       VARCHAR(500),
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (owner_id, phone)
);

-- Private documents shared between the two parties to an agreement (ID proof, police verification, receipts).
-- Files live in the private agreement store; only the parties can download them, through the API.
CREATE TABLE agreement_documents (
  id            BIGSERIAL PRIMARY KEY,
  agreement_id  BIGINT NOT NULL REFERENCES agreements(id),
  uploaded_by   BIGINT NOT NULL REFERENCES app_users(id),
  kind          VARCHAR(24) NOT NULL CHECK (kind IN
                ('ID_PROOF','POLICE_VERIFICATION','RENT_RECEIPT','UTILITY_BILL','NOC','INSURANCE','OTHER')),
  title         VARCHAR(120) NOT NULL,
  storage_key   VARCHAR(200) NOT NULL UNIQUE,
  content_type  VARCHAR(40) NOT NULL,
  size_bytes    INT NOT NULL CHECK (size_bytes > 0),
  sha256        CHAR(64) NOT NULL,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at    TIMESTAMPTZ
);
CREATE INDEX idx_agreement_documents ON agreement_documents(agreement_id) WHERE deleted_at IS NULL;
