-- V19: admin moderation, listing-quality ranking, and an email notification outbox.

-- ---------------------------------------------------------------- moderation
-- Listings are published immediately (APPROVED) and an admin can FLAG one to hide it from
-- search and the public detail page. Existing listings stay visible.
ALTER TABLE properties
  ADD COLUMN moderation_status VARCHAR(10) NOT NULL DEFAULT 'APPROVED'
    CHECK (moderation_status IN ('APPROVED','FLAGGED')),
  ADD COLUMN moderation_reason VARCHAR(500),
  ADD COLUMN moderated_at TIMESTAMPTZ,
  ADD COLUMN moderated_by BIGINT REFERENCES app_users(id);
CREATE INDEX idx_properties_flagged ON properties(id) WHERE moderation_status = 'FLAGGED';

-- ------------------------------------------------------------ quality ranking
-- Completeness score 0-100 used to order search results. It MUST stay in step with
-- insights/app/analytics/quality.py (weights: photos 30, description 25, title 10, locality 10,
-- area 5, availability 10, stay type 5, nightly rate 5); a parity test in the insights suite checks it.
CREATE OR REPLACE FUNCTION listing_quality_score(pid BIGINT) RETURNS INT
LANGUAGE sql STABLE AS $$
  SELECT
    (CASE WHEN t.photos <= 0 THEN 0 WHEN t.photos = 1 THEN 10 WHEN t.photos < 5 THEN 20 ELSE 30 END)
  + (CASE WHEN t.desc_len < 80 THEN 5 WHEN t.desc_len < 200 THEN 15 WHEN t.desc_len < 400 THEN 20 ELSE 25 END)
  + (CASE WHEN t.title_len BETWEEN 15 AND 80 THEN 10 ELSE 4 END)
  + (CASE WHEN t.loc_len > 0 THEN 10 ELSE 0 END)
  + (CASE WHEN t.area_sqft IS NOT NULL AND t.area_sqft > 0 THEN 5 ELSE 0 END)
  + (CASE WHEN t.available_from IS NOT NULL AND t.available_until IS NOT NULL THEN 10 ELSE 0 END)
  + (CASE WHEN t.stay_type <> 'UNSPECIFIED' THEN 5 ELSE 0 END)
  + (CASE WHEN t.stay_type NOT IN ('SHORT_TERM','BOTH') OR COALESCE(t.nightly_rate, 0) > 0 THEN 5 ELSE 0 END)
  FROM (
    SELECT (SELECT count(*) FROM property_images i WHERE i.property_id = p.id) AS photos,
           length(regexp_replace(COALESCE(p.description, ''), '^\s+|\s+$', '', 'g')) AS desc_len,
           length(regexp_replace(COALESCE(p.title, ''), '^\s+|\s+$', '', 'g')) AS title_len,
           length(regexp_replace(COALESCE(p.locality, ''), '^\s+|\s+$', '', 'g')) AS loc_len,
           p.area_sqft, p.available_from, p.available_until, p.stay_type, p.nightly_rate
    FROM properties p WHERE p.id = pid
  ) t
$$;

-- ----------------------------------------------------------- notification outbox
-- Rows are written by the triggers below and delivered by the insights notifier worker.
CREATE TABLE notification_outbox (
  id BIGSERIAL PRIMARY KEY,
  kind VARCHAR(40) NOT NULL,
  recipient_email VARCHAR(200) NOT NULL,
  subject VARCHAR(200) NOT NULL,
  body TEXT NOT NULL,
  dedupe_key VARCHAR(120) NOT NULL UNIQUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  sent_at TIMESTAMPTZ,
  attempts INT NOT NULL DEFAULT 0,
  last_error VARCHAR(500)
);
CREATE INDEX idx_notification_outbox_pending ON notification_outbox(id) WHERE sent_at IS NULL;

-- A notification problem must never break the enquiry, booking or moderation action that caused it,
-- so every trigger body swallows its own errors and logs a warning instead.
CREATE OR REPLACE FUNCTION queue_notification(p_kind TEXT, p_to TEXT, p_subject TEXT, p_body TEXT, p_key TEXT)
RETURNS VOID LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO notification_outbox(kind, recipient_email, subject, body, dedupe_key)
  VALUES (left(p_kind, 40), left(p_to, 200), left(p_subject, 200), p_body, left(p_key, 120))
  ON CONFLICT (dedupe_key) DO NOTHING;
EXCEPTION WHEN OTHERS THEN
  RAISE WARNING 'queue_notification failed for %: %', p_key, SQLERRM;
END $$;

CREATE OR REPLACE FUNCTION trg_notify_enquiry() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE o RECORD;
BEGIN
  SELECT u.email AS owner_email, p.title AS title, s.name AS sender_name INTO o
  FROM properties p JOIN app_users u ON u.id = p.owner_id JOIN app_users s ON s.id = NEW.sender_id
  WHERE p.id = NEW.property_id;
  IF FOUND THEN
    PERFORM queue_notification('ENQUIRY_RECEIVED', o.owner_email, 'New enquiry on ' || o.title,
      'Hello,' || E'\n\n' || o.sender_name || ' sent you an enquiry about "' || o.title || '":' || E'\n\n'
      || left(NEW.message, 500) || E'\n\n' || 'Reply from the Messages page in RentMove.',
      'ENQUIRY:' || NEW.id);
  END IF;
  RETURN NEW;
