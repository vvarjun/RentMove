CREATE TABLE enquiry_messages (
  id BIGSERIAL PRIMARY KEY,
  enquiry_id BIGINT NOT NULL REFERENCES enquiries(id) ON DELETE CASCADE,
  sender_id BIGINT NOT NULL REFERENCES app_users(id),
  body VARCHAR(2000) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_enquiry_messages_thread ON enquiry_messages(enquiry_id, created_at, id);
