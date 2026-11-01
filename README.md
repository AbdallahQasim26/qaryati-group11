
## Interactive village map

`/map.html` (Arabic title **خريطة القرى الفلسطينية**, navigation label **استكشف الخريطة**) shows villages as markers on a base map with Arabic labels. Visitors can zoom and pan, search in Arabic or English, filter by governorate, open a popup and the full profile, and discover nearby villages within a chosen radius. Every village card links to the map, as does the profile of any village with a location, and `/map.html?village={id}` opens a village directly.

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

Open <http://localhost:8081/map.html>. Flyway applies V7 on startup to whichever database `DB_URL` names, including a shared one, so check `.env` first.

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
