# API reference

All paths below start with `/api/v1`. JSON request/response bodies use English identifiers. Send authenticated requests with `Authorization: Bearer <accessToken>`, or from the website with the `qaryati_session` cookie that login sets. With the cookie, POST, PATCH, PUT and DELETE also need the header `X-Qaryati-Request: 1` and a same-host `Origin` when one is sent, otherwise they return 403. An invalid bearer token never falls back to the cookie. Never put tokens in URLs. Public GETs do not require authentication.

| Method and path | Access | Behavior |
| --- | --- | --- |
| GET `/villages` | Public | Compatibility array, ordered by ID and capped at 1,000; use `/search` for complete enumeration |
| GET `/villages/search?name=&governorate=&page=0&size=6&sortBy=nameAr` | Public | Arabic/English substring search that treats أ/إ/آ/ا, ى/ي and ة/ه as equal and `%` and `_` as plain text, exact case-insensitive governorate, page size 1–50 |
| GET `/villages/{id}` | Public | Basic village DTO; missing village 404 |
| GET `/villages/map?name=&governorate=&localityType=&historicalStatus=&historicalDistrict=&limit=1000&offset=0` | Public | Bounded lightweight locality DTOs, including those without coordinates; complete matching counts and truncation flag |
| GET `/villages/{id}/nearby?radiusKm=20` | Public | Located villages within the radius, nearest first; radius above 0 and up to 200 km, otherwise 400; missing village 404 |
| GET `/villages/{id}/profile` | Public | Base fields, names, population, history, landmarks, sources, agriculture, facilities, `locationSource` (or null) and a `revision` snapshot identifier |
| GET `/villages/{id}/names`, `/population`, `/history`, `/landmarks`, `/sources` | Public | Existing section DTO lists |
| GET `/villages/{id}/population/latest` | Public | Latest population; 204 if absent, 404 for missing village |
| GET `/statistics/overview` | Public | Current database counts, villages by governorate, population records and unique villages by year (definitions below) |
| POST `/auth/register` | Public | `{email, displayName, password}` → 201 VISITOR user DTO; duplicate email 409 |
| POST `/auth/login` | Public | `{email, password}` → `{tokenType, accessToken, expiresAt, user}`, and sets the HttpOnly session cookie |
| GET `/auth/session` | Public | `{authenticated, user}`, with `user` null for visitors; always 200, so pages can ask without an error. An invalid cookie is cleared |
| GET `/auth/me` | Authenticated | Current user DTO, never a password hash |
| POST `/auth/logout` | Authenticated | Revoke the bearer token or the cookie session → 204; a cookie session also clears the cookie |
| POST `/edit-requests` | EDITOR, ADMIN | Draft → 201 `{id,status:"PENDING"}` |
| GET `/edit-requests/mine?page=0&size=50` | Authenticated | Own request summaries, reviewer and decision; size 1–100 |
| GET `/edit-requests/pending?page=0&size=50` | VERIFIER, ADMIN | Pending request summaries; size 1–100 |
| GET `/edit-requests/{id}` | Owner, VERIFIER, ADMIN | `{request, proposed, current, conflict}`; other users 403 |
| POST `/edit-requests/{id}/review` | VERIFIER, ADMIN | `{decision:"APPROVED" or "REJECTED",comment}` → final summary |
| GET `/admin/users?page=0&size=20` | ADMIN | Stable page DTO (`content`, `number`, `size`, `totalElements`, `totalPages`, `first`, `last`); size 1–100 |
| PATCH `/admin/users/{id}/role` | ADMIN | `{role:"VISITOR" or "EDITOR" or "VERIFIER" or "ADMIN"}`; audit and revoke target sessions |

Search `sortBy` accepts `id`, `nameAr`, `nameEn`, `governorate`; ordering is ascending with an ID tie-breaker. Page indexes start at zero. The compatibility `/villages` route returns all records; prefer `/search` for larger datasets.

Both paginated search and map search treat `%` and `_` literally, trim whitespace/remove NUL, and match Arabic أ/إ/آ/ا, ى/ي and ة/ه equivalently. Search parameters are bound values; sort fields are allowlisted. Governorate matching remains exact and case-insensitive.

### Locality extensions (V9)

All village route names and existing JSON fields remain. A basic/search/map locality adds `localityType` (CITY/TOWN/VILLAGE/HAMLET/OTHER or null), `historicalStatus` (CURRENT/HISTORICAL/DEPOPULATED/DESTROYED/UNKNOWN), and nullable `historicalDistrict`. An absent metadata record returns null type and UNKNOWN status. `governorate` may be null for a historical locality and must not be replaced by its historical district.

