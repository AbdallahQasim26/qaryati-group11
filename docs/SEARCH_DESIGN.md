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
| `sortBy=id`, `nameEn`, `governorate` | Other allowlisted ascending fields, always with an ID tie breaker |

The matching policy deliberately has **no implicit relevance ranking**. Canonical
and alternative matches have the same priority within the selected mode; the
requested field determines order. The existing directory and its pagination keep
their established order. A verifier looking for a precise identity uses `EXACT`,
administrative filters and the returned ID; substring position is not evidence
that one homonymous locality is the intended target. PostgreSQL ascending null
ordering puts missing English names/governorates last.

## Filters and pagination

All filters combine with AND; name fields within a matching mode combine with OR.

* `governorate`: exact case-insensitive current governorate, at most 100 characters.
* `historicalDistrict`: exact case-insensitive historical district, at most 100 characters.
* `localityType`: `CITY`, `TOWN`, `VILLAGE`, `HAMLET`, `OTHER`.
* `historicalStatus`: `CURRENT`, `HISTORICAL`, `DEPOPULATED`, `DESTROYED`, `UNKNOWN`.

An absent metadata row has unknown status and null type/district. A historical
district is never substituted for a missing current governorate. Enum filters and
match modes use their exact uppercase values; unsupported values return 400.

`page` starts at zero; default `size=6`, accepted size 1–50. Negative pages,
invalid sort fields, oversized terms/filters and a page offset above
`Integer.MAX_VALUE` return 400 before querying. The offset bound matches JPA's
integer first-result interface. The JSON page has `villages`, `page`, `size`,
`totalElements`, `totalPages`. No match or an out-of-range page returns 200 with
an empty result list. Counts are counts of distinct locality IDs. Offset paging
is stable for an unchanged dataset; concurrent publication can move a row between
separate page requests. No cross-request snapshot is promised.

## Normalization and literal input

The V9 SQL function `qaryati_search_normalize` and Java `NameSearch` fold
أ/إ/آ/ٱ to ا, ى to ي and ة to ه; remove tatweel and the listed Arabic vowel marks
`ًٌٍَُِّْٰ`; and lowercase text. Java applies NFC to the submitted term. These
conservative spelling rules improve Arabic discovery and ASCII English case
matching. They do not prove that two localities share an identity. This is not
transliteration, fuzzy matching, stemming, accent folding or full Unicode collation
equivalence. Arbitrary non-NFC stored Latin names are not given special treatment.

Spaces and punctuation inside terms remain meaningful. `%`, `_`, `!` and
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
Indexes do not make names unique and do not merge homonyms.

No external search service, cache or trigram extension was added. The measured
10,000-row substring path remained around tens of milliseconds locally; the
targeted index improvement serves precise lookup without extra infrastructure.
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

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1
```
