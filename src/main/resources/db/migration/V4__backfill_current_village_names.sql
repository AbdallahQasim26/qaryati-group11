-- Use the names already saved in V1/V2. No invented historical names.
INSERT INTO village_names (village_id, name, language_code, name_kind)
SELECT id, name_ar, 'ar', 'CURRENT'
FROM villages
ON CONFLICT (village_id, name, language_code, name_kind) DO NOTHING;

INSERT INTO village_names (village_id, name, language_code, name_kind)
SELECT id, name_en, 'en', 'TRANSLITERATION'
FROM villages
WHERE name_en IS NOT NULL AND BTRIM(name_en) <> ''
ON CONFLICT (village_id, name, language_code, name_kind) DO NOTHING;
