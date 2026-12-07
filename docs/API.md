# API reference

The local base URL is `http://localhost:8081/api/v1`; all paths below are relative to it.

All paths below start with `/api/v1`. JSON request and response bodies use English identifiers and errors follow the RFC 7807 Problem Details envelope (`type`, `title`, `status`, `detail`, `instance`, `correlationId`, `time`, `timestamp`, `message`, plus `error` on security filter rejections). Send authenticated requests with `Authorization: Bearer <accessToken>`, or from the website with the `qaryati_session` cookie that login sets. With the cookie, POST, PATCH, PUT and DELETE also need the header `X-Qaryati-Request: 1` and a same-host `Origin` or `Referer` when present, otherwise they return 403. When `X-Qaryati-Request` is sent on `POST /auth/login` by a browser, `accessToken` is returned as `null` because the browser relies only on the `HttpOnly` cookie. An invalid bearer token never falls back to the cookie. Never put tokens in URLs. Public GETs do not require authentication. Rate limited routes return `429` with `Retry-After` when `qaryati.rate-limit.enabled=true`.

| Method and path | Access | Behavior |
| --- | --- | --- |
| GET `/villages` | Public | Compatibility array, ordered by ID and capped at 1,000; use `/search` for complete enumeration |
| GET `/villages/identity-candidates?name=&governorate=&limit=10` | Public | Exact normalized canonical/alias candidates, stable IDs, regions, coordinates, documented external IDs; limit 1 to 20; never merges/selects a target |
| GET `/villages/export?format=json&name=&governorate=&categories=all&limit=1000&offset=0` | Public | Bounded JSON or UTF-8 CSV export of published localities and selected public detail categories; stable ID pagination |
| GET `/villages/{villageId}/facts/{category}/{recordId}` | Public | Published typed fact, source ID and baseline; category POPULATION/HISTORY/LANDMARK/ALTERNATIVE_NAME/AGRICULTURE/FACILITY; scoped record ownership or 404 |
| GET `/villages/search?name=&match=CONTAINS&governorate=&page=0&size=6&sortBy=nameAr` | Public | Canonical/alias Arabic/English search; EXACT, PREFIX or default CONTAINS; literal wildcards; page size 1 to 50 |
| GET `/villages/{id}` | Public | Basic village DTO; missing village 404 |
| GET `/villages/map?name=&governorate=&localityType=&historicalStatus=&historicalDistrict=&minLat=&maxLat=&minLon=&maxLon=&limit=1000&offset=0` | Public | Bounded lightweight locality DTOs, including optional coordinate bounding box filters; complete matching counts and truncation flag |
| GET `/villages/coverage?geographicRegion=GAZA_STRIP` | Public | Published identity count, coordinate-pair count, governorates and historical districts in the selected region |
| GET `/villages/{id}/nearby?radiusKm=20` | Public | Located villages within the radius, nearest first; radius above 0 and up to 200 km, otherwise 400; missing village 404 (missing coordinates returns 200 with `locationAvailable: false`) |
| GET `/villages/{id}/profile` | Public | Base fields, names, population, history, landmarks, sources, agriculture, facilities, `culturalHeritage`, `historicalOverview`, `municipalAffiliation`, structured location fields (`subDistrict`, `topography`, `elevationMeters`, `landAreaDunums`), `locationSource` (or null) and a `revision` snapshot identifier |
| GET `/villages/{id}/names`, `/population`, `/history`, `/landmarks`, `/sources`, `/agriculture`, `/facilities`, `/cultural-heritage` | Public | Section DTO lists supporting optional `limit` (1 to 200) and `offset` parameters |
| GET `/villages/{id}/population/latest` | Public | Latest population; 204 if absent, 404 for missing village |
| GET `/statistics/overview` | Public | Current database counts, villages by governorate, population records and unique villages by year (definitions below) |
| POST `/auth/register` | Public | `{email, displayName, password}` → 201 VISITOR user DTO; duplicate email 409 |
| POST `/auth/login` | Public | `{email, password}` → `{tokenType, accessToken, expiresAt, user}`, and sets the HttpOnly session cookie |
| GET `/auth/session` | Public | `{authenticated, user}`, with `user` null for visitors; always 200, so pages can ask without an error. An invalid cookie is cleared |
| GET `/auth/me` | Authenticated | Current user DTO, never a password hash |
| POST `/auth/logout` | Authenticated | Revoke the bearer token or the cookie session → 204; a cookie session also clears the cookie |
| POST `/edit-requests` | Registered VISITOR, EDITOR, VERIFIER, ADMIN | Evidence-backed village draft or typed fact → 201 `{id,status:"PENDING"}`; never publishes |
| GET `/edit-requests/mine?page=0&size=50` | Authenticated | Own request summaries, reviewer and decision; size 1–100 |
| GET `/edit-requests/pending?page=0&size=50` | VERIFIER, ADMIN | Pending request summaries; size 1–100 |
| GET `/edit-requests/{id}` | Owner, VERIFIER, ADMIN | Proposal, current value, evidence, baseline/conflict and publication audit; other users 403 |
| POST `/edit-requests/{id}/review` | VERIFIER, ADMIN | `{decision:"APPROVED" or "REJECTED",comment,evidence?}` → final summary; independent reviewer, atomic publication |
| GET `/edit-requests/evidence/wikidata/{villageId}` | Registered user | Read-only name candidates for the stored external identity; never publishes or creates sources |
| GET `/admin/users?page=0&size=20` | ADMIN | Page of users. Supports `q`, `role`, `active` and `sort`. Size 1–100 |
| PATCH `/admin/users/{id}/role` | ADMIN | Role, optional `reason`/`expectedVersion`; audit and revoke target sessions |
| PATCH `/admin/users/{id}/active` | ADMIN | Required `active`, `reason`, `expectedVersion`; audit and revoke sessions |
| GET `/admin/overview?days=7` | ADMIN | All-time totals, latest ten audit events and daily submitted/approved/rejected counts. Accepts 1–90 UTC calendar days |
| GET `/admin/contributions` | ADMIN | Page of contributions. Supports `q`, `status`, `villageId`, `contributorId` and `sort` |
| GET `/admin/data-quality` | ADMIN | Paged attention signals and counts; `issue`, `q` filters |
| GET `/admin/audit` | ADMIN | Page of audit events. Supports `q`, `action`, `actorId`, `targetType`, `targetId` and `sort`. See [sort fields and response shapes](ADMINISTRATION.md#api-contract) |
| GET `/quality/summary` | VERIFIER, ADMIN | Counts of incomplete localities, records missing sources, source provenance issues and unresolved conflicts |
| GET `/quality/missing-sources?category=&villageId=&page=0&size=20` | VERIFIER, ADMIN | Published records without a citation (see [data quality](#source-verification-and-data-quality-v16)) |
| GET `/quality/incomplete-localities?missing=&page=0&size=20` | VERIFIER, ADMIN | Localities and the fields they lack |
| GET `/quality/sources?issue=&page=0&size=20` | VERIFIER, ADMIN | Sources with their classification, provenance issues and usage count |
| GET `/quality/sources/{id}` | VERIFIER, ADMIN | Provenance report, retrieval metadata, usage by table and classification history |
| PUT `/quality/sources/{id}/classification` | VERIFIER, ADMIN | `{sourceType, provenanceLevel, note?, reason, expectedVersion?}`; audited, versioned; never edits the source |
| POST `/quality/conflicts/scan?villageId=` | VERIFIER, ADMIN | Detects disagreements between published facts and records flags; changes no fact |
| GET `/quality/conflicts?status=&category=&villageId=&page=0&size=20` | VERIFIER, ADMIN | Conflict flags; unresolved (OPEN, CORRECTION_REQUESTED) by default |
| GET `/quality/conflicts/{id}` | VERIFIER, ADMIN | One flag with the disagreeing values |
| POST `/quality/conflicts/{id}/review` | VERIFIER, ADMIN | `{decision: DISMISSED or CORRECTION_REQUESTED, note, linkedRequestId?}` on an OPEN flag; final; changes no fact |
| GET `/quality/edit-requests/{id}/conflicts` | VERIFIER, ADMIN | Published records a proposal would disagree with if approved; read-only |
| GET `/quality/villages/{id}/versions?category=&recordId=&page=0&size=20` | VERIFIER, ADMIN | Read-only history of approved changes with reviewer, evidence, times and reasons |

Full dashboard DTOs, filters, account version checks, security rules and quality
signal definitions: [ADMINISTRATION.md](ADMINISTRATION.md).

There is no public Admin password/email reset endpoint. Explicit local DB-owner
maintenance uses the [secure local reset procedure](LOCAL_ADMIN_RESET_AR.md),
which preserves the account ID/role/activation, revokes sessions and records a
private `CREDENTIAL_RESET` audit event (V15). Admin audit action filters accept
that action; its `actorId` is null because no application session performs it.

Search `sortBy` accepts `id`, `nameAr`, `nameEn`, `governorate`; `direction=ASC` (default) or `DESC` selects its direction. Non-ID sorts retain ascending ID as a deterministic tie-breaker. Page indexes start at zero. The compatibility `/villages` route is capped at 1,000; use `/search` for complete enumeration. `name` is limited to 180 characters; governorate/district to 100. Invalid modes, limits and offsets above Integer.MAX_VALUE return 400. Matching modes do not imply relevance ranking; see [SEARCH_DESIGN.md](SEARCH_DESIGN.md).

Both paginated search and map search treat `%` and `_` literally and match Arabic أ/إ/آ/ا, ى/ي and ة/ه equivalently. V12 adds NFKC normalization, repeated-whitespace collapse and removal of directional/zero-width marks, without changing stored names. Search parameters are bound values; sort fields are allowlisted. Governorate/district matching accepts mapped Arabic/English labels (for example نابلس/Nablus), while preserving these as separate filters.

Search contract verified on 2026-11-06:

* Directory and map `localityType`/`historicalStatus` filters trim surrounding
  whitespace and accept either letter case; unsupported values still return 400.
  All supplied filters combine with AND, including when a name matches an alias.
* Canonical and multiple alias matches count as one locality. Homonymous rows
  retain separate IDs, even when all their displayed names are identical.
* A directory page is `{villages,page,size,totalElements,totalPages}`. No matches
  returns 200 with an empty list and zero totals. A page beyond the last match
  returns an empty list while retaining the actual nonzero totals.
* Empty/omitted names browse the filtered directory. A nonempty term containing
  only removed Arabic/format marks returns no matches. Identity-candidate lookup
  requires a nonempty normalized name and returns 400 for marks-only input.
* Null English names/governorates sort last in ASC and first in DESC. ID remains
  ascending within equal/null groups for every non-ID sort. These guarantees
  apply to an unchanged dataset; separate requests do not share a snapshot.

See [the backend audit](QAIS_BACKEND_MILESTONE_AR.md) for verification and limits.

### Public locality export

`GET /api/v1/villages/export` returns an attachment in JSON (`application/json`)
or CSV (`text/csv;charset=UTF-8`). Both formats set `Content-Disposition`; CSV
includes a UTF-8 BOM for spreadsheet compatibility. The required locality fields
are present in every row. Coordinates are `null` with `locationAvailable: false`
unless the current coordinate pair has a verified citation. A real population
observation of zero remains numeric `0`; a locality without observations has an
empty `population` array.

| Parameter | Default | Contract |
| --- | --- | --- |
| `format` | `json` | `json` or `csv`; other values return 400 |
| `name` | empty | Case and Arabic-normalized substring across Arabic, English, and alternative names; maximum 150 characters |
| `governorate` | empty | Normalized governorate filter; maximum 100 characters |
| `categories` | `all` | Comma-separated `localities`, `names`, `population`, `history`, `sources`; `all` selects all categories. Locality identity fields are always included |
| `limit` | `1000` | 1–1,000 localities per page |
| `offset` | `0` | Nonnegative locality offset; rows are ordered by stable locality ID |

JSON has `{count,limit,offset,hasMore,categories,data}`. CSV has one row per
locality; selected multi-record categories (`names`, `population`, `history`,
`sources`) are JSON arrays encoded in their respective CSV cells. This preserves
one locality row while retaining every related public record and its citation.
Unselected category arrays are empty and the `categories` field identifies what
was requested. A page beyond the result set returns 200 with an empty `data` array.

```http
GET /api/v1/villages/export?format=json&name=بيت%20فوريك&governorate=Nablus&categories=names,population,history,sources&limit=100&offset=0
```

```sh
curl -OJ 'http://localhost:8081/api/v1/villages/export?format=csv&governorate=Nablus&categories=localities,population,sources&limit=500'
```

Invalid format, category, or pagination returns 400. An export exceeding 20,000
related records or 10 MiB returns 413. The API never reads draft requests,
reviewer/account data, credentials, or sessions. CSV cells beginning with a
spreadsheet formula character are prefixed with an apostrophe to prevent formula
execution. Database reads use one repeatable-read snapshot and a fixed number of
batched detail queries per selected category, rather than one query per locality.

### Locality extensions (V9)

All village route names and existing JSON fields remain. Basic, search, and map locality responses include `localityType`, `historicalStatus`, nullable `historicalDistrict`, nullable `geographicRegion`, and nullable `verifiedOn`. A date in `verifiedOn` identifies published identity verification and says nothing about pending contributions or location verification. The basic and search responses report the declared region when present; map uses the same effective region as its filter. A historical locality can have a historical district and no current governorate.

`/villages/search` additionally accepts exact `localityType`, `historicalStatus`, and case-insensitive `historicalDistrict`. Unknown enum filter values return 400. Canonical and alternate Arabic/English names are searched with normalized Arabic diacritics/spelling; pagination/sort fields retain their previous contract.

Search and map accept an optional `geographicRegion` with `WEST_BANK`, `GAZA_STRIP`, or `PALESTINE_1948`. Omitting it includes unclassified localities. A region may be combined with `governorate`, `historicalDistrict`, `localityType` (including `CAMP`), and `historicalStatus`. `/villages/coverage` uses the same filter. Its `total` counts published identities, while `located` counts complete coordinate pairs. The `governorates` and `historicalDistricts` arrays contain distinct options from the matching published records. Empty results return 200 with zeros and empty arrays.

Profiles additionally expose `verifiedOn`, `externalIds: [{provider,value,sourceTitle,sourceUrl}]`, and `localitySources: {identity:{title,url},classification:{title,url}}` (or null). Name items add optional `sourceTitle/sourceUrl`. Population items add `observationType`; legacy values are UNKNOWN until their method is independently established. The count, referenceYear, sourceTitle/sourceUrl and notes remain unchanged. LocationSource adds `verified` and `kind` (CURRENT/HISTORICAL/UNKNOWN).

Statistics additionally expose `localityTypes` and `historicalStatuses` as `{value,count}` groups, `verifiedCoordinates`, `historicalDistricts` as `{governorate,villages}` (the compatibility key governorate here holds the explicitly historical district name), and `populationBySource` as `{year,observationType,sourceTitle,sourceUrl,records,localities}`. The two classification arrays independently partition distinct locality rows; do not add their totals together. Population groups count observations, not people.

No HTTP locality-import or direct-publication mutation endpoint is introduced. Offline import requires the reviewed checksum; see DATA_IMPORT_GUIDE.md.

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

Map responses list all matching public identities, and `locatedCount` counts only centres backed by a matching verified source. For other centres the map returns `locationAvailable:false` with null coordinates and source. Bounding boxes operate only on eligible centres. `/villages/{id}/nearby` excludes the origin and any centre without matching verified coordinates. `radiusKm` defaults to 20. Candidates are bounded and filtered in PostgreSQL, with at most 200 returned. Distances are straight-line Haversine values, sorted before rounding to two decimals. An origin without a verified centre returns 200 with `locationAvailable:false` and an empty `villages`.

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

Review details return both complete proposed and current base fields. For CREATE, current is null until publication. `conflict:true` indicates a pending UPDATE is stale; approval will fail. Reviewers cannot review their own requests. Approval and rejection comments must be nonblank and at most 2,000 characters; the trimmed reason is stored. Repeated or conflicting approvals return 409 and leave the pending request and published data consistent. The entire publication/review is transactional.

Identity drafts require both coordinates or neither. Fractional JSON values for
integer IDs/counts/years return 400 rather than being silently truncated. Identical
complete pending identity drafts by one contributor, unchanged UPDATEs, and CREATEs
identical to an existing complete village draft return 409. The creation check also
runs at publication under a transaction lock. It compares complete canonical draft
fields and never merges or globally forbids homonyms by name. Legacy evidence-free
submission remains supported; evidence is still mandatory before approval.

Typical errors: 400 invalid body/parameters/missing evidence; 401 missing/expired/revoked token or invalid login; 403 wrong role/self-review/another editor's proposal; 404 missing resource/source/target; 409 duplicate/conflicting fact, already reviewed, stale publication or database concurrency conflict. Errors contain `time`, `status`, `message`; security-filter errors retain `error` as a compatibility alias. SQL details, tokens, passwords and stack traces are not returned.

## Sourced fact contribution contract (V10)

### Identity discovery and safe correction loading (V12)

`GET /villages/identity-candidates?name=...` requires a nonempty name (180 maximum),
optional governorate (100), and limit 1–20. Response:
`{query,requiresHumanReview:true,hasMore,candidates:[{id,nameAr,nameEn,governorate,
localityType,historicalStatus,historicalDistrict,latitude,longitude,matchKind,
identitySourceTitle,identitySourceUrl,externalIds:[{provider,value,sourceTitle,sourceUrl}]}]}`.
`matchKind` is CANONICAL or ALTERNATIVE_NAME. Only published rows are queried;
aliases do not duplicate a candidate. Different matching locality IDs remain separate.
This endpoint reports exact normalized name candidates, not fuzzy identity certainty.

`GET /villages/1/facts/POPULATION/42` returns
`{villageId:1,category:"POPULATION",recordId:42,sourceId:10,fact:{...},baseline:"..."}`.
The baseline uses the same row hash as correction submission/publication. Send it
as `baseHash` with CORRECT_FACT to reject a record changed since it was loaded.
Existing section/profile responses remain unchanged. A pending proposal never
appears in this endpoint. Unsupported categories return 400; wrong village/record 404.

The same `/edit-requests` queue supports village identities and facts. There is no
direct public write API for approved population, history, landmarks or names.
All examples below are synthetic fixtures and make no historical claims.

### Submit a population observation

`POST /api/v1/edit-requests`, any registered user (VISITOR/EDITOR/VERIFIER/ADMIN):

```json
{
  "changeType": "ADD_FACT",
  "villageId": 1,
  "fact": {
    "category": "POPULATION",
    "populationCount": 123,
    "referenceYear": 2001,
    "observationType": "CENSUS",
    "notes": "Synthetic API demonstration"
  },
  "evidence": {
    "title": "Synthetic demonstration source",
    "publisher": "Synthetic fixtures",
    "url": "https://example.test/demonstration",
    "note": "Synthetic page 2, table 1: identifies this exact locality and year"
  }
}
```

Response **201**: `{"id":42,"status":"PENDING"}`. This inserts a request, typed
proposal and citation if new. It does not insert a published population row.
`editorId`, status, reviewer and timestamps are server-controlled. The village ID
must exist; names are never used to choose the target. Sending the same pending
fact twice from the same contributor returns 409. A fact already represented by
the same source/year returns 409; another historical year/source remains valid.

Every fact requires `evidence.note`. Use either inline fields as above or
`{"sourceId":10,"note":"Page/section supporting this specific claim"}`. Mixing
sourceId and inline fields returns 400. Inline evidence requires title plus a
valid HTTP(S) URL, or title/publisher/publishedYear for a print source. URLs are
not fetched. Existing URL entries are reused without metadata replacement.
The note is at most 4,000 characters; source title 250, publisher 180, URL 2,000;
publication year 1800–2200. Rejection does not delete the retained evidence.

### Supported typed facts

Exactly one `fact` type is accepted; do not also send `draft`.

| `fact.category` | Required fields | Optional fields and bounds |
|---|---|---|
| POPULATION | populationCount ≥0, referenceYear 1800–2200, observationType CENSUS/ESTIMATE/PROJECTION/UNKNOWN | notes ≤10,000 |
| HISTORY | title ≤220, description ≤10,000 | eventYear -10000–2200 or null for undated |
| LANDMARK | name ≤200, landmarkCategory ≤80, description ≤10,000 | None |
| ALTERNATIVE_NAME | name ≤180, languageCode ar/en, nameKind FORMER/ALTERNATIVE/TRANSLITERATION | None; CURRENT requires a village identity proposal |

Required strings must be nonblank. Example alternative-name object:
Future population years require observationType PROJECTION; future historical
events return 400. The comparison uses the current UTC year.

```json
{"category":"ALTERNATIVE_NAME","name":"Synthetic former spelling","languageCode":"en","nameKind":"FORMER"}
```

Agriculture/facilities remain read-only sourced sections; no undocumented category
is accepted. Village CREATE establishes a new identity; UPDATE corrects its base
fields while retaining its ID. ADD_FACT and CORRECT_FACT never create a locality.

### Inspect, correct, approve and reject

`GET /edit-requests/mine` returns own summaries newest first; `/pending` returns
pending summaries by ID. Both are bounded arrays with page/size parameters (not
page envelopes). Summaries include id, villageId, editorId/editorName, changeType,
category, sourceId, status, proposedName (null for typed facts), createdAt,
decision, reviewComment, reviewedAt and reviewerId/reviewerName.

`GET /edit-requests/42` returns:

```json
{
  "request": {"id":42,"villageId":1,"category":"POPULATION","changeType":"ADD_FACT","status":"PENDING","sourceId":10},
  "proposed": null,
  "current": null,
  "conflict": false,
  "fact": {"category":"POPULATION","populationCount":123,"referenceYear":2001,"observationType":"CENSUS","notes":"Synthetic API demonstration"},
  "targetRecordId": null,
  "baseline": null,
  "evidence": {"sourceId":10,"title":"Synthetic demonstration source","publisher":"Synthetic fixtures","url":"https://example.test/demonstration","publishedYear":null,"note":"Synthetic page 2, table 1"},
  "currentFact": null,
  "publication": null
}
```

The example abbreviates the request summary. For village drafts `proposed/current`
contain base village fields and `fact/currentFact` are null. For CORRECT_FACT,
`currentFact` contains the existing database fields (snake_case), `targetRecordId`
identifies the published row and `baseline` is its 32-character row hash.
Review detail is a repeatable-read snapshot. Only the owner or VERIFIER/ADMIN can
read it; another editor receives 403.

To correct a published record, submit the complete typed replacement with
`changeType:"CORRECT_FACT"`, exact villageId and targetRecordId. Optionally send
`baseHash` from the public fact endpoint or a previously loaded request baseline; otherwise the service
captures the record at submission. Existing section DTOs keep their shape; the
new scoped fact endpoint supplies a baseline. Approval always checks the captured baseline. The target must belong
to that village/category. Successful correction retains the published fact ID.

An independent VERIFIER/ADMIN posts:

```json
{"decision":"APPROVED","comment":"Synthetic evidence and exact locality checked"}
```

Both decisions require a nonblank `comment` of at most 2,000 characters. Pending
approvals without a reason return **400** without publication or an audit decision.
Existing endpoints, field names and response shapes are unchanged.

Response **200** is the final request summary. In one transaction the service
locks the request/locality, rechecks role/state/evidence/duplicates/baseline,
publishes the fact, links its source, stores publication snapshots and inserts the
unique review. A second review returns **409**, with no second publication.
Self-review, including ADMIN, returns **403**. A stale correction remains pending
after **409** and can be rejected. Full workflow/policy: [VERIFICATION_POLICY.md](VERIFICATION_POLICY.md).

Reject with `{"decision":"REJECTED","comment":"Source does not support this year"}`.
A nonblank reason is mandatory (≤2,000). Response **200** records rejection/time/
reviewer; published facts stay unchanged. Terminal states cannot be reopened.

Village draft evidence is optional only for legacy EDITOR/ADMIN clients at submission.
VISITOR and VERIFIER contributions always require evidence. Registration stays
VISITOR and grants no review, publication or role-administration authority.
Approval of an uncited legacy request requires the reviewer to supply the same
inline/reference `evidence` object in the review body; otherwise **400**. Already
recorded evidence cannot be replaced during review. `/review.html` now collects
village drafts and all four supported fact categories, including corrections,
URL/print/existing-source evidence and claim notes. Reviewers see fact comparisons,
submitted evidence and source links; uncited legacy requests have evidence controls
for approval. No citation is required to reject a request with a reason.

After approval, public GET `/villages/{id}/profile` and section APIs expose the
fact with source title/URL. Owner/reviewer request detail additionally exposes
`publication: {category,record_id,source_id,before_data,after_data,published_at}`.
The snapshot fields are JSON-encoded **strings**, nullable before_data for adds;
they are audit copies, not arbitrary writable fact payloads. Contributor/reviewer
identities and review time remain in `request`. There is no public disclosure of
private pending content or contributor account data.

### Safe errors

```json
{"type":"about:blank","title":"Conflict","status":409,"detail":"Published fact changed after submission","instance":"/api/v1/edit-requests","correlationId":"c1b2a3","time":"2026-11-27T12:00:00Z","timestamp":"2026-11-27T12:00:00Z","message":"Published fact changed after submission"}
```

Validation/domain errors use 400, not 422; nonexisting referenced IDs use 404;
duplicates/stale state/constraint/concurrency conflicts use 409; rate-limited requests return 429 with `Retry-After`. No partial publication is retained on a failing transaction. Security filter errors use the same Problem Details fields plus the legacy `error` alias. Automated API and contract tests cover every status class.

## Source verification and data quality (V16)

Every endpoint under `/quality` needs an active VERIFIER or ADMIN account. `SessionService` checks the shared session table and current role on each authenticated request. Cookie requests that change data need `X-Qaryati-Request: 1` like every other write. Pages take `page` from 0 and `size` 1 to 100; other values, and unknown filter values, return 400. Unknown IDs return 404.

**Nothing here publishes or edits a fact.** A published fact still changes only through an approved `CORRECT_FACT` request in the existing review workflow, under its existing rules.

### Source classification and provenance

A source can be classified by a reviewer. `sourceType` is one of OFFICIAL_STATISTICS, GOVERNMENT_RECORD, ARCHIVAL_DOCUMENT, ACADEMIC_PUBLICATION, REFERENCE_WORK, GEOGRAPHIC_DATABASE, NEWS_MEDIA, ORAL_TESTIMONY, COMMUNITY_CONTRIBUTION or OTHER, and `provenanceLevel` is PRIMARY, SECONDARY or TERTIARY. A `reason` is required. The first classification omits `expectedVersion`; later ones must send the current `version`, otherwise 409, and an unchanged classification is also 409. Every decision is kept, with its reason, in the source's `history`. Unclassified sources are reported as such; no classification is inferred.

The provenance report derives these issues from what is recorded:

| Issue | Meaning |
| --- | --- |
| `UNCLASSIFIED` | No reviewer classification |
| `NOT_TRACEABLE` | No URL, and no publisher with a publication year |
| `INVALID_URL` | A URL that is not HTTP(S) with a host |
| `INSECURE_URL` | An `http://` URL |
| `NO_RETRIEVAL_DATE` | An online source without retrieval metadata in `source_metadata` |
| `NO_PUBLISHER` | No publisher |

### Conflicting facts

A scan compares published records within each locality:

| Type | Records that disagree |
| --- | --- |
| `POPULATION_VALUE_DISAGREEMENT` | Population records for the same year with different counts |
| `HISTORY_DATE_DISAGREEMENT` | History events with the same normalized title and different years (undated events are not compared) |
| `LANDMARK_CATEGORY_DISAGREEMENT` | Landmarks with the same normalized name and different categories |

Each disagreement becomes one flag with the records and their values in `details`. Scanning again does not duplicate it. Approving a fact runs the same detection for that locality after publication, so a new disagreement is flagged at once; this never blocks or alters the approval.

A reviewer decides an OPEN flag once, with a note:
- `DISMISSED`: the values can stand together, for example a census and an estimate. The same disagreement is not raised again while the values are unchanged.
- `CORRECTION_REQUESTED`: a record needs correcting. `linkedRequestId` may name a `CORRECT_FACT` request for one of the flagged records in the same locality and category.

When a later scan no longer finds the disagreement, because an approved correction changed the values, OPEN and CORRECTION_REQUESTED flags become `OBSOLETE`. Unresolved means OPEN or CORRECTION_REQUESTED.

`GET /quality/edit-requests/{id}/conflicts` shows a reviewer, before deciding, which published records a pending population, history or landmark proposal would disagree with, and any unresolved flags on its target.

### Version history

`GET /quality/villages/{id}/versions` lists approved changes to a locality, newest first, from the workflow's own records. Each version has the request and change type, the record and its version number, the contributor and reviewer (ID and display name only), submission, approval and publication times, the reviewer's reason, the evidence (source, its classification and the claim note), and the before and after snapshots. Approvals made before snapshots existed have `snapshotAvailable:false` and no snapshots. Pending and rejected requests are not versions. `recordId` requires `category`.

### Data quality

`missing-sources` lists published records without a citation: LOCALITY (no source link at all), LOCATION (coordinates with no citation holding exactly that pair), ALTERNATIVE_NAME, LANDMARK, AGRICULTURE and FACILITY. Population and history always have a source in the schema. `incomplete-localities` lists the fields each locality lacks: NAME_EN, COORDINATES, LOCATION_DESCRIPTION, NAME_ORIGIN, LOCALITY_TYPE (missing or OTHER), HISTORICAL_STATUS (missing or UNKNOWN), REGION (no governorate and no historical district), POPULATION and HISTORY. These are the same definitions as the Admin dashboard's incomplete flag.

## External evidence API

`GET /api/v1/edit-requests/evidence/wikidata/{villageId}` requires a registered
VISITOR, EDITOR, VERIFIER or ADMIN. The server resolves only a documented stored WIKIDATA ID for
that locality. It never searches by user-provided names or follows user URLs.
Response **200** includes `villageId`, `requiresHumanReview:true`, `evidence`
(provider/externalId/revision/fetchedAt/source/names), and `suggestedEvidence`
with title/publisher/pinned revision URL/note ready for normal submission. Source
metadata identifies retrieval date and CC0 license. It performs no DB writes.

Failure mapping: 400 invalid locality identifier; 404 missing locality/mapping/
remote entity; 503 rate-limit/maxlag; 504 deadline; 502 malformed, oversized,
redirecting or otherwise failed upstream response. Fixed Wikidata host, bounded
2s connection/5s total deadline, 256 KiB body cap, no automatic retries. At most
four upstream requests run concurrently per instance; excess calls return 503.
A one-minute, 256-entity LRU cache retains original retrieval provenance and
never stores failed responses. This does not provide per-account rate limiting.

See [EXTERNAL_API_INTEGRATION.md](EXTERNAL_API_INTEGRATION.md) for official provider
contracts, live-access evidence, fields, limits and deterministic failure tests.
The API-to-contribution test uses a mocked provider plus real isolated PostgreSQL;
the adapter tests use a local HTTP fixture server. Normal verification never
depends on public network availability. Fetch → choose candidate → submit evidence
→ independent review → public source attribution is tested end to end.
## Reviewed locality photographs

- `GET /api/v1/villages/{villageId}/photos` returns reviewed photographs in display order. A positive ID without photos returns an empty array.
- `GET /api/v1/villages/photo-covers?ids=7,8` returns order-zero covers for up to 30 requested locality IDs. Both routes are public reads. An invalid ID or cover batch yields `400`.
- Each item includes `villageId`, `src`, `thumbnail`, `alt`, `caption`, `attribution`, `creditUrl`, `license`, `licenseUrl`, `takenWhen`, `photoKind`, `displayOrder`, and `verifiedOn`. The display paths are local optimized JPEGs. `takenWhen` is a documented year, date, or null. `ARCHIVAL` marks imagery that depicts a documented past condition.
- Existing profile responses remain compatible. The frontend fetches just the selected gallery or a batch of thumbnails. Images with process or file failures have a fallback. The public endpoints do not accept uploads.
