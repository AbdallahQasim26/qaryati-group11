# Qaryati: Palestinian Villages Knowledge Platform

## Course Project Deliverables (Fall 2026)

Group 11 prepared the following artifacts for **Advanced Software Engineering** under the supervision of **Dr. Amjad AbuHassan**. The original instructor rubric is required to confirm complete alignment.

| Deliverable / Artifact | Path & Links | Description |
| :--- | :--- | :--- |
<<<<<<< HEAD
| **Deliverable A (API Documentation)** | [`docs/deliverables/A_API_DOCUMENTATION/`](docs/deliverables/A_API_DOCUMENTATION/) | Complete OpenAPI 3.0.3 specification ([`openapi.yaml`](docs/deliverables/A_API_DOCUMENTATION/openapi.yaml) / [`openapi.json`](docs/deliverables/A_API_DOCUMENTATION/openapi.json)) and [API-Dog Import Guide](docs/deliverables/A_API_DOCUMENTATION/apidog-import-guide.md). |
| **Deliverable B (System Architecture Report)** | [`docs/deliverables/B_SYSTEM_DOCUMENTATION/`](docs/deliverables/B_SYSTEM_DOCUMENTATION/) | [System Architecture & Stack Justification Report](docs/deliverables/B_SYSTEM_DOCUMENTATION/SYSTEM_ARCHITECTURE_REPORT.md) comparing Spring Boot (Java 25) against NestJS and Django across Maintainability, Security, Testability, Scalability, and Development Efficiency. |
| **Architectural Decision Records (ADRs)** | [`docs/architecture/`](docs/architecture/) | [ADR-001 (Monolith)](docs/architecture/ADR-001-backend-architecture.md), [ADR-002 (Verification)](docs/architecture/ADR-002-information-verification.md), [ADR-003 (Identity)](docs/architecture/ADR-003-village-identity.md), [ADR-004 (Trigram Search)](docs/architecture/ADR-004-trigram-search-indexing.md), and [ADR-005 (Caching and Rate Limiting)](docs/architecture/ADR-005-caching-and-rate-limiting.md). |
| **Performance & Load Testing** | [`docs/PERFORMANCE.md`](docs/PERFORMANCE.md) | Load testing evidence, query plans for PostgreSQL Trigram GIN indexing and region keys, and read/write concurrency improvements. |
| **Automated Test Suite** | [`scripts/test-local.ps1`](scripts/test-local.ps1) | **312 automated tests** (0 failures, 0 errors, 0 skipped) executing against an isolated headless PostgreSQL cluster. |
=======
| **Deliverable A (API Documentation)** | [`docs/deliverables/A_API_DOCUMENTATION/`](docs/deliverables/A_API_DOCUMENTATION/) | Complete OpenAPI 3.0.3 specification ([`openapi.yaml`](docs/deliverables/A_API_DOCUMENTATION/openapi.yaml) / [`openapi.json`](docs/deliverables/A_API_DOCUMENTATION/openapi.json)) and 1-click [API-Dog Import Guide](docs/deliverables/A_API_DOCUMENTATION/apidog-import-guide.md). |
| **Deliverable B (System Architecture Report)** | [`docs/deliverables/B_SYSTEM_DOCUMENTATION/`](docs/deliverables/B_SYSTEM_DOCUMENTATION/) | Formal [System Architecture & Stack Justification Report](docs/deliverables/B_SYSTEM_DOCUMENTATION/SYSTEM_ARCHITECTURE_REPORT.md) defending Spring Boot (Java 25) vs. NestJS and Django across Maintainability, Security, Testability, Scalability, and Efficiency. |
| **Architectural Decision Records (ADRs)** | [`docs/architecture/`](docs/architecture/) | [ADR-001 (Monolith)](docs/architecture/ADR-001-backend-architecture.md), [ADR-002 (Verification)](docs/architecture/ADR-002-information-verification.md), [ADR-003 (Identity)](docs/architecture/ADR-003-village-identity.md), and [ADR-004 (Trigram Search)](docs/architecture/ADR-004-trigram-search-indexing.md). |
| **Performance & Load Testing** | [`docs/PERFORMANCE.md`](docs/PERFORMANCE.md) | Measured HTTP latencies, actual PostgreSQL plans and a k6 search workload with up to 50 virtual users on controlled 1,000 and 10,000 record datasets. |
| **Automated Test Suite** | [`scripts/test-local.ps1`](scripts/test-local.ps1) | Java and browser verification against an isolated PostgreSQL cluster. The runner reports totals and rejects skipped or failing Java tests. |
| **Traceability and defense** | [Requirements traceability](docs/deliverables/B_SYSTEM_DOCUMENTATION/REQUIREMENTS_TRACEABILITY.md) · [Arabic defense guide](docs/ACADEMIC_DEFENSE_AR.md) | Requirement evidence and the reproducible academic demonstration. |
>>>>>>> refs/remotes/origin/main

