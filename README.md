
## The website

Run the application and open <http://localhost:8081/>. Every feature is reachable from the shared navigation, which [`js/site.js`](src/main/resources/static/js/site.js) adds to each page together with the header, search box, mobile menu and footer. [`css/site.css`](src/main/resources/static/css/site.css) holds the shared design. There is no frontend server or framework: Spring Boot serves the static pages.

| Navigation | Page | What it does |
| --- | --- | --- |
| الرئيسية | `/` | Introduction, search, links to each feature and a summary of recorded data |
| استكشف القرى | `/villages.html` | Debounced search, governorate filter, sorting and pagination. The search stays in the address, so links and the back button restore it |
| الخريطة | `/map.html` | Interactive map (below) |
| مقارنة القرى | `/compare.html` | Two villages side by side (below) |
| المفضلة | `/favorites.html` | Saved villages (below) |
| الإحصائيات | `/statistics.html` | Dashboard of recorded data (below) |
| حسابي | `/review.html#accountSection` | Register, log in, log out |
| اقتراح تعديل | `/review.html#editorSection` | Proposal form for EDITOR and ADMIN; other visitors see what they need |
| مراجعة الطلبات | `/review.html#reviewSection` | VERIFIER and ADMIN only |
| الإدارة | `/review.html#adminSection` | ADMIN only |

Each village card and profile links to the profile, the map, the comparison and the favorites button.

**Sessions.** The bearer token is kept in `sessionStorage`, so a login survives moving between pages and refreshing, but only in that tab, and it ends when the tab closes or on logout. This was a deliberate change from keeping it in `review.html` memory, which logged users out on every page change. The cost is that a script running on the page could read the token, so server text is rendered through `textContent`, and all scripts are served by this application. The stored role only chooses which navigation links to show and is rechecked against `/auth/me` on each page. The backend authorizes every request, and a token rejected with 401 clears the session.

**Village data.** Migration `V8__documented_village_records.sql` adds population, history, landmark and agriculture records for the five seed villages, read on 2026-11-02 from pinned Wikipedia revisions. Those pages attribute the figures to the original censuses named in each record's notes, so treat Wikipedia as the citation trail rather than the primary source. Beit Furik has no landmark and no village has facilities yet, because the pages did not document them clearly; those sections stay empty rather than being filled with guesses. V8 touches only related tables, so pending edit proposals stay valid, and it skips a village whose name or governorate has changed.

**Comparison.** Uses the existing public `/villages` and `/villages/{id}/profile` endpoints, so it has no API of its own. `/compare.html?a=1&b=2` opens a pair directly, and `?a=1` preselects the first village. A village cannot be compared with itself. Missing values read "لا تتوفر معلومات موثقة". When the latest population records come from different years, a note says the numbers cannot be compared directly.

**Favorites.** Stored in this browser's `localStorage` under `qaryati.favorites.v1` as village IDs and Arabic names, with no database table. They do not follow an account or sync between devices, and clearing browser data removes them. Malformed stored data is ignored. If storage is unavailable, favorites last only until the page is left, and the page says so. The page reads current names from the server, and says when a saved village no longer exists.

**Statistics.** `GET /api/v1/statistics/overview` aggregates the database in SQL within one read-only snapshot. The numbers describe the records in Qaryati, not all Palestinian villages, and the page says so. A village counts as located only with both coordinates, as on the map. "Sources" counts the rows of `sources`, including location citations. A population trend is offered only for a village with records from at least two different years, on an axis starting at zero. Charts are plain HTML and SVG with no chart library, and their numbers are also available as tables.

**History timeline.** The village profile sorts `history` events by `eventYear` and can reverse the order. Only a year is stored, so nothing more precise is shown, and negative years read as BC ("ق.م"). Events without a year stay in a separate group at the end, labelled "تاريخ غير محدد", because their position would otherwise imply a date. Long descriptions collapse with a "عرض المزيد" button.

**Search.** `/villages/search` now treats أ/إ/آ/ا, ى/ي and ة/ه as equal and `%` and `_` as plain text, matching the map.

