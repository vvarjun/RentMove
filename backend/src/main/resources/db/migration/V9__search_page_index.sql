-- Support ordered browsing without sorting the entire active catalogue.
CREATE INDEX idx_properties_active_created_id ON properties (created_at DESC, id DESC)
 WHERE status = 'ACTIVE';