## Palestinian localities data expansion

Cities, towns, villages and documented historical localities use the existing premium Arabic RTL pages and village URLs. V9 adds source-backed classification/identifiers without changing the village row hash used by pending proposals. Authentication cookies, CSRF headers, role checks and favorite IDs are preserved.

The reviewed starter JSON contains **38 identities** (18 cities, 8 towns, 9 villages, 3 unclassified), including two depopulated villages. Against the original five records it proposes **33 additions and 5 matches**. It is prepared data, not an automatic development-database import. There are 28 new sourced coordinate pairs and one independently checked 2017 census observation; unresolved facts stay absent. Normal startup does not import this file.

Preview without database writes:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\import-localities.ps1
```

See [source inventory](docs/DATA_SOURCES.md), [import guide and explicit apply](docs/DATA_IMPORT_GUIDE.md), [model](docs/LOCALITY_DATA_MODEL.md), [V8 claim audit](docs/V8_DATA_AUDIT.md), and [actual import/test report](docs/DATA_IMPORT_REPORT.md). Apply requires the exact reviewed SHA-256. The script accepts only loopback PostgreSQL and never contacts Neon. It does not modify accounts or review history.

Directory/map filters add locality type, historical status and historical district. Profiles expose names, classification, per-name/fact sources, population method/year and coordinate verification. Historical profiles retain their historical district instead of an invented governorate. A documented historical record with no current governorate can be edited/reviewed without filling that field; current records and new proposals still require a governorate. Maps/comparison/favorites support all types with bounded queries and direct-ID resolution.

## Connected website milestone

Start at <http://localhost:8081/>. The Arabic RTL homepage introduces the platform, previews villages and links to every feature through a shared responsive navigation menu. Existing `/village.html?id=…`, `/map.html?village=…`, and `/review.html` links remain supported. No frontend framework or cloud hosting is required.

| Feature | Page and implementation |
| --- | --- |
| Homepage | `static/index.html`, `static/js/home.js`; hero search, database figures, a preview of villages, recently viewed villages and links to each feature |
| Village directory | `static/villages.html`, `static/js/villages.js`; Arabic/English partial names, Arabic spelling variants, suggestions from real names, governorate filter, sorting, counts, pagination, removable filter chips and retry |
| Shared navigation and UI | `static/js/site.js`, `static/css/site.css`; mobile menu, keyboard focus, skip link, role-aware review/admin links |
| Village comparison | `static/compare.html`, `static/js/compare.js`; select two different villages, reset/change selection, profile/map links, optional `?first={id}&second={id}` deep link |
| Favorites | `static/favorites.html`, `static/js/favorites.js` and the store in `static/js/site.js`; add/remove from cards and profiles, persisted local preferences and unavailable-record handling |
| Historical timeline | Existing `static/js/village.js`; dated events sorted oldest first, undated events last, citations and expandable long descriptions |

Paths in this table are relative to `src/main/resources/`. All content comes from the existing APIs. Missing comparison fields explicitly show **لا تتوفر معلومات موثقة**; population records always retain their reference year and citation. The timeline uses the stored event year only; it does not infer dates. Empty history has an explicit empty state.

Favorites save only public village IDs under `localStorage['qaryati.favorites.v1']`. They are specific to the browser and origin (hostname and port), are not account-synchronized, and disappear when browser data is cleared. Malformed/blocked storage produces feedback; failed writes are not reported as saved. Unavailable IDs remain removable. No preferences table or migration was added.

The account, edit, review, and administration interfaces remain on `/review.html`, with navigation anchors for each section. Review/admin navigation follows the role the server reports on every page; backend role checks remain authoritative. Sessions are described under **Sessions** below. Visitors who follow **اقتراح تعديل** receive the login and role explanation.

### Statistics definitions

`GET /api/v1/statistics/overview` is a public, read-only endpoint implemented in `src/main/java/com/group11/qaryati/statistics/{StatisticsController,StatisticsService,StatisticsOverview}.java`. It uses SQL aggregate queries inside a consistent read-only snapshot, rather than loading every village profile or multiplying rows through joins.

- Village totals count `villages` rows. Coordinate coverage requires **both** coordinates, including valid zero values; it does not imply that a citation is present.
- Population coverage counts distinct village IDs. Population records count every stored record, including multiple sources for the same village/year.
- History and landmarks count their respective stored rows, including undated history.
- Sources count distinct catalog entries (`sources` rows), including location citations. Village-source references count `village_sources` associations separately; they do not count every usage of a source in every section.
- Governorate counts group the stored governorate values. Population-year charts show records and distinct villages, **not a sum or estimate of population**. Empty data remains zero/empty.

These figures describe records currently stored in Qaryati, not all Palestinian villages. V8 from main provides the existing cited population/history/landmark/agriculture records; it is preserved byte-for-byte. No additional village facts were introduced during conflict resolution. The comparison and favorites selectors reuse the existing lightweight map dataset. This unpaginated API is suitable for the current dataset; very large catalogs would benefit from searchable paged selectors.

### Local startup and verification

Java 25 LTS, the Maven wrapper, and PostgreSQL 18 are the current project configuration. Configure the existing `.env` from `.env.example` without sharing credentials. The local runner accepts only a loopback PostgreSQL URL for `qaryati_test_db` and forces port 8081. To start without creating/updating a bootstrap admin:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-local.ps1 -DisableBootstrap
```