EXCEPTION WHEN OTHERS THEN
  RAISE WARNING 'trg_notify_enquiry failed: %', SQLERRM;
  RETURN NEW;
END $$;
CREATE TRIGGER notify_enquiry AFTER INSERT ON enquiries FOR EACH ROW EXECUTE FUNCTION trg_notify_enquiry();

CREATE OR REPLACE FUNCTION trg_notify_booking() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE b RECORD; kind TEXT; verb TEXT;
BEGIN
  IF NEW.status = 'CONFIRMED' AND OLD.status IS DISTINCT FROM 'CONFIRMED' THEN
    kind := 'BOOKING_CONFIRMED'; verb := 'confirmed';
  ELSIF NEW.status = 'CANCELLED' AND OLD.status = 'CONFIRMED' THEN
    kind := 'BOOKING_CANCELLED'; verb := 'cancelled';
  ELSE
    RETURN NEW;
  END IF;
  SELECT p.title AS title, g.name AS guest_name, g.email AS guest_email, o.email AS owner_email INTO b
  FROM properties p JOIN app_users g ON g.id = NEW.guest_id JOIN app_users o ON o.id = NEW.owner_id
  WHERE p.id = NEW.property_id;
  IF FOUND THEN
    PERFORM queue_notification(kind, b.guest_email, 'Your stay is ' || verb || ': ' || b.title,
      'Hello ' || b.guest_name || ',' || E'\n\n' || 'Your stay at "' || b.title || '" (check-in '
      || to_char(NEW.check_in, 'DD Mon YYYY') || ', check-out ' || to_char(NEW.check_out, 'DD Mon YYYY')
      || ') is ' || verb || '. Stay total: Rs. ' || NEW.total || '.' || E'\n\n'
      || 'Booking reference ' || NEW.id || '.', kind || ':' || NEW.id || ':GUEST');
    PERFORM queue_notification(kind, b.owner_email, 'Booking ' || verb || ': ' || b.title,
      'Hello,' || E'\n\n' || 'The stay by ' || b.guest_name || ' at "' || b.title || '" ('
      || to_char(NEW.check_in, 'DD Mon YYYY') || ' to ' || to_char(NEW.check_out, 'DD Mon YYYY')
      || ') is ' || verb || '. Stay total: Rs. ' || NEW.total || '.' || E'\n\n'
      || 'Booking reference ' || NEW.id || '.', kind || ':' || NEW.id || ':OWNER');
  END IF;
  RETURN NEW;
EXCEPTION WHEN OTHERS THEN
  RAISE WARNING 'trg_notify_booking failed: %', SQLERRM;
  RETURN NEW;
END $$;
CREATE TRIGGER notify_booking AFTER UPDATE OF status ON short_stay_bookings
  FOR EACH ROW EXECUTE FUNCTION trg_notify_booking();

CREATE OR REPLACE FUNCTION trg_notify_moderation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE o RECORD;
BEGIN
  IF NEW.moderation_status IS NOT DISTINCT FROM OLD.moderation_status THEN
    RETURN NEW;
  END IF;
  SELECT email INTO o FROM app_users WHERE id = NEW.owner_id;
  IF NOT FOUND THEN
    RETURN NEW;
  END IF;
  IF NEW.moderation_status = 'FLAGGED' THEN
    PERFORM queue_notification('LISTING_FLAGGED', o.email, 'Your listing was hidden: ' || NEW.title,
      'Hello,' || E'\n\n' || 'An administrator hid your listing "' || NEW.title || '" from search.' || E'\n\n'
      || 'Reason: ' || COALESCE(NEW.moderation_reason, 'not given') || E'\n\n'
      || 'Update the listing and contact support to have it reviewed.',
      'LISTING_FLAGGED:' || NEW.id || ':' || extract(epoch FROM COALESCE(NEW.moderated_at, now()))::BIGINT);
  ELSE
    PERFORM queue_notification('LISTING_RESTORED', o.email, 'Your listing is visible again: ' || NEW.title,
      'Hello,' || E'\n\n' || 'Your listing "' || NEW.title || '" was approved and is visible in search again.',
      'LISTING_RESTORED:' || NEW.id || ':' || extract(epoch FROM COALESCE(NEW.moderated_at, now()))::BIGINT);
  END IF;
  RETURN NEW;
EXCEPTION WHEN OTHERS THEN
  RAISE WARNING 'trg_notify_moderation failed: %', SQLERRM;
  RETURN NEW;
END $$;
CREATE TRIGGER notify_moderation AFTER UPDATE OF moderation_status ON properties
  FOR EACH ROW EXECUTE FUNCTION trg_notify_moderation();
