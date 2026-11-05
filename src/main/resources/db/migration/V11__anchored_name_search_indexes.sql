-- V9 identity-normalization indexes do not cover the different search expression.
-- These support EXACT/PREFIX lookups; leading-wildcard CONTAINS remains a scan.
-- Ordinary non-unique indexes deliberately preserve homonymous localities.
CREATE INDEX idx_search_normalized_ar
    ON villages (qaryati_search_normalize(name_ar) text_pattern_ops);
CREATE INDEX idx_search_normalized_en
    ON villages (qaryati_search_normalize(name_en) text_pattern_ops);
CREATE INDEX idx_search_normalized_alias
    ON village_names (qaryati_search_normalize(name) text_pattern_ops);