<<<<<<< HEAD
Open <http://localhost:8081/> and use navigation to reach comparison, favorites, statistics, the map and account. Flyway validates and applies the V1 through V20 migrations at startup. If 8081 is occupied, inspect its process before restarting anything. No deployment is needed.
=======
Open <http://localhost:8081/> and use navigation to reach comparison, favorites, the map and account. The homepage displays a summary of recorded localities. Flyway validates/applies the existing V1–V8 migrations at startup; none were changed during conflict resolution. If 8081 is occupied, inspect its process before restarting anything. No deployment is needed.
>>>>>>> refs/remotes/origin/main

Run the full Java tests and build safely against the identity-checked disposable cluster (never `.env` or Neon):

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1
```

<<<<<<< HEAD
The test suite executes **312 unit and integration tests** with 0 failures, 0 errors, and 0 skipped. Environment specific Spring profiles (`dev`, `test`, `prod`) are also provided under `src/main/resources/`.
=======
The runner prints the exact totals for the current revision after verifying that the integration suite executed against the disposable cluster.
>>>>>>> refs/remotes/origin/main

Add `-BrowserTests` after installing the test-only Playwright driver as described below. `scripts/milestone-browser-checks.mjs` extends the existing browser suite with navigation, mobile layouts, comparison validation and citations, favorites persistence/storage failures, zero counts on the homepage, chronological/undated timeline fixtures, and clear search. Fixtures for richer history/population are clearly synthetic browser responses and are never written into the developer database. Backend aggregation, empty/partial coordinates, duplicate population sources, public access, and search escaping are covered in `src/test/java/com/group11/qaryati/StatisticsApiTests.java`.

After starting the normal local application, an additional smoke check makes only public GET requests to `http://localhost:8081`, uses a fresh isolated browser context for favorites, and checks real map tiles when available:

```powershell
node scripts/verify-local.mjs
```

It never submits account or village-data writes. Screenshots are written to `target/local-browser-results/`; isolated-suite screenshots are under `target/browser-results/`. The normal local server is left running. Keep the test-only driver under ignored `target/browser-qa/`; no runtime frontend dependency is added.

Before integration with main, the feature branch was verified on **2026-11-02** with **68 Java tests**, **41 browser checks**, and **9 local application checks**. These are historical results for the pre-merge version. Merge verification is recorded in `docs/MERGE_RESOLUTION_PR10.md`. It predates the cookie session and design system described below.

```powershell
$env:QARYATI_BROWSER_REAL_TILES = '1'
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests
node scripts/verify-local.mjs
```

The real-tile option checks street, terrain and satellite rendering, including OpenStreetMap in the village mini-map. It also verifies Arabic labels and settlement-label filtering in the optional vector layer. Logs and screenshots stay under ignored `target/`.

Known limits: basemap tiles require network access to the selected provider. The markers and list stay usable when a provider fails. Missing historical data requires sourced records. Population records retain their original year and observation method.

## The website

Run the application and open <http://localhost:8081/>. Every feature is reachable from the shared navigation, which [`js/site.js`](src/main/resources/static/js/site.js) adds to each page together with the header, search box, mobile menu and footer. [`css/site.css`](src/main/resources/static/css/site.css) holds the shared design. There is no frontend server or framework: Spring Boot serves the static pages.

