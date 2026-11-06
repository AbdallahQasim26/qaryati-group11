# Locality search contract

Implemented by `VillageController`, `VillageService`, `NameSearch` and
`VillageRepository`; map discovery reuses the spelling rules in
`VillageMapService`. PostgreSQL remains the search backend. Search returns
identities; it never merges rows, chooses a contribution target or publishes facts.

## Supported matching and ordering

`GET /api/v1/villages/search` searches canonical `villages.name_ar`, nullable
`name_en` and all `village_names.name` values, including former and alternative
names. A locality appears once even when several of its names match.

| Parameter | Meaning |
| --- | --- |
| `name` | Trimmed term, at most 180 UTF-16 code units; omitted/empty means browse with filters |
| `match=CONTAINS` | Default compatibility behavior: the normalized term occurs anywhere in any supported name |
| `match=EXACT` | The complete normalized canonical or alternative name equals the term |
| `match=PREFIX` | A normalized canonical or alternative name starts with the term |
| `sortBy=nameAr` | Default ascending canonical Arabic name, then immutable ID |
| `sortBy=id`, `nameEn`, `governorate` | Other allowlisted fields |
| `direction=ASC` / `DESC` | Direction of the selected field; ascending ID breaks non-ID ties in either direction |

The matching policy deliberately has **no implicit relevance ranking**. Canonical
and alternative matches have the same priority within the selected mode; the
requested field determines order. The existing directory and its pagination keep
their established order. A verifier looking for a precise identity uses `EXACT`,
administrative filters and the returned ID; substring position is not evidence
that one homonymous locality is the intended target. PostgreSQL ascending null
ordering puts missing English names/governorates last; descending uses PostgreSQL's
native nulls-first behavior, with stable ID ordering inside null/equal groups.

## Filters and pagination

All filters combine with AND; name fields within a matching mode combine with OR.

* `governorate`: current governorate, at most 100 characters; accepts documented Arabic/English administrative labels through `qaryati_region_key`.
* `historicalDistrict`: the same label normalization, but matched only to the historical district field, at most 100 characters.
* `localityType`: `CITY`, `TOWN`, `VILLAGE`, `HAMLET`, `OTHER`.
* `historicalStatus`: `CURRENT`, `HISTORICAL`, `DEPOPULATED`, `DESTROYED`, `UNKNOWN`.

An absent metadata row has unknown status and null type/district. A historical
district is never substituted for a missing current governorate. Enum filters and
match modes are trimmed/case-normalized in the directory; classification filters
are trimmed/case-normalized in both directory and map APIs. Unsupported values return 400.

`page` starts at zero; default `size=6`, accepted size 1–50. Negative pages,
invalid sort fields, oversized terms/filters and a page offset above
`Integer.MAX_VALUE` return 400 before querying. The offset bound matches JPA's
integer first-result interface. The JSON page has `villages`, `page`, `size`,
`totalElements`, `totalPages`. No match or an out-of-range page returns 200 with
an empty result list. Counts are counts of distinct locality IDs. Offset paging
is stable for an unchanged dataset; concurrent publication can move a row between
separate page requests. No cross-request snapshot is promised.

## Normalization and literal input

The V12 SQL function `qaryati_search_normalize` and Java `NameSearch` fold
أ/إ/آ/ٱ to ا, ى to ي and ة to ه; remove tatweel and the listed Arabic vowel marks
`ًٌٍَُِّْٰ`; and lowercase text. Both sides apply NFKC, collapse whitespace and
ignore directional/zero-width marks U+200B–U+200F and U+FEFF. Presentation-form
Arabic, nonbreaking spaces and decomposed alef/hamza therefore match normalized
queries. Stored names are unchanged. These rules do not prove shared identity;
there is no transliteration, fuzzy matching, stemming or general accent folding.

Word boundaries and punctuation remain meaningful; repeated whitespace is collapsed. `%`, `_`, `!` and
backslash are literal user characters; the directory escapes LIKE patterns with
`!`, and the map retains its existing backslash escape. Values are bound
parameters and sort columns are allowlisted. Leading/trailing whitespace is
trimmed and NUL is removed for compatibility. A nonempty term made solely of
removed marks matches nothing, rather than becoming an unfiltered listing.

Search normalization is intentionally different from importer identity-candidate
normalization `qaryati_normalize`, which also removes spaces and punctuation.
Neither function authorizes a merge. The importer still requires qualified,
unambiguous identity matching and contributions require exact locality IDs.

## Queries, indexes and trade-offs

The default substring query keeps the existing parameterized canonical OR alias
predicate and a bounded result page. A leading wildcard prevents ordinary B-tree
name indexes from narrowing the scan. Runtime therefore grows with locality and
alias volume; broad total counts still inspect matching candidates.

For nonempty `EXACT`/`PREFIX` terms, `searchAnchoredVillages` unions three candidate
ID sets (canonical Arabic, English, aliases) and loads locality metadata with an
entity graph. Set semantics remove duplicate name matches. V11 adds non-unique
`text_pattern_ops` expression indexes on the **search** normalization function
for each name field. V9's different identity-normalization indexes cannot serve
these expressions. PostgreSQL may still prefer a scan for a very broad prefix.
Indexes do not make names unique and do not merge homonyms. V12 rebuilds these
three existing indexes after changing the immutable normalization function; an
upgrade test forces index use and verifies old Unicode rows remain discoverable.
No additional index was introduced for this milestone.

No external search service, cache or trigram extension was added. The current
10,000-row mixed-data audit measured Arabic selective CONTAINS at HTTP p95
296.12 ms and broad descending search at 470.51 ms; these scans/counts remain
limitations. The existing targeted indexes serve precise lookup without extra infrastructure.
See [PERFORMANCE.md](PERFORMANCE.md) for baseline/after measurements and actual
query-plan evidence. The native profile collections are separate from paginated
discovery and can grow; search does not fetch all facts for every result.

## Examples

```http
GET /api/v1/villages/search?name=سبسطية&match=EXACT
GET /api/v1/villages/search?name=bAtTiR&match=EXACT
GET /api/v1/villages/search?name=دير&match=PREFIX&localityType=TOWN&page=0&size=10
GET /api/v1/villages/search?name=&historicalStatus=DEPOPULATED&historicalDistrict=Jaffa&sortBy=id
GET /api/v1/villages/search?name=100%25&match=CONTAINS
```

Clients must URL-encode query parameter values. `100%25` above requests the literal
text `100%`. `/api/v1/villages/map` retains default substring matching with the same
180/100-character bounds and classification filters; its explicit `limit`/`offset`
contract remains in [API.md](API.md).

## Verification

`VillageSearchTests` checks Arabic/English exact search, diacritics/alef variants,
canonical and alias boundaries across all three modes, same-name identities,
all filters, stable ID tie breaking, literal wildcard/escape characters,
SQL-looking input, empty and marks-only terms, absent results, length/offset
validation and Java/PostgreSQL Arabic-normalization parity. Existing importer,
map and directory tests remain part of the isolated PostgreSQL suite.

The 2026-11-06 audit adds forced-count pagination with canonical/alias fanout,
out-of-range pages retaining nonzero totals, every allowlisted sort in both
directions with null/equal values, missing metadata/UNKNOWN status, separate
historical/current geography, Arabic former-name escape handling across all
three discovery APIs, full empty-page contracts and malformed numeric inputs.
A failing integration test reproduced map classification returning 400 for
`localityType= town &historicalStatus= current `; normalization before validation
fixes that discrepancy while preserving the same enum allowlist.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1
```
