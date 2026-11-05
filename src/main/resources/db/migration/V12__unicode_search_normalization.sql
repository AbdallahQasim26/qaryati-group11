-- Additive search behavior only. No stored locality, fact, request or baseline changes.
-- Names remain non-unique; normalization is for discovery, never identity merging.
CREATE OR REPLACE FUNCTION qaryati_search_normalize(value TEXT) RETURNS TEXT
LANGUAGE SQL IMMUTABLE PARALLEL SAFE AS $$
 -- ASCII has no compatibility forms or Arabic/format marks. Avoid doing that
 -- work for English names, without weakening the same Unicode output contract.
 SELECT CASE WHEN octet_length(value)=length(value)
   THEN lower(btrim(regexp_replace(value, '[[:space:]]+', ' ', 'g')))
   ELSE btrim(regexp_replace(
     regexp_replace(translate(lower(normalize(coalesce(value,''), NFKC)), 'أإآٱىة', 'اااايه'),
       '[ـًٌٍَُِّْٰ​‌‍‎‏﻿]+', '', 'g'), '[[:space:]]+', ' ', 'g')) END
$$;

-- An immutable index expression changed: rebuild its existing indexes so old
-- keys cannot omit matches. No speculative indexes or unique-name constraints.
REINDEX INDEX idx_search_normalized_ar;
REINDEX INDEX idx_search_normalized_en;
REINDEX INDEX idx_search_normalized_alias;

-- Arabic and English administrative labels identify filters, not locality IDs.
-- Historical district remains a separate field from current governorate.
CREATE FUNCTION qaryati_region_key(value TEXT) RETURNS TEXT
LANGUAGE SQL IMMUTABLE PARALLEL SAFE AS $$
 SELECT CASE qaryati_search_normalize(value)
   WHEN 'نابلس' THEN 'nablus' WHEN 'جنين' THEN 'jenin'
   WHEN 'بيت لحم' THEN 'bethlehem' WHEN 'سلفيت' THEN 'salfit'
   WHEN 'الخليل' THEN 'hebron' WHEN 'القدس' THEN 'jerusalem'
   WHEN 'رام الله' THEN 'ramallah' WHEN 'رام الله والبيره' THEN 'ramallah'
   WHEN 'ramallah and al-bireh' THEN 'ramallah'
   WHEN 'طولكرم' THEN 'tulkarm' WHEN 'قلقيليه' THEN 'qalqilya'
   WHEN 'طوباس' THEN 'tubas' WHEN 'اريحا' THEN 'jericho'
   WHEN 'غزه' THEN 'gaza' WHEN 'عكا' THEN 'acre'
   ELSE qaryati_search_normalize(value) END
$$;
