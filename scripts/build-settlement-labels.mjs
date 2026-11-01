// Regenerates src/main/resources/static/js/map-hidden-places.js. Run by hand when refreshing the data:
//   node scripts/build-settlement-labels.mjs
// Base map tiles carry no "settlement" tag, so labels can only be hidden by their OSM name.
// A name's script alone is not enough: Silwan, Sheikh Jarrah and Kiryat Luza also have Hebrew OSM names.
// A place is hidden when any of these holds, unless settlement-labels-manual.json excludes it:
//   1. Its OSM wikidata link is an instance of Israeli settlement or outpost.
//   2. It has a Hebrew name and lies in the West Bank area, outside OSM's Israel relation.
//   3. It is listed under "include" in settlement-labels-manual.json.
import {writeFileSync, readFileSync} from 'node:fs';
import {resolve, dirname} from 'node:path';
import {fileURLToPath} from 'node:url';
import {setTimeout as pause} from 'node:timers/promises';

const workspace = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const userAgent = 'Qaryati-Group11-university-project/1.0 (https://github.com/AbdallahQasim26/qaryati-group11)';
const SETTLEMENT = 'Q582706', OUTPOST = 'Q2908791';
const ISRAEL_RELATION = 'R1473946', PALESTINE_RELATION = 'R1703814';
const AREA = '31.20,34.20,33.40,36.00'; // West Bank, East Jerusalem and the Golan, for Wikidata matches.
const WEST_BANK = {south: 31.2, north: 32.6, west: 34.85, east: 35.62};
const HEBREW_FIRST = /^[‎‏\s]*[֐-׿]/;
const output = resolve(workspace, 'src/main/resources/static/js/map-hidden-places.js');
const manual = JSON.parse(readFileSync(resolve(workspace, 'scripts/settlement-labels-manual.json'), 'utf8'));

async function withRetries(action) {
    for (let wait = 20000; ; wait *= 2) {
        try { return await action(); } catch (error) {
            if (wait > 80000) throw error;
            console.error('Retrying after: ' + error.message);
            await pause(wait);
        }
    }
}
async function fetchJson(url, options = {}) {
    return withRetries(async () => {
        const response = await fetch(url, {...options, headers: {'User-Agent': userAgent, ...options.headers}});
        if (!response.ok) throw Error(new URL(url).hostname + ' ' + response.status);
        return response.json();
    });
}
/** Of the given Wikidata ids, returns those whose "instance of" (P31) is a settlement or outpost. */
async function settlementItems(ids) {
    const found = new Set();
    for (let start = 0; start < ids.length; start += 50) {
        const body = await fetchJson('https://www.wikidata.org/w/api.php?action=wbgetentities&props=claims&format=json&ids=' + ids.slice(start, start + 50).join('|'));
        for (const [id, entity] of Object.entries(body.entities)) {
            const classes = (entity.claims?.P31 || []).map(claim => claim.mainsnak.datavalue?.value.id);
            if (classes.includes(SETTLEMENT) || classes.includes(OUTPOST)) found.add(id);
        }
        await pause(200);
    }
    return found;
}
async function osmPlaces() {
    const query = `[out:json][timeout:120];node(${AREA})["place"~"^(city|town|village|hamlet|suburb|quarter|neighbourhood|isolated_dwelling|locality|farm)$"]["name"];out body;`;
    const body = await fetchJson('https://overpass-api.de/api/interpreter', {method: 'POST', headers: {'Content-Type': 'application/x-www-form-urlencoded'}, body: 'data=' + encodeURIComponent(query)});
    return body.elements;
}
async function polygons(relation) {
    const body = await fetchJson(`https://nominatim.openstreetmap.org/lookup?osm_ids=${relation}&format=geojson&polygon_geojson=1`);
    const geometry = body.features[0].geometry;
    return geometry.type === 'Polygon' ? [geometry.coordinates] : geometry.coordinates;
}
function inRing([x, y], ring) {
    let inside = false;
    for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
        const [xi, yi] = ring[i], [xj, yj] = ring[j];
        if ((yi > y) !== (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside;
    }
    return inside;
}
const inPolygons = (shapes, point) => shapes.some(rings => inRing(point, rings[0]) && !rings.slice(1).some(hole => inRing(point, hole)));

const places = await osmPlaces();
const items = await settlementItems([...new Set(places.map(place => place.tags.wikidata).filter(id => /^Q\d+$/.test(id || '')))]);
const israel = await polygons(ISRAEL_RELATION);
await pause(1100);
const palestine = await polygons(PALESTINE_RELATION);

const byWikidata = places.filter(place => items.has(place.tags.wikidata));
const byLocation = places.filter(({tags, lat, lon}) => HEBREW_FIRST.test(tags.name)
        && lat > WEST_BANK.south && lat < WEST_BANK.north && lon > WEST_BANK.west && lon < WEST_BANK.east
        && !inPolygons(israel, [lon, lat]));
const excluded = new Set(Object.keys(manual.exclude));
const names = new Set([...byWikidata, ...byLocation].map(place => place.tags.name).filter(name => !excluded.has(name)));
Object.keys(manual.include).forEach(name => names.add(name));
const sorted = [...names].sort();

writeFileSync(output, `'use strict';
// Generated by scripts/build-settlement-labels.mjs on ${new Date().toISOString().slice(0, 10)}. Do not edit by hand.
// OSM names of Israeli settlements and outposts. Data (c) OpenStreetMap contributors (ODbL), Wikidata (CC0).
const HIDDEN_PLACE_NAMES = ${JSON.stringify(sorted).replaceAll('","', '",\n"')};
`);
console.log(`OSM places ${places.length}; by Wikidata ${byWikidata.length}; by location ${byLocation.length}; manual include ${Object.keys(manual.include).length}, exclude ${excluded.size}; names written ${sorted.length}`);
for (const place of places.filter(place => names.has(place.tags.name) && inPolygons(palestine, [place.lon, place.lat]))) {
    console.log(`Review, inside the Palestinian relation: ${place.tags.name} | ${place.tags['name:en'] || '-'} | ${place.lat.toFixed(3)},${place.lon.toFixed(3)}`);
}
for (const place of places.filter(place => names.has(place.tags.name) && !byWikidata.includes(place) && !byLocation.includes(place))) {
    console.log(`Same name elsewhere, label also hidden: ${place.tags.name} | ${place.tags['name:en'] || '-'} | ${place.lat.toFixed(3)},${place.lon.toFixed(3)}`);
}