| Navigation | Page | What it does |
| --- | --- | --- |
| الرئيسية | `/` | Introduction, search, links to each feature and a summary of recorded data |
| استكشف القرى | `/villages.html` | Debounced search, governorate filter, sorting and pagination. The search stays in the address, so links and the back button restore it |
| خريطة القرى | `/map.html` | Interactive map (below) |
| مقارنة القرى | `/compare.html` | Two villages side by side (below) |
| المفضلة | `/favorites.html` | Saved villages (below) |
| حسابي | `/review.html#accountSection` | Register, log in, log out |
| اقتراح تعديل | `/review.html#editorSection` | Evidence-backed identity/fact proposals from every registered user; independent review is required |
| مراجعة الطلبات | `/review.html#reviewSection` | VERIFIER and ADMIN only |
| الإدارة | `/review.html#adminSection` | ADMIN only |

Each village card and profile links to the profile, the map, the comparison and the favorites button.

**Design system.** `css/site.css` starts with CSS custom properties for color, type, spacing, radii, shadows, widths and focus, and every component is built from them: header, navigation, footer, buttons, forms, cards, filter chips, stat tiles, charts, tables, timeline, and loading, empty and error states. `css/map.css` adds only what the map needs. Headings use Noto Naskh Arabic and text uses IBM Plex Sans Arabic, both under the SIL Open Font License and served from `css/vendor/fonts` with their licences, so no font server is needed; Tahoma and Arial are the fallback. The only ornament is the cross-stitch band at the top of each page. Shared behaviour lives in `js/site.js`: header, session, favorites, recently viewed, suggestions, village cards, confirmation dialog and inline form errors.

**Sessions.** Logging in sets the cookie `qaryati_session`, holding the same server-side session as a bearer token (a random value stored only as a hash in `auth_sessions`, valid for 12 hours). It is `HttpOnly`, so page scripts cannot read it; `SameSite=Strict`; limited to `/api`; and `Secure` when the request is HTTPS, so it still works on local HTTP. A login therefore survives page changes, refreshes and new tabs in that browser until it expires or the user logs out, and logout deletes the session on the server. `js/site.js` asks `GET /api/v1/auth/session` on every page and when a tab becomes visible, and draws the account box and role links from the answer. Account names and roles are no longer cached in browser storage: an explicit loading state waits for the server, and a failed check offers retry without presenting unconfirmed account actions. Requests that change data with the cookie must send `X-Qaryati-Request: 1`. If the browser sends `Origin`, its scheme, host and effective port must match the request. A mismatch returns 403. A cross-site page cannot add that header without a CORS preflight, which this application never approves. Bearer clients are unchanged and need no extra header. Because the cookie is unreadable, a logout that cannot reach the server stays logged in and says so.

**Account experience.** `/review.html?mode=login` and `/review.html?mode=register` open one focused Arabic RTL form at a time. Existing `#loginForm`, `#registerForm`, `#accountSection` and role-section deep links remain supported. Registration creates a server-assigned VISITOR, confirms success, then opens login with the email filled in. `js/auth.js` owns account-page presentation and field feedback; `Qaryati.auth` in `js/site.js` remains the shared session owner. The signed-in card shows actual account data and permitted links, without invented counts. Passwords/tokens are never saved in browser storage; CSRF and backend contracts are unchanged. See [the current verification report](docs/COMMUNITY_MILESTONE_AR.md) for test results and local screenshot locations.

**Village data.** Migration `V8__documented_village_records.sql` adds population, history, landmark and agriculture records for the five seed villages, read on 2026-11-02 from pinned Wikipedia revisions. Those pages attribute the figures to the original censuses named in each record's notes, so treat Wikipedia as the citation trail rather than the primary source. Beit Furik has no landmark and no village has facilities yet, because the pages did not document them clearly; those sections stay empty rather than being filled with guesses. V8 touches only related tables, so pending edit proposals stay valid, and it skips a village whose name or governorate has changed.

**Community contributions.** Registered VISITOR accounts can submit sourced village
identity, population, history, landmark and alternative-name proposals through the
existing account page. URL, print and existing-source citations are supported.
Registration grants no publishing/review rights. A different VERIFIER/ADMIN records
a reason and publishes atomically with source links and before/after audit.
Corrections load a public scoped record revision before submission. Identity
candidates show stable IDs and administrative context without merging homonyms.
The API and validation rules are in [API.md](docs/API.md); the current milestone's
tests, limitations and measured plans are in [the community report](docs/COMMUNITY_MILESTONE_AR.md).