`/villages/search` additionally accepts exact `localityType`, `historicalStatus`, and case-insensitive `historicalDistrict`. Unknown enum filter values return 400. Canonical and alternate Arabic/English names are searched with normalized Arabic diacritics/spelling; pagination/sort fields retain their previous contract.

Profiles additionally expose `verifiedOn`, `externalIds: [{provider,value,sourceTitle,sourceUrl}]`, and `localitySources: {identity:{title,url},classification:{title,url}}` (or null). Name items add optional `sourceTitle/sourceUrl`. Population items add `observationType`; legacy values are UNKNOWN until their method is independently established. The count, referenceYear, sourceTitle/sourceUrl and notes remain unchanged. LocationSource adds `verified` and `kind` (CURRENT/HISTORICAL/UNKNOWN).

Statistics additionally expose `localityTypes` and `historicalStatuses` as `{value,count}` groups, `verifiedCoordinates`, `historicalDistricts` as `{governorate,villages}` (the compatibility key governorate here holds the explicitly historical district name), and `populationBySource` as `{year,observationType,sourceTitle,sourceUrl,records,localities}`. The two classification arrays independently partition distinct locality rows; do not add their totals together. Population groups count observations, not people.

No importer/admin mutation endpoint is introduced. Offline import requires the reviewed checksum; see DATA_IMPORT_GUIDE.md.

### Statistics calculation

`GET /statistics/overview` returns a clean public DTO. It accepts no filters or mutations and contains no account data. All counts come from current database records within one read-only repeatable-read transaction. No results are hardcoded.

| JSON field | Calculation |
| --- | --- |
| `totalVillages` | Count of `villages` rows |
| `villagesWithCoordinates` | Villages whose latitude **and** longitude are non-null; zero is valid |
| `villagesWithPopulationRecords` | Distinct `village_population.village_id` |
| `populationRecords` | Count of `village_population` rows, across all years/sources |
| `historicalEvents` | Count of `village_history_events`, including undated events |
| `landmarks` | Count of `village_landmarks` |
| `sources` | Count of `sources` catalog rows, including location sources |
| `villageSourceReferences` | Count of `village_sources` links; separate from other section/location source usage |
| `villagesByGovernorate` | `{governorate, villages}` groups, descending count then governorate |
| `populationByYear` | `{year, records, villages}` groups by reference year ascending; villages are distinct within that year |
| `locatedVillages` | Compatibility alias of `villagesWithCoordinates` |
| `villagesWithPopulation` | Compatibility alias of `villagesWithPopulationRecords` |
| `historyEvents` | Compatibility alias of `historicalEvents` |
| `villagesWithHistory` | Distinct village IDs in `village_history_events` |
| `governorates` | `{governorate, villages, locatedVillages}` groups, same totals/order as `villagesByGovernorate` |
| `populationTrendVillages` | `{id, nameAr, nameEn, years}` for villages with at least two distinct population reference years |

Empty tables return zero totals and empty grouping arrays. Multiple sources about one village/year count as multiple population records and **one** village for that year. This endpoint does not sum population or describe every Palestinian village. It uses aggregate subqueries to prevent join multiplication.

### Browser-only features and reused endpoints

Comparison at `/compare.html` reuses `/villages/map` for choices and `/villages/{id}/profile` for both selected villages; it rejects identical IDs before fetching profiles. It shows all population reference years, missing information, and safe HTTP(S) citations. It supports both `?first={id}&second={id}` and the compatible `?a={id}&b={id}` links. The latest-year warning remains visible when the two latest records differ; all records and descriptions remain available.

Favorites at `/favorites.html` reuse the bounded `/villages/map` list and fetch missing saved IDs directly in bounded groups when that list is truncated. `qaryati.favorites.v1` stores IDs only in browser localStorage. Legacy arrays of `{id,nameAr}` are also read without losing saved villages; new writes store IDs only. If storage fails, the page explicitly marks temporary in-memory preferences. There is no favorites API, account synchronization, or new database table. Removed/unavailable records can be removed from local preferences.

The profile timeline reuses the profile's `history` array (`id`, nullable `eventYear`, `title`, `description`, `sourceTitle`, `sourceUrl`). It sorts dated events ascending with ID tie-breaker and places undated events last. It uses only the stored year, labels undated records explicitly, and supports expanding long descriptions. Dated events can also be reversed; undated entries always remain last. No timeline API or migration is necessary.

The per-village trend fetches `/villages/{id}/population`; the record-count chart uses `populationByYear`. These are different measurements and neither sums populations from different years.

