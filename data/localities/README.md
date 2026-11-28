# Curated locality starter

`starter-2026-11-02.json` is an offline, version-1 importer input, not a complete gazetteer of Palestine.

- 38 identities: 18 CITY, 8 TOWN, 9 VILLAGE, 3 unclassified.
- Historical status is independent: 36 CURRENT, 2 DEPOPULATED (Lifta and Iqrit).
- Against the unchanged V8 seeds: 33 new identities and 5 qualified matches.
- 28 new coordinate pairs. Four multi-coordinate entities and Lifta's cross-source point discrepancy have no imported coordinates; the five seed locations retain their existing OSM provenance.
- One 2017 census observation, 13,477 for Beit Furik, from a referenced CC0 Wikidata statement independently checked against PCBS final results, Table 29, p.120. It is not a current population estimate. The existing Wikipedia-backed observation is retained as a separate source observation.
- One original, concise historical summary for Lifta cites PalQuest. No article prose or images are copied.

Structured Wikidata material in `evidence/` and the corresponding factual selection is available under [CC0](https://www.wikidata.org/wiki/Wikidata:Licensing). The evidence preserves entity revision IDs, P31/P131 classifications, P625 precision, population qualifiers and statement references. A single sourced coordinate was checked for identity, Earth globe and regional plausibility; this is source verification, not a field survey or a guarantee of exact center location. Numeric storage precision is not positional accuracy.

The original historical summary is offered under CC0; PalQuest retains all rights in its own text. The stored license note on its reference describes citation use, not a license grant from PalQuest. Existing OSM-derived application data remains subject to its own ODbL obligations.

`manual-review.json` separates identity exclusion from withheld facts on otherwise usable records. The release JSON is curated; neither ordinary application startup nor the importer fetches source websites. `scripts/research-localities.py` makes one explicit, small allowlist request and one related-entity request. `scripts/prepare-locality-batch.py` rebuilds from those downloaded snapshots. Refreshing them is a new research/review operation, not a routine import step.

The [2026-11-28 discovery report](reports/coverage-discovery-2026-11-28.json) records provider counts and digest evidence for Gaza, the West Bank and historical discovery. It contains no approved additions. Reproduce the local staging inventory and follow the independent review process in the [data import guide](../../docs/DATA_IMPORT_GUIDE.md).

The [review batch](review-2026-11-28/) contains 31 Gaza candidates, 23 candidates in the 1948 area, an evidence-backed region proposal for the existing Lifta record, and separate unresolved records. The candidate preview is read-only. The same files are rejected by the normal import until a separate release is prepared from independently approved records.

See [source inventory](../../docs/DATA_SOURCES.md), [model](../../docs/LOCALITY_DATA_MODEL.md), [import guide](../../docs/DATA_IMPORT_GUIDE.md), and [V8 audit](../../docs/V8_DATA_AUDIT.md).