**Comparison.** Uses the existing public `/villages/map` and `/villages/{id}/profile` endpoints, so it has no API of its own. `/compare.html?a=1&b=2` opens a pair directly, and `?a=1` preselects the first village. A village cannot be compared with itself. Missing values read "لا تتوفر معلومات موثقة". When the latest population records come from different years, a note says the numbers cannot be compared directly.

**Favorites.** Stored in this browser's `localStorage` under `qaryati.favorites.v1` as village IDs only, with no database table. Legacy entries containing IDs and Arabic names remain readable. They do not follow an account or sync between devices, and clearing browser data removes them. Malformed stored data is ignored. If storage is unavailable, favorites last only until the page is left, and the page says so. The page reads current names from the server, and says when a saved village no longer exists.

**Statistics.** The public `GET /api/v1/statistics/overview` aggregates Qaryati's records in one read-only database snapshot. The homepage uses it for archive counts and governorate links. Village profiles display sourced population records and include a chart when records span at least two distinct years. The Admin Dashboard provides analytics through its own authenticated endpoints.

**History timeline.** The village profile sorts `history` events by `eventYear` and can reverse the order. Only a year is stored, so nothing more precise is shown, and negative years read as BC ("ق.م"). Events without a year stay in a separate group at the end, labelled "تاريخ غير محدد", because their position would otherwise imply a date. Long descriptions collapse with a "عرض المزيد" button.

**Search.** `/villages/search` now treats أ/إ/آ/ا, ى/ي and ة/ه as equal and `%` and `_` as plain text, matching the map.

## Interactive village map

`/map.html` shows source-backed locality centres with clustered pins, a floating search toolbar, and a collapsible results panel. Visitors can switch basemaps and inspect nearby places from the results panel. Selecting a pin opens a locality card that becomes a bottom sheet on mobile. `/map.html?village={id}` opens a locality directly.

