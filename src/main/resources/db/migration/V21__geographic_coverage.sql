ALTER TABLE locality_metadata ADD COLUMN geographic_region varchar(16)
    CHECK (geographic_region IN ('WEST_BANK','GAZA_STRIP','PALESTINE_1948'));

ALTER TABLE locality_metadata DROP CONSTRAINT locality_metadata_locality_type_check;
ALTER TABLE locality_metadata ADD CONSTRAINT locality_metadata_locality_type_check
    CHECK (locality_type IN ('CITY','TOWN','VILLAGE','HAMLET','CAMP','OTHER'));

-- Historical districts are deliberately excluded. Some straddle different
-- modern geographies, and a shared district name proves neither identity nor region.
CREATE FUNCTION qaryati_geographic_region(governorate text, declared_region text, locality_id bigint)
RETURNS text LANGUAGE sql STABLE PARALLEL SAFE SET search_path FROM CURRENT AS $$
    SELECT COALESCE(declared_region, CASE
        WHEN qaryati_region_key(governorate) IN ('jenin','tubas','tulkarm','nablus','qalqilya',
             'salfit','ramallah','jericho','jerusalem','bethlehem','hebron') THEN 'WEST_BANK'
        WHEN qaryati_region_key(governorate) IN ('gaza','north gaza','deir al-balah','khan yunis','rafah',
             'شمال غزه','دير البلح','خان يونس','رفح') THEN 'GAZA_STRIP'
        -- The curated Iqrit identity carries a documented stable Wikidata ID.
        WHEN EXISTS (SELECT 1 FROM locality_external_ids e
                     WHERE e.village_id = locality_id AND e.provider = 'WIKIDATA'
                           AND e.external_id = 'Q2915678') THEN 'PALESTINE_1948'
    END)
$$;
