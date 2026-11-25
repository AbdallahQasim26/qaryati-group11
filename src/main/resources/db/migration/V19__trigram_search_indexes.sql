-- PostgreSQL Trigram GIN indexes for fast normalized substring search (CONTAINS)
-- Version Author: AliFoq

CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- Ensure pg_trgm operator classes (installed in public) are resolvable even in isolated dynamic schemas
SELECT set_config('search_path', current_schema() || ', public, pg_catalog', false);

CREATE INDEX idx_villages_name_ar_trgm
    ON villages USING gin (qaryati_search_normalize(name_ar) gin_trgm_ops);

CREATE INDEX idx_villages_name_en_trgm
    ON villages USING gin (qaryati_search_normalize(name_en) gin_trgm_ops);

CREATE INDEX idx_village_names_name_trgm
    ON village_names USING gin (qaryati_search_normalize(name) gin_trgm_ops);
