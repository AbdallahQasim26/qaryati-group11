
-- Add initial villages

INSERT INTO villages (name_ar, name_en, governorate)
SELECT v.name_ar, v.name_en, v.governorate
FROM (VALUES
    ('سبسطية', 'Sebastia', 'Nablus'),
    ('بتير', 'Battir', 'Bethlehem'),
    ('بيت فوريك', 'Beit Furik', 'Nablus'),
    ('برقين', 'Burqin', 'Jenin'),
    ('دير استيا', 'Deir Istiya', 'Salfit')
) AS v(name_ar, name_en, governorate)
WHERE NOT EXISTS (
    SELECT 1
    FROM villages existing
    WHERE existing.name_ar = v.name_ar
      AND existing.governorate = v.governorate
);