### Map and nearby villages

`/villages/map` accepts limit 1–1,000 (default 1,000), nonnegative offset, and the directory's locality type/status/district filters. `total` and `locatedCount` describe all matches; `villages` contains the requested page; `truncated` indicates more results after that page. `name` searches normalized canonical/alternate names, with literal wildcards and Arabic spelling/diacritic normalization. `governorate` is an exact case-insensitive match. `governorates` always lists every non-null governorate, whatever the filters. No match returns 200 with an empty `villages`. The map UI provides page controls for larger result sets.

```json
{
  "villages": [
    {
      "id": 1,
      "nameAr": "سبسطية",
      "nameEn": "Sebastia",
      "governorate": "Nablus",
      "locationAvailable": true,
      "latitude": 32.275813,
      "longitude": 35.195212,
      "profileUrl": "/village.html?id=1",
      "locationSource": {
        "title": "OpenStreetMap node 432172454 (version 6)",
        "publisher": "OpenStreetMap contributors",
        "url": "https://www.openstreetmap.org/node/432172454",
        "retrievedOn": "2026-11-01",
        "note": "Linked to Wikidata Q2918480. ...",
        "verified": true,
        "kind": "CURRENT"
      }
    }
  ],
  "total": 1,
  "locatedCount": 1,
  "governorates": ["Bethlehem", "Jenin", "Nablus", "Salfit"],
  "truncated": false,
  "offset": 0,
  "limit": 1000
}
```

`locationAvailable` is true only when both coordinates exist. Otherwise `latitude` and `longitude` are both null, even if one is stored. `locationSource` is null when no citation matches the published coordinates, for example after a location is changed through the review workflow.

`/villages/{id}/nearby` excludes the locality itself and any locality without a coordinate pair. `radiusKm` defaults to 20. Candidates are bounded/filtered in PostgreSQL, with at most 200 returned. Distances are straight-line Haversine values, sorted before being rounded to two decimals. A locality without a location returns 200 with `locationAvailable:false` and an empty `villages`, never an estimate. Coordinate completeness in this legacy API is not an assertion of source verification; the map UI draws only verified points.

```json
{
  "origin": { "id": 1, "nameAr": "سبسطية", "locationAvailable": true, "...": "same fields as a map village" },
  "radiusKm": 20.0,
  "locationAvailable": true,
  "villages": [
    {
      "id": 3,
      "nameAr": "بيت فوريك",
      "nameEn": "Beit Furik",
      "governorate": "Nablus",
      "latitude": 32.179144,
      "longitude": 35.334947,
      "profileUrl": "/village.html?id=3",
      "distanceKm": 16.98
    }
  ]
}
```

Proposal format (synthetic example, no historical claims):

```json
{
  "changeType": "UPDATE",
  "villageId": 1,
  "draft": {
    "nameAr": "اسم اختباري",
    "nameEn": null,
    "governorate": "Nablus",
    "latitude": null,
    "longitude": null,
    "locationDescription": null,
    "nameOrigin": null
  }
}
```

UPDATE is a **complete replacement of base fields**, so first fetch the profile and retain unchanged values. CREATE requires `villageId:null`; UPDATE requires a positive existing ID. Name is required. Governorate remains required for CREATE/current records; an UPDATE may retain null only for an existing null-governorate locality with a documented historical status and district. The server checks that exception on submission and approval. Coordinates must be within geographic bounds. Long descriptions are capped at 10,000 characters. Related records/classifications are preserved. DELETE is unsupported.

For UPDATE, also send the profile's `revision` as optional top-level `baseHash` (32 lowercase hexadecimal characters). If the published record changed after it was loaded, submission returns **409** without creating a request. The browser always sends it. Older clients omitting this additive field retain the existing snapshot-at-submission behavior, including conflict checks at approval. CREATE must not send `baseHash`. The revision is a change detector, not a security credential.

Review details return both complete proposed and current base fields. For CREATE, current is null until publication. `conflict:true` indicates a pending UPDATE is stale; approval will fail. Reviewers cannot review their own requests. Rejection comments must be nonblank and at most 2,000 characters. Repeated or conflicting approvals return 409 and leave the pending request and published data consistent. The entire publication/review is transactional.

Typical errors: 400 invalid body/parameters; 401 missing/expired/revoked token or invalid login; 403 wrong role/self-review/another editor's proposal; 404 missing resource; 409 duplicate email/already reviewed/stale publication. Controller error bodies contain `time`, `status`, `message`; security-filter errors contain `error`. No SQL details or credentials are intentionally returned.
