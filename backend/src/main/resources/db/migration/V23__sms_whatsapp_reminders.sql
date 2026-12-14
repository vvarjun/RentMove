-- V23: SMS and WhatsApp rent reminders.
-- Users can add an Indian mobile number and opt in to SMS and/or WhatsApp reminders. Nothing is sent
-- to a phone without that opt-in; the time of consent is kept. The notifier delivers phone messages
-- from the same outbox as email, using the `channel` column.

ALTER TABLE app_users
  ADD COLUMN phone VARCHAR(16) CHECK (phone IS NULL OR phone ~ '^\+91[6-9][0-9]{9}$'),
  ADD COLUMN sms_reminders BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN whatsapp_reminders BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN messaging_consent_at TIMESTAMPTZ,
  ADD CONSTRAINT app_users_messaging_needs_phone
    CHECK (phone IS NOT NULL OR (NOT sms_reminders AND NOT whatsapp_reminders));

ALTER TABLE notification_outbox
  ADD COLUMN channel VARCHAR(10) NOT NULL DEFAULT 'EMAIL' CHECK (channel IN ('EMAIL','SMS','WHATSAPP')),
  ADD COLUMN recipient_phone VARCHAR(16),
  -- Template variables for providers that need pre-approved templates (WhatsApp, DLT-registered SMS).
  ADD COLUMN params JSONB,
  ALTER COLUMN recipient_email DROP NOT NULL,
  ADD CONSTRAINT notification_outbox_recipient
    CHECK ((channel = 'EMAIL' AND recipient_email IS NOT NULL) OR (channel <> 'EMAIL' AND recipient_phone IS NOT NULL));
