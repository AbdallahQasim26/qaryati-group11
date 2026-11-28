# Localities with compatible village APIs

The existing `Village` class, `villages` table, IDs, `/villages.html`, `/village.html?id=...` and `/api/v1/villages` routes remain. They represent localities of several types. A table rename would break references without improving the data model.

V9 adds related metadata instead of changing the `villages` row shape. The review workflow hashes `to_jsonb(villages)`; adding classification columns directly would stale every pending proposal. Dropping the governorate NOT NULL constraint changes no existing row values or hash and permits honest historical records without invented present-day governorates.

| Relation | Purpose |
| --- | --- |
| `locality_metadata` | One-to-one optional locality type, geographic region, independent historical status, historical district, verification date, identity and classification source FKs. Existing uncategorized rows remain null type / UNKNOWN status in the API. |
| `locality_external_ids` | Globally unique `(provider, external_id)`, plus one ID per provider/locality; supports PCBS, Wikidata, OSM node/way/relation and PalQuest. No name-only uniqueness constraint. |
| `source_metadata` | Retrieval date and license/use note for an existing source. Does not replace an older source title or citation. |
| `village_names.source_id` | Optional per-name provenance, retaining existing names/IDs and uniqueness rules. |
| `village_population.observation_type` | CENSUS, ESTIMATE, PROJECTION, UNKNOWN. Legacy records remain UNKNOWN rather than inferring a method from a translated note. Value, year, source and note remain mandatory/as before. |
| `village_location_sources.verified`, `.location_kind` | Source verification and CURRENT/HISTORICAL/UNKNOWN geometry context. Citation applies only while both coordinates equal the published village coordinates. V7's explicitly documented five points are marked verified. |
| `locality_import_runs` | Append-only successful apply audit: exact dataset checksum, timestamp and JSON report. Repeated apply adds an audit run but no duplicate locality/fact/source. |

Types: CITY, TOWN, VILLAGE, HAMLET, CAMP, OTHER, or null. Statuses: CURRENT, HISTORICAL, DEPOPULATED, DESTROYED, UNKNOWN. Destroyed is never inferred from depopulated. A historical district can coexist with a sourced governorate. Lifta and Iqrit have null governorates.

V21 supports WEST_BANK, GAZA_STRIP and PALESTINE_1948. A reviewed explicit declaration takes precedence. Legacy records can resolve through documented current governorates or the curated Iqrit Wikidata identifier. Historical district and historical status alone never establish a region. Review hashes and village IDs keep their existing representation.

Names, populations, events and general references reuse their existing tables. JSON inputs are curated assertions with source keys; validation verifies structure and conflicts, not the truthfulness of an arbitrary new file. Approval requires reviewing the sources and the report.

## Query behavior

- Paginated directory search joins optional metadata and matches canonical and alternate names. Arabic diacritics, alef forms, ta marbuta and alef maqsura are normalized. Literal punctuation cannot become an unconstrained empty search.
- JPA entity graphs fetch the one-to-one classification with directory/profile identities; no per-card metadata query. Profile relations fetch their source references together, and name citations use a single join.
- Type/status, district, normalized identity and coordinate indexes support filtering and importer candidate lookup. Substring search uses the existing V19 trigram indexes. Geographic filtering combines explicit metadata and the legacy fallback.
- The legacy list response remains an array, now bounded to 1,000 ordered identities. Use `/search` for complete enumeration. Maps have explicit limit/offset, a 1,000-row ceiling and UI pagination. A locally bundled MIT Leaflet.markercluster plugin groups nearby verified markers, expands with pointer/keyboard interaction and reveals selected profile markers. Cluster centers are display summaries, not locality coordinates. Compare adds bounded name search and retrieves directly linked IDs outside the first map page.
- Nearby search bounds candidates and filters distance in PostgreSQL, returning at most 200. Returned distances are still measured with the existing Haversine implementation. No whole-database load on each nearby request.
- The legacy `locationAvailable`/`locatedCount` fields still mean a complete stored pair for API compatibility; Leaflet markers require a matching, verified citation. Statistics separately expose verifiedCoordinates. A recorded pair and a verified point are not equivalent.
- Counts use independent aggregates. Locality type and historical status each partition identities once; population source/year counts are observations, not population totals or extra localities. Historical districts are shown separately from governorates.

## Non-destructive import rules

Canonical names, descriptions, existing IDs, source text, population values and verified coordinates are never overwritten. An existing incompatible type/status/ID/population/coordinate becomes REVIEW and blocks apply. Metadata is added only where absent; revisions to existing metadata require a separate reviewed correction. Existing raw coordinates without a matching source need separate verification. Coordinate fills on localities with pending proposals are held for review.

The importer has no HTTP endpoint, does not start a Spring context, and has no SQL path to update users, sessions, proposals or reviews. Ordinary Boot startup runs only the normal Flyway schema workflow; it does not import the JSON batch.
## Reviewed profile enrichment

V1 can carry optional `photos` and sourced `facts` arrays. Offline enrichment uses the existing transactional preview, reviewed SHA-256, and public import audit. Fact kinds `LANDMARK`, `AGRICULTURE`, and `FACILITY` use the same published columns and draft types as their contribution strategies. A same-name conflict is held for review. Population continues to preserve its source, year and observation method.

Flyway V22 stores photographs in `village_photos` with locality and source foreign keys, unique original URL and asset digest, unique display order per locality, and the review date. Order zero is the primary asset. A legacy attributed cover can accompany a reviewed order-one gallery photo. The source points to the Commons file page. The author, licence, caption, alt text, date precision, and historical context travel alongside each record. The digest identifies the optimized display bytes. The project distributes the display asset and thumbnail under the original licence with attribution.

`village_photos` is an optional entity within public V3. V3 snapshots without that entity still import. Snapshots with it require V22. Only public rows and source relationships are exported. The UI retains canonical names and sourced historical or Arabic alternative names for display. Database aliases and existing search semantics are preserved.