**How it works.** [`js/map.js`](src/main/resources/static/js/map.js) uses [Leaflet](https://leafletjs.com/) for pins, clustering and controls. The libraries and their licences are served locally. A failed layer can be retried or changed while the pins and the list remain available. The endpoints are in [docs/API.md](docs/API.md).

**Locality boundaries.** A selection with verified coordinates queries the [Palestinian Central Bureau of Statistics 2017 census locality layer](https://services8.arcgis.com/x3OYmfTujNHGdoex/ArcGIS/rest/services/Dissmenation_layer/FeatureServer/0). The map draws the census polygon when the verified centre intersects a single locality whose Arabic or English name matches. Historical, depopulated and destroyed localities, unmatched records and failed lookups fall back to the verified pin when available.

**Basemaps.** [`basemap.js`](src/main/resources/static/js/basemap.js) registers the default OpenStreetMap raster streets for both maps, OpenTopoMap terrain from Openmaps.fr, and NASA EOSDIS GIBS Blue Marble for regional satellite context. Blue Marble is a static composite and stays at its native maximum resolution when zoomed in. Raster labels are provided by each map supplier. Select the OpenFreeMap Arabic layer to load MapLibre and apply the Arabic-name rules.

The application lets the browser cache visible tiles using provider response headers. It sends an origin referrer on cross-origin tile requests and displays attribution for the active layer. Terrain is available under Openmaps.fr's noncommercial usage and traffic limits. These public services have capacity constraints. [OpenStreetMap tile policy](https://operations.osmfoundation.org/policies/tiles/) · [Openmaps.fr tile policy](https://openmaps.fr/tile-usage-policy.html) · [NASA GIBS documentation](https://nasa-gibs.github.io/gibs-api-docs/)

**Labels in the Arabic layer.** The existing vector style uses `name:ar` with a `name:latin` fallback and hides the region-label layer. It also applies the reviewed settlement-name snapshot in `js/map-hidden-places.js`, generated by `scripts/build-settlement-labels.mjs` and the manual include and exclude list.

**How coordinates are stored.** `villages.latitude` and `villages.longitude` (with their range checks) have existed since V1. Migration `V7__village_location_sources.sql` adds `village_location_sources`, which records the source, retrieval date and a note, and fills in the five seed villages.

- Provenance has its own table because `edit_requests.base_hash` hashes the whole `villages` row. A new column there would make every pending UPDATE proposal look stale.
- It stores the cited coordinates too, so a citation applies only while the published coordinates still match it. Editing a location through the review workflow therefore drops the old citation automatically, and the page says no source is recorded.
- V7 only fills villages whose name and governorate still match the seed and whose latitude and longitude are both empty.
- A pending UPDATE proposal on a village V7 fills returns 409 on approval and must be resubmitted. This is deliberate: its draft has empty coordinates, so approving it would erase the new location. Proposals on other villages are unaffected.

**Coordinate sources.** Retrieved 2026-11-01 from OpenStreetMap place nodes, rounded to six decimals, and compared with the Wikidata item each node links to. OpenStreetMap data is © OpenStreetMap contributors, [ODbL](https://www.openstreetmap.org/copyright).

| Village | Latitude, longitude | OSM node | Wikidata | Difference |
| --- | --- | --- | --- | --- |
| Sebastia | 32.275813, 35.195212 | [432172454](https://www.openstreetmap.org/node/432172454) | Q2918480 | 1.51 km (the Wikidata value is rounded to the arc-minute) |
| Battir | 31.725431, 35.135404 | [431635457](https://www.openstreetmap.org/node/431635457) | Q2915285 | 0.14 km |
| Beit Furik | 32.179144, 35.334947 | [332778921](https://www.openstreetmap.org/node/332778921) | Q246369 | 0.28 km |
| Burqin | 32.456136, 35.260663 | [332784993](https://www.openstreetmap.org/node/332784993) | Q286871 | 0.07 km |
| Deir Istiya | 32.129125, 35.140875 | [333122688](https://www.openstreetmap.org/node/333122688) | Q5252508 | 0.18 km |

These points are each place's mapped centre, not a surveyed boundary.

**Missing coordinates.** A locality without both coordinates stays in the list/search with no guessed point. Leaflet markers require a matching verified source. Coordinates changed through review remain recorded but need separate source verification before a marker is shown. Legacy API location-availability fields still describe coordinate completeness; the verified count is separate.

**Distances.** Great-circle (straight-line) Haversine distance using a mean Earth radius of 6371.0088 km, calculated in Java in `GeoDistance`. PostGIS is not needed at this data size. Road distance will be longer.

### Run

Create `.env` from `.env.example`, then:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-local.ps1
```

Open <http://localhost:8081/>. The local runner checks `.env` for a loopback development database. Flyway installs pending schema migrations through V20 (typed proposals, trigram search indexes, extended locality metadata, cultural heritage, and region key indexes) on application startup; it does not import the starter JSON. Review the separate importer preview/apply instructions before adding data. If port 8081 already has your running application, the test runner preserves it and uses a disposable application on another port.

Active administrators can use `/admin.html` for database statistics, user and
contribution management, quality signals and audit history. See
[the administration guide](docs/ADMINISTRATION.md) for V14, API contracts,
concurrency protection and isolated verification. The legacy account/review
page remains available. Normal application startup applies any pending Flyway
migrations through V20; tests use only their own disposable database.

For an existing local Admin, use the [secure email/password reset procedure](docs/LOCAL_ADMIN_RESET_AR.md).
Bootstrap settings only create the initial Admin and never reset an existing
account. See [Java 25 / VS Code diagnostics](docs/JAVA_DIAGNOSTICS.md) if the IDE
still uses an older project language level.

### Test

`test-local.ps1` starts a disposable PostgreSQL cluster under `target/` and never uses `.env`. Pass `-PostgresBin` if PostgreSQL is not at the default `...\PostgreSQL\18\bin`.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -PostgresBin 'C:\Program Files\PostgreSQL\16\bin'
```

Browser checks also need Node.js on `PATH`, Microsoft Edge, and the Playwright driver in the ignored `target/` folder. `-BrowserTests` blocks all external requests, so it also tests base map failure. Set `QARYATI_BROWSER_REAL_TILES=1` to add a check against the real base map, including that no Hebrew label is rendered, and `QARYATI_BROWSER_CHANNEL=chrome` to use Chrome. With `axe-core` installed as below, every page is also audited at 390, 768 and 1440 pixels wide against WCAG 2.2 AA rules, and the run fails on any finding. An automated audit finds only part of what a person would, so it does not replace testing with a screen reader.

```powershell
New-Item -ItemType Directory -Force target\browser-qa
Push-Location target\browser-qa
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
npm install playwright axe-core --no-audit --no-fund --ignore-scripts
Pop-Location
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests
```

Screenshots are written to `target/browser-results/`, with one per page and width under `design/`.
