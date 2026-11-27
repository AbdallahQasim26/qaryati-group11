# ADR-004 — Normalized name search with PostgreSQL indexes

**Status:** Accepted. V19 added trigram indexes. The academic assessment changed the name predicate and retained the migrations.

## Context

The directory searches normalized Arabic, English and alternate names in `EXACT`, `PREFIX` and `CONTAINS` modes. Wildcards supplied by users are treated as literals. A locality can match more than one name, while the result must show each locality only once and preserve filtering, sorting and the page total.

## Decision

Keep PostgreSQL's B-tree expression indexes for anchored search and the V19 `pg_trgm` GIN indexes for eligible substring searches. Compose the filters with Specification. For exact and prefix terms and longer substrings, combine the three candidate ID branches in a Hibernate Criteria `UNION` and filter the locality by those IDs. Retain the existing predicate for shorter substrings. An all-`UNION` candidate was measured and slowed broad page and count requests. [Implementation](../../src/main/java/com/group11/qaryati/village/spec/VillageSpecifications.java)

## Alternatives and consequences

- The single `OR` path preserves broad-page behavior and is kept for short substrings. Selective terms may benefit from planning each name branch separately.
- A separate full-text index or external search engine would introduce different matching semantics or another data pipeline. There is no need for those changes in the measured project scope.
- Predicate length is a heuristic. PostgreSQL can still choose scans, and high-match counts can remain expensive. GIN also takes storage and has maintenance cost on writes. We make no blanket latency or index-usage claim. [Matched-workload benchmark](../PERFORMANCE.md)

The final quality pass repeated the mixed k6 workload twice with per-operation
metrics. Both plans for the broad sorted request scanned the canonical table for
the page and scanned it again for the exact count. The count and repeated
normalization explain the cost to investigate under load. The observed latency
variation and earlier all-UNION regression did not justify changing the accepted
query shape. [Repeat measurements](../PERFORMANCE.md#final-quality-pass)
