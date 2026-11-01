-- Keep V1-V6 unchanged. villages.latitude/longitude and their range checks already exist (V1).
-- Provenance is stored outside villages because edit_requests.base_hash is md5(to_jsonb(villages row)):
-- a new villages column would make every pending UPDATE proposal look stale.
-- The cited coordinates are stored with the citation, so a citation only applies while the
-- published coordinates still match it. A later approved edit can never inherit this source.
CREATE TABLE village_location_sources (
    village_id BIGINT PRIMARY KEY REFERENCES villages(id) ON DELETE CASCADE,
    latitude NUMERIC(9,6) NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude NUMERIC(9,6) NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    source_id BIGINT NOT NULL REFERENCES sources(id),
    retrieved_on DATE NOT NULL,
    verification_note TEXT
);

-- Values are the OpenStreetMap place nodes below, rounded to the six decimals of NUMERIC(9,6).
-- OpenStreetMap data (c) OpenStreetMap contributors, ODbL: https://www.openstreetmap.org/copyright
INSERT INTO sources (title, publisher, url)
VALUES
    ('OpenStreetMap node 432172454 (version 6)', 'OpenStreetMap contributors', 'https://www.openstreetmap.org/node/432172454'),
    ('OpenStreetMap node 431635457 (version 8)', 'OpenStreetMap contributors', 'https://www.openstreetmap.org/node/431635457'),
    ('OpenStreetMap node 332778921 (version 12)', 'OpenStreetMap contributors', 'https://www.openstreetmap.org/node/332778921'),
    ('OpenStreetMap node 332784993 (version 8)', 'OpenStreetMap contributors', 'https://www.openstreetmap.org/node/332784993'),
    ('OpenStreetMap node 333122688 (version 7)', 'OpenStreetMap contributors', 'https://www.openstreetmap.org/node/333122688')
ON CONFLICT (url) DO NOTHING;

-- Only fills unknown locations of the original seed records. Renamed, moved or manually
-- located villages are left exactly as they are.
WITH verified (name_ar, name_en, governorate, latitude, longitude, url, note) AS (
    VALUES
    ('سبسطية', 'Sebastia', 'Nablus', 32.275813, 35.195212, 'https://www.openstreetmap.org/node/432172454',
     'Linked to Wikidata Q2918480. Wikidata gives 32.266667, 35.183333, rounded to the arc-minute: 1.51 km apart.'),
    ('بتير', 'Battir', 'Bethlehem', 31.725431, 35.135404, 'https://www.openstreetmap.org/node/431635457',
     'Linked to Wikidata Q2915285; its coordinates are 0.14 km apart.'),
    ('بيت فوريك', 'Beit Furik', 'Nablus', 32.179144, 35.334947, 'https://www.openstreetmap.org/node/332778921',
     'Linked to Wikidata Q246369; its coordinates are 0.28 km apart.'),
    ('برقين', 'Burqin', 'Jenin', 32.456136, 35.260663, 'https://www.openstreetmap.org/node/332784993',
     'Linked to Wikidata Q286871; its coordinates are 0.07 km apart.'),
    ('دير استيا', 'Deir Istiya', 'Salfit', 32.129125, 35.140875, 'https://www.openstreetmap.org/node/333122688',
     'Linked to Wikidata Q5252508; its coordinates are 0.18 km apart. The node name:en is Deir Istiya; its Arabic name is spelled differently (دير إسيتا).')
), located AS (
    UPDATE villages v
    SET latitude = d.latitude, longitude = d.longitude
    FROM verified d
    WHERE v.name_ar = d.name_ar AND v.name_en = d.name_en AND v.governorate = d.governorate
      AND v.latitude IS NULL AND v.longitude IS NULL
    RETURNING v.id, d.latitude, d.longitude, d.url, d.note
)
INSERT INTO village_location_sources (village_id, latitude, longitude, source_id, retrieved_on, verification_note)
SELECT l.id, l.latitude, l.longitude, s.id, DATE '2026-11-01', l.note
FROM located l
JOIN sources s ON s.url = l.url;