## Interactive village map

`/map.html` (Arabic title **خريطة القرى الفلسطينية**, navigation label **الخريطة**) shows villages as markers on a base map with Arabic labels. Visitors can zoom and pan, search in Arabic or English, filter by governorate, open a popup and the full profile, and discover nearby villages within a chosen radius. Every village card links to the map, as does the profile of any village with a location, and `/map.html?village={id}` opens a village directly.

**How it works.** [`js/map.js`](src/main/resources/static/js/map.js) uses [Leaflet](https://leafletjs.com/) 1.9.4 for markers, popups and controls. The libraries are served from this application under `static/js/vendor` and `static/css/vendor`, each with its licence, and no API key is needed. Only the base map data comes from outside, and no geocoding happens while the page runs. If the base map fails or WebGL is unavailable, a notice appears below the map and the markers and list keep working. The endpoints are in [docs/API.md](docs/API.md).

**Base map.** OpenFreeMap vector tiles (free, no key or registration, attribution required, no uptime guarantee), drawn by MapLibre GL 5.24.0 through the `maplibre-gl-leaflet` 0.1.4 bridge. These add about 1.2 MB, loaded on this page only, plus `mapbox-gl-rtl-text` 0.3.0 for joined Arabic letters. Raster OpenStreetMap tiles were rejected because they show Hebrew labels across the West Bank, and CARTO because it now requires an API key. `useArabicLabels` in `map.js` shows each OSM feature's `name:ar`, falling back to `name:latin`, and hides the `label_state` region layer. Labels are therefore only as complete as OSM's Arabic names.

**Settlement labels.** The map hides the names of Israeli settlements and outposts. Only labels are hidden: tiles do not identify which buildings and roads belong to a settlement, so those shapes remain, unnamed. Tiles have no settlement tag either, so `js/map-hidden-places.js` lists the OSM names to hide. `scripts/build-settlement-labels.mjs` generates it from three rules: the OSM place links to a Wikidata item that is an instance of Israeli settlement or outpost; or it has a Hebrew name and lies in the West Bank area outside OSM's Israel relation; or it is in the `include` list of `scripts/settlement-labels-manual.json`. Places in that file's `exclude` list are kept. A Hebrew name is not enough on its own, because Silwan, Sheikh Jarrah and the Samaritan village Kiryat Luza also have Hebrew OSM names. The list is a snapshot, so new or renamed places need a rerun of the script, followed by a review of its output. Because POIs and minor streets inside a settlement cannot be identified, those label layers are hidden across the whole map.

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

**Missing coordinates.** A village without both coordinates stays in the list and search results, labelled as having no documented location. It gets no marker and no distance, and nothing is estimated. Locations added through the review workflow appear on the map with a note that no source is recorded.

**Distances.** Great-circle (straight-line) Haversine distance using a mean Earth radius of 6371.0088 km, calculated in Java in `GeoDistance`. PostGIS is not needed at this data size. Road distance will be longer.

### Run

Create `.env` from `.env.example`, then:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-local.ps1
```

Open <http://localhost:8081/>. Flyway applies V7 on startup to whichever database `DB_URL` names, including a shared one, so check `.env` first.

### Test

`test-local.ps1` starts a disposable PostgreSQL cluster under `target/` and never uses `.env`. Pass `-PostgresBin` if PostgreSQL is not at the default `...\PostgreSQL\18\bin`.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -PostgresBin 'C:\Program Files\PostgreSQL\16\bin'
```

Browser checks also need Node.js on `PATH`, Microsoft Edge, and the Playwright driver in the ignored `target/` folder. `-BrowserTests` blocks all external requests, so it also tests base map failure. Set `QARYATI_BROWSER_REAL_TILES=1` to add a check against the real base map, including that no Hebrew label is rendered.

```powershell
New-Item -ItemType Directory -Force target\browser-qa
Push-Location target\browser-qa
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
npm install playwright --no-audit --no-fund --ignore-scripts
Pop-Location
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1 -BrowserTests
```

Screenshots are written to `target/browser-results/`.
