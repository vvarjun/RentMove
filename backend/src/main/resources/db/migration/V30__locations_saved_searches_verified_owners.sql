CREATE EXTENSION IF NOT EXISTS postgis;

-- Approximate centres of Kerala cities and well-known localities. A listing without a pinned location is placed at
-- its locality (or else its city), so "within 5 km of Kakkanad" works without a maps provider.
CREATE TABLE kerala_places (
  name      VARCHAR(80) PRIMARY KEY,
  district  VARCHAR(40) NOT NULL,
  latitude  DOUBLE PRECISION NOT NULL CHECK (latitude BETWEEN 8 AND 13),
  longitude DOUBLE PRECISION NOT NULL CHECK (longitude BETWEEN 74 AND 78)
);
INSERT INTO kerala_places(name, district, latitude, longitude) VALUES
 ('Thiruvananthapuram','Thiruvananthapuram',8.5241,76.9366), ('Kazhakkoottam','Thiruvananthapuram',8.5686,76.8731),
 ('Technopark','Thiruvananthapuram',8.5581,76.8816), ('Kovalam','Thiruvananthapuram',8.4004,76.9787),
 ('Varkala','Thiruvananthapuram',8.7379,76.7163), ('Kollam','Kollam',8.8932,76.6141),
 ('Pathanamthitta','Pathanamthitta',9.2648,76.7870), ('Alappuzha','Alappuzha',9.4981,76.3388),
 ('Punnamada','Alappuzha',9.5130,76.3500), ('Kumarakom','Kottayam',9.6175,76.4301),
 ('Kottayam','Kottayam',9.5916,76.5222), ('Changanassery','Kottayam',9.4442,76.5413),
 ('Idukki','Idukki',9.8497,76.9690), ('Munnar','Idukki',10.0889,77.0595),
 ('Chithirapuram','Idukki',10.0389,77.0428), ('Thekkady','Idukki',9.6031,77.1615),
 ('Kochi','Ernakulam',9.9312,76.2673), ('Ernakulam','Ernakulam',9.9816,76.2999),
 ('Marine Drive','Ernakulam',9.9770,76.2773), ('Fort Kochi','Ernakulam',9.9658,76.2421),
 ('Mattancherry','Ernakulam',9.9578,76.2597), ('Kakkanad','Ernakulam',10.0159,76.3419),
 ('Infopark','Ernakulam',10.0102,76.3620), ('Edappally','Ernakulam',10.0261,76.3125),
 ('Vyttila','Ernakulam',9.9674,76.3182), ('Panampilly Nagar','Ernakulam',9.9583,76.2960),
 ('Kaloor','Ernakulam',9.9971,76.2995), ('Palarivattom','Ernakulam',10.0047,76.3075),
 ('Aluva','Ernakulam',10.1004,76.3570), ('Angamaly','Ernakulam',10.1960,76.3860),
 ('Thripunithura','Ernakulam',9.9439,76.3489), ('Perumbavoor','Ernakulam',10.1155,76.4770),
 ('Muvattupuzha','Ernakulam',9.9894,76.5790), ('Thrissur','Thrissur',10.5276,76.2144),
 ('Guruvayur','Thrissur',10.5946,76.0369), ('Palakkad','Palakkad',10.7867,76.6548),
 ('Malappuram','Malappuram',11.0510,76.0711), ('Kozhikode','Kozhikode',11.2588,75.7804),
 ('Kalpetta','Wayanad',11.6085,76.0834), ('Kannur','Kannur',11.8745,75.3704),
 ('Kasaragod','Kasaragod',12.4996,74.9869);

ALTER TABLE properties
  ADD COLUMN latitude        DOUBLE PRECISION CHECK (latitude IS NULL OR latitude BETWEEN -90 AND 90),
  ADD COLUMN longitude       DOUBLE PRECISION CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180),
  -- true when the owner placed the pin; otherwise the point is the locality's or city's centre
  ADD COLUMN location_pinned BOOLEAN NOT NULL DEFAULT false,
  ADD COLUMN location        geography(Point, 4326);
CREATE INDEX idx_properties_location ON properties USING GIST (location);

CREATE FUNCTION place_property() RETURNS trigger AS $$
DECLARE lat DOUBLE PRECISION; lng DOUBLE PRECISION;
BEGIN
  IF NOT NEW.location_pinned OR NEW.latitude IS NULL OR NEW.longitude IS NULL THEN
    NEW.location_pinned := false;
    SELECT k.latitude, k.longitude INTO lat, lng FROM kerala_places k WHERE lower(k.name) = lower(trim(NEW.locality));
    IF NOT FOUND THEN
      SELECT k.latitude, k.longitude INTO lat, lng FROM kerala_places k WHERE lower(k.name) = lower(trim(NEW.city));
    END IF;
    NEW.latitude := lat; NEW.longitude := lng;
  END IF;
  NEW.location := CASE WHEN NEW.latitude IS NULL OR NEW.longitude IS NULL THEN NULL
                       ELSE ST_SetSRID(ST_MakePoint(NEW.longitude, NEW.latitude), 4326)::geography END;
  RETURN NEW;
END $$ LANGUAGE plpgsql;
CREATE TRIGGER properties_place BEFORE INSERT OR UPDATE OF city, locality, latitude, longitude, location_pinned ON properties
  FOR EACH ROW EXECUTE FUNCTION place_property();
UPDATE properties SET location_pinned = false;  -- runs the trigger for existing listings

-- Owners an admin has checked (ID and ownership papers seen). Shown as a badge on their listings.
ALTER TABLE app_users
  ADD COLUMN verified_at       TIMESTAMPTZ,
  ADD COLUMN verified_by       BIGINT REFERENCES app_users(id),
  ADD COLUMN verification_note VARCHAR(300);

-- Searches a signed-in user saved; with alerts on, new matching listings are emailed once a day.
CREATE TABLE saved_searches (
  id              BIGSERIAL PRIMARY KEY,
  user_id         BIGINT NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
  name            VARCHAR(120) NOT NULL,
  criteria        JSONB NOT NULL,
  alerts          BOOLEAN NOT NULL DEFAULT true,
  last_alerted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_saved_searches_user ON saved_searches(user_id);
