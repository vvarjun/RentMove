-- V20: a flagged (hidden) listing must not take new enquiries, short-stay holds or agreements,
-- even if someone calls the API directly with its id. The API maps SQLSTATE RM001 to HTTP 409.
-- Only NEW rows are blocked: an existing held stay can still be paid for and confirmed, and
-- existing conversations and agreements continue, so no guest or tenant is stranded mid-flow.
CREATE OR REPLACE FUNCTION reject_if_property_flagged() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
  IF EXISTS (SELECT 1 FROM properties WHERE id = NEW.property_id AND moderation_status = 'FLAGGED') THEN
    RAISE EXCEPTION 'listing % is hidden by an administrator', NEW.property_id USING ERRCODE = 'RM001';
  END IF;
  RETURN NEW;
END $$;

CREATE TRIGGER block_enquiry_on_flagged BEFORE INSERT ON enquiries
  FOR EACH ROW EXECUTE FUNCTION reject_if_property_flagged();
CREATE TRIGGER block_stay_on_flagged BEFORE INSERT ON short_stay_bookings
  FOR EACH ROW EXECUTE FUNCTION reject_if_property_flagged();
CREATE TRIGGER block_agreement_on_flagged BEFORE INSERT ON agreements
  FOR EACH ROW EXECUTE FUNCTION reject_if_property_flagged();
