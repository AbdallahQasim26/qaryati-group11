// Optional release checks against the runner's disposable database only.
// Install the test-only driver under ignored target/: see README.md.
import assert from 'node:assert/strict';
import {createServer} from 'node:net';
import {spawn} from 'node:child_process';
import {createWriteStream, existsSync, readFileSync, mkdirSync} from 'node:fs';
import {resolve, dirname, join} from 'node:path';
import {fileURLToPath, pathToFileURL} from 'node:url';
import {once} from 'node:events';
import {randomBytes} from 'node:crypto';
import {setTimeout as pause} from 'node:timers/promises';
import {milestoneChecks} from './milestone-browser-checks.mjs';

const workspace = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const driver = join(workspace, 'target/browser-qa/node_modules/playwright/index.mjs');
const database = process.env.QARYATI_TEST_DB_URL || '';
const dataDirectory = process.env.QARYATI_TEST_DATA_DIR || '';
const runId = process.env.QARYATI_TEST_RUN_ID || '';
if (!/^jdbc:postgresql:\/\/127\.0\.0\.1:\d+\/qaryati_test_db$/.test(database)
        || !/^[a-f0-9]{32}$/.test(runId)
        || resolve(dataDirectory) !== resolve(workspace, 'target', 'postgres-test-' + runId, 'data')
        || readFileSync(join(dirname(dataDirectory), 'test-run.id'), 'ascii').trim() !== runId) {
    throw Error('Use scripts/test-local.ps1 -BrowserTests; arbitrary database targets are refused.');
}
if (!existsSync(driver)) throw Error('Install the optional Playwright driver under target/browser-qa first.');
const {chromium} = await import(pathToFileURL(driver).href);
const results = join(workspace, 'target/browser-results'); mkdirSync(results, {recursive:true});
const reservation = createServer(); reservation.listen(0, '127.0.0.1'); await once(reservation, 'listening');
const port = reservation.address().port; await new Promise(resolve => reservation.close(resolve));
const base = 'http://127.0.0.1:' + port;
const password = randomBytes(24).toString('base64url'); // Never logged or written to an artifact.
const adminEmail = 'browser-admin-' + runId + '@example.test';
const childEnv = Object.fromEntries(Object.entries(process.env).filter(([key]) => !key.startsWith('SPRING_')
    && !['JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS'].includes(key)));
Object.assign(childEnv, {DB_URL:database, DB_USER:'qaryati_test', DB_PASSWORD:'',
    APP_BOOTSTRAP_ADMIN_EMAIL:adminEmail, APP_BOOTSTRAP_ADMIN_PASSWORD:password});
const appLog = createWriteStream(join(results, 'application.log'));
const app = spawn('java', ['-jar', join(workspace, 'target/qaryati-0.0.1-SNAPSHOT.jar'),
    '--server.address=127.0.0.1', '--server.port=' + port, '--debug=false',
    '--spring.datasource.url=' + database, '--spring.datasource.username=qaryati_test', '--spring.datasource.password=',
    '--app.bootstrap.enabled=true', '--logging.level.root=WARN', '--logging.level.org.springframework=WARN'],
    {cwd:workspace,env:childEnv,windowsHide:true,stdio:['ignore','pipe','pipe']});
app.stdout.pipe(appLog, {end:false}); app.stderr.pipe(appLog, {end:false});
let browser, phase = 'application startup', passed = 0;
const runtimeErrors = [], unexpectedResponses = [], unexpectedConsole = [];
async function check(name, action) { phase = name; await action(); passed++; console.log('PASS: ' + name); }
async function until(action, message) {
    const end = Date.now() + 15000;
    while (Date.now() < end) { if (await action()) return; await pause(100); }
    throw Error(message);
}
async function api(path, method='GET', body, token) {
    const response = await fetch(base + path, {method, headers:{'Content-Type':'application/json',
        ...(token ? {Authorization:'Bearer ' + token} : {})}, body:body === undefined ? undefined : JSON.stringify(body)});
    assert.ok(response.ok, 'API response status: ' + response.status);
    return response.status === 204 ? {} : response.json();
}
async function newPage({allowTiles = false} = {}) {
    const context = await browser.newContext({viewport:{width:1280,height:900},locale:'ar',serviceWorkers:'block'});
    // The test never navigates to external destinations or uses a real browser profile.
    await context.route('**/*', route => {
        const url = new URL(route.request().url());
        return url.origin === base || (allowTiles && url.origin === 'https://tiles.openfreemap.org') ? route.continue() : route.abort();
    });
    const page = await context.newPage(); page.setDefaultTimeout(15000);
    page.on('pageerror', () => runtimeErrors.push(phase));
    page.on('console', message => { if (message.type() === 'error' && !message.text().startsWith('Failed to load resource:')) unexpectedConsole.push(phase); });
    page.on('response', response => {
        if (response.status() < 400) return;
        const path = new URL(response.url()).pathname;
        const expected = (phase === 'missing profiles' && path.endsWith('/999999/profile') && response.status() === 404)
            || (phase === 'map API and network failures' && path === '/api/v1/villages/map' && response.status() === 500)
            || (phase === 'role revocation and draft clearing' && path === '/api/v1/edit-requests/mine' && response.status() === 401)
            || (phase === 'invalid login feedback' && path === '/api/v1/auth/login' && response.status() === 401);
        if (!expected) unexpectedResponses.push({phase,path,status:response.status()});
    });
    return page;
}
async function assertPopupOnSelectedMarker(page) {
    await pause(800); // Let any pan or zoom animation finish before measuring.
    const marker = await page.locator('.leaflet-marker-icon.is-selected').boundingBox();
    const tip = await page.locator('.leaflet-popup-tip-container').boundingBox();
    const popup = await page.locator('.leaflet-popup').boundingBox();
    const frame = await page.locator('#map').boundingBox();
    assert.ok(Math.abs((tip.x + tip.width / 2) - (marker.x + marker.width / 2)) < 8, 'Popup is horizontally away from its marker');
    assert.ok(Math.abs((tip.y + tip.height) - marker.y) < 20, 'Popup is vertically away from its marker');
    assert.ok(popup.y >= frame.y && popup.x >= frame.x && popup.x + popup.width <= frame.x + frame.width, 'Popup is clipped by the map');
    assert.ok(marker.y + marker.height <= frame.y + frame.height, 'Selected marker is outside the map');
}
async function login(page, email) {
    await page.goto(base + '/review.html');
    await page.locator('#loginForm [name=email]').fill(email);
    await page.locator('#loginForm [name=password]').fill(password);
    await page.locator('#loginForm button').click();
    await page.locator('#loginForm').waitFor({state:'hidden'});
}
async function register(page, name) {
    await page.goto(base + '/review.html');
    const email = name + '-' + runId + '@example.test';
    await page.locator('#registerForm [name=displayName]').fill('مستخدم اختبار ' + name);
    await page.locator('#registerForm [name=email]').fill(email);
    await page.locator('#registerForm [name=password]').fill(password);
    const created = page.waitForResponse(r => r.url().endsWith('/api/v1/auth/register') && r.request().method() === 'POST');
    await page.locator('#registerForm button').click();
    const response = await created; assert.equal(response.status(), 201);
    const user = await response.json(); assert.equal(user.role, 'VISITOR');
    return {...user,email};
}
async function setRole(page, id, role) {
    await page.locator('#roleForm [name=userId]').fill(String(id));
    await page.locator('#roleForm [name=role]').selectOption(role);
    const changed = page.waitForResponse(r => r.url().endsWith('/users/' + id + '/role'));
    await page.locator('#roleForm button').click(); assert.equal((await changed).status(), 200);
}
async function submit(page, name) {
    await page.locator('#editForm [name=nameAr]').fill(name);
    await page.locator('#editForm [name=nameEn]').fill('Synthetic browser fixture');
    await page.locator('#editForm [name=governorate]').fill('Test');
    await page.locator('#editForm [name=latitude]').fill('31.5');
    await page.locator('#editForm [name=longitude]').fill('35.25');
    const created = page.waitForResponse(r => r.url().endsWith('/api/v1/edit-requests') && r.request().method() === 'POST');
    await page.locator('#editForm button[type=submit], #editForm > button').click();
    const response = await created; assert.equal(response.status(), 201);
    return (await response.json()).id;
}
async function review(page, id, decision) {
    await page.locator('#reloadPending').click();
    const item = page.locator('#pendingList .item').filter({hasText:'#' + id + ' —'});
    await item.getByRole('button', {name:'عرض التفاصيل والمقارنة'}).click();
    await item.locator('table').waitFor();
    if (decision === 'REJECTED') {
        await item.getByRole('button', {name:'رفض مع السبب'}).click();
        await until(async () => (await page.locator('#message').textContent()).includes('اكتب سبب الرفض'), 'Missing rejection validation');
    }
    await item.locator('textarea').fill('سبب أو ملاحظة مراجعة اختبار آلي');
    const saved = page.waitForResponse(r => r.url().endsWith('/edit-requests/' + id + '/review'));
    await item.getByRole('button', {name:decision === 'APPROVED' ? 'موافقة ونشر' : 'رفض مع السبب'}).click();
    const response = await saved; assert.equal(response.status(), 200);
    assert.equal((await response.json()).status, decision);
}
try {
    const deadline = Date.now() + 45000;
    let ready = false;
    while (Date.now() < deadline) {
        if (app.exitCode !== null) throw Error('Application exited during startup');
        try { const response = await fetch(base + '/api/v1/villages'); if (response.ok) { ready = true; break; } } catch {}
        await pause(200);
    }
    assert.ok(ready, 'Application startup timeout');
    browser = await chromium.launch({channel:'msedge',headless:true,chromiumSandbox:true});
    const publicPage = await newPage();
    await check('public search filters sorting and navigation', async () => {
        await publicPage.goto(base); await until(async () => await publicPage.locator('#cards .card').count() === 5, 'Expected five villages');
        assert.equal(await publicPage.locator('html').getAttribute('dir'), 'rtl');
        await publicPage.locator('#name').fill('سبسطية'); await publicPage.locator('#searchForm button[type=submit]').click();
        await until(async () => await publicPage.locator('#cards .card').count() === 1, 'Arabic search');
        await publicPage.locator('#name').fill('Battir'); await publicPage.locator('#searchForm button[type=submit]').click();
        await until(async () => (await publicPage.locator('#cards .card').textContent()).includes('Battir'), 'English search');
        await publicPage.locator('#name').fill(''); await publicPage.locator('#governorate').selectOption('Nablus');
        await publicPage.locator('#searchForm button[type=submit]').click(); await until(async () => await publicPage.locator('#cards .card').count() === 2, 'Governorate filter');
        await publicPage.locator('#governorate').selectOption(''); await publicPage.locator('#sortBy').selectOption('nameEn');
        await publicPage.locator('#searchForm button[type=submit]').click(); await until(async () => await publicPage.locator('#cards .card').count() === 5, 'Reset search');
        assert.ok((await publicPage.locator('#cards .card').first().textContent()).includes('Battir'));
        await publicPage.locator('#cards .card').first().getByRole('link', {name:'الملف الكامل'}).click();
        await publicPage.locator('#profile').waitFor({state:'visible'}); assert.ok((await publicPage.locator('#summary').textContent()).includes('Battir'));
    });
    await check('mobile RTL layout and missing information', async () => {
        await publicPage.setViewportSize({width:375,height:812});
        assert.ok(await publicPage.locator('.empty').count() > 0);
        assert.ok(await publicPage.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await publicPage.screenshot({path:join(results,'profile-mobile.png'),fullPage:true});
    });
    await check('untrusted text and unsafe citation URLs remain inert', async () => {
        const fixture = await api('/api/v1/villages/1/profile');
        fixture.nameOrigin = '<img src=x onerror="globalThis.qaryatiXss=true">';
        fixture.sources = [{id:1,title:'<script>globalThis.qaryatiXss=true</script>',url:'javascript:globalThis.qaryatiXss=true'}];
        const pattern = '**/api/v1/villages/1/profile';
        await publicPage.route(pattern, route => route.fulfill({json:fixture}));
        await publicPage.goto(base + '/village.html?id=1'); await publicPage.locator('#profile').waitFor({state:'visible'});
        assert.ok((await publicPage.locator('#summary').textContent()).includes('<img'));
        assert.equal(await publicPage.locator('#summary img').count(), 0);
        assert.equal(await publicPage.locator('a[href^="javascript:"]').count(), 0);
        assert.equal(await publicPage.evaluate(() => globalThis.qaryatiXss), undefined);
        await publicPage.unroute(pattern);
    });
    await check('missing profiles', async () => {
        await publicPage.goto(base + '/village.html?id=invalid'); assert.ok((await publicPage.locator('#message').textContent()).includes('غير صالح'));
        await publicPage.goto(base + '/village.html?id=999999'); await until(async () => (await publicPage.locator('#message').textContent()).includes('غير موجودة'), 'Missing village message');
    });
    const mapPage = await newPage();
    const markers = mapPage.locator('.leaflet-marker-icon');
    const mapStatus = () => mapPage.locator('#status').textContent();
    await check('map page navigation and five sourced markers', async () => {
        await mapPage.goto(base); await mapPage.getByRole('link', {name:'استكشف الخريطة'}).first().click();
        await mapPage.waitForURL('**/map.html');
        assert.equal(await mapPage.locator('h1').textContent(), 'خريطة القرى الفلسطينية');
        assert.equal(await mapPage.locator('#search').getAttribute('placeholder'), 'ابحث عن قرية...');
        await until(async () => await markers.count() === 5, 'Expected five markers');
        assert.equal(await mapPage.locator('#villageList .village-item').count(), 5);
        assert.equal(await mapPage.locator('#map').evaluate(node => getComputedStyle(node).direction), 'ltr');
    });
    await check('map stays usable when tiles are blocked', async () => {
        // newPage aborts every external request, so all tile requests fail here.
        await until(() => mapPage.locator('#tileNotice').isVisible(), 'Missing tile failure notice');
        assert.equal(await markers.count(), 5);
    });
    await check('marker click shows popup details and nearby villages', async () => {
        await mapPage.locator('.leaflet-marker-icon[title="سبسطية"]').click();
        await mapPage.locator('.leaflet-popup-content').waitFor();
        assert.ok((await mapPage.locator('.leaflet-popup-content').textContent()).includes('Sebastia'));
        assert.ok((await mapPage.locator('#detailFacts').textContent()).includes('32.275813'));
        assert.ok((await mapPage.locator('#detailLocation').textContent()).includes('OpenStreetMap'));
        assert.match(await mapPage.locator('#detailLocation a').getAttribute('href'), /^https:\/\/www\.openstreetmap\.org\/node\/\d+$/);
        assert.equal(await mapPage.locator('#detailLocation a').getAttribute('rel'), 'noopener noreferrer');
        assert.ok(mapPage.url().includes('village='));
        await until(async () => await mapPage.locator('#nearbyList .village-item').count() === 2, 'Expected two nearby villages at 20 km');
        assert.equal(await mapPage.locator('.leaflet-marker-icon.is-selected').count(), 1);
        assert.equal(await mapPage.locator('.leaflet-marker-icon.is-nearby').count(), 2);
        assert.equal(await mapPage.locator('path.leaflet-interactive, .leaflet-overlay-pane path').count(), 1);
    });
    await check('nearby radius and nearby navigation', async () => {
        await mapPage.locator('#radius').selectOption('100');
        await until(async () => await mapPage.locator('#nearbyList .village-item').count() === 4, 'Expected four villages at 100 km');
        await mapPage.locator('#radius').selectOption('5');
        await until(async () => (await mapPage.locator('#nearbyStatus').textContent()).includes('لا توجد قرى'), 'Expected nearby empty state');
        await mapPage.locator('#radius').selectOption('20');
        await until(async () => await mapPage.locator('#nearbyList .village-item').count() === 2, 'Expected nearby results');
        await mapPage.locator('#nearbyList .village-item').first().click();
        await until(async () => (await mapPage.locator('#detailName').textContent()) !== 'سبسطية', 'Nearby selection');
    });
    await check('map search and governorate filter update markers without reload', async () => {
        await mapPage.evaluate(() => { globalThis.qaryatiSamePage = true; });
        await mapPage.locator('#search').fill('Battir');
        await until(async () => await markers.count() === 1, 'English map search');
        await mapPage.locator('#search').fill('برقين');
        await until(async () => await markers.count() === 1 && (await mapPage.locator('#villageList').textContent()).includes('برقين'), 'Arabic map search');
        await mapPage.locator('#search').fill('لا-توجد-قرية');
        await until(async () => await markers.count() === 0 && (await mapStatus()).includes('لا توجد قرى'), 'Map empty state');
        await mapPage.locator('#resetFilters').click();
        await until(async () => await markers.count() === 5, 'Map reset');
        assert.ok((await mapPage.locator('#governorate option').allTextContents()).includes('نابلس'));
        await mapPage.locator('#governorate').selectOption('Nablus');
        await until(async () => await markers.count() === 2, 'Governorate marker filter');
        assert.equal(await mapPage.evaluate(() => globalThis.qaryatiSamePage), true);
    });
    await check('list selection focuses marker and popup links to the profile', async () => {
        await mapPage.locator('#resetFilters').click(); await until(async () => await markers.count() === 5, 'Map reset');
        await mapPage.locator('#villageList .village-item', {hasText:'بتير'}).click();
        await until(async () => (await mapPage.locator('.leaflet-popup-content').textContent().catch(() => '')).includes('Battir'), 'List popup');
        await assertPopupOnSelectedMarker(mapPage);
        await mapPage.locator('.leaflet-popup-content a').click();
        await mapPage.locator('#profile').waitFor({state:'visible'});
        assert.ok((await mapPage.locator('#summary').textContent()).includes('Battir'));
        assert.ok((await mapPage.locator('#locationInfo').textContent()).includes('OpenStreetMap'));
        await mapPage.getByRole('link', {name:'عرض القرية على الخريطة'}).click();
        await mapPage.waitForURL('**/map.html?village=*');
        await until(async () => (await mapPage.locator('#detailName').textContent()) === 'بتير', 'Profile deep link');
    });
    await check('keyboard can open a marker', async () => {
        const marker = mapPage.locator('.leaflet-marker-icon[title="برقين"]');
        await marker.focus(); await mapPage.keyboard.press('Enter');
        await until(async () => (await mapPage.locator('#detailName').textContent()) === 'برقين', 'Keyboard marker selection');
    });
    await check('villages without coordinates stay listed with an explanation', async () => {
        const body = await api('/api/v1/villages/map');
        body.villages.push({id:987654,nameAr:'قرية بلا موقع اختبارية',nameEn:null,governorate:'Test',locationAvailable:false,latitude:null,longitude:null,profileUrl:'/village.html?id=987654',locationSource:null});
        body.total = 6;
        await mapPage.route('**/api/v1/villages/map?*', route => route.fulfill({json:body}));
        await mapPage.goto(base + '/map.html');
        await until(async () => await mapPage.locator('#villageList .village-item').count() === 6, 'Unlocated village listed');
        assert.equal(await markers.count(), 5);
        await mapPage.locator('#villageList .village-item', {hasText:'قرية بلا موقع'}).click();
        assert.ok((await mapPage.locator('#detailLocation').textContent()).includes('لم يتوفر موقع موثق'));
        assert.equal(await mapPage.locator('#nearbySection').isVisible(), false);
        await mapPage.unroute('**/api/v1/villages/map?*');
    });
    await check('untrusted map text remains inert', async () => {
        const body = await api('/api/v1/villages/map');
        const payload = '<img src=x onerror="globalThis.qaryatiMapXss=true">';
        body.villages[0] = {...body.villages[0], nameAr:payload, nameEn:payload, governorate:payload,
            locationSource:{title:payload,publisher:null,url:'javascript:globalThis.qaryatiMapXss=true',retrievedOn:null,note:null}};
        await mapPage.route('**/api/v1/villages/map?*', route => route.fulfill({json:body}));
        await mapPage.goto(base + '/map.html');
        await mapPage.locator('#villageList .village-item').first().waitFor();
        await mapPage.locator('#villageList .village-item').first().click();
        await mapPage.locator('.leaflet-popup-content').waitFor();
        assert.ok((await mapPage.locator('.leaflet-popup-content').textContent()).includes('<img'));
        assert.equal(await mapPage.locator('.leaflet-popup-content img, #details img, #villageList img, #governorate img').count(), 0);
        assert.equal(await mapPage.locator('a[href^="javascript:"]').count(), 0);
        assert.equal(await mapPage.evaluate(() => globalThis.qaryatiMapXss), undefined);
        await mapPage.unroute('**/api/v1/villages/map?*');
    });
    await check('map API and network failures', async () => {
        await mapPage.route('**/api/v1/villages/map?*', route => route.fulfill({status:500,json:{}}));
        await mapPage.goto(base + '/map.html');
        await until(async () => (await mapStatus()).includes('خطأ في الخادم'), 'API failure message');
        assert.ok(await mapPage.locator('#retry').isVisible());
        await mapPage.unroute('**/api/v1/villages/map?*');
        await mapPage.route('**/api/v1/villages/map?*', route => route.abort());
        await mapPage.locator('#retry').click();
        await until(async () => (await mapStatus()).includes('تعذر الاتصال'), 'Network failure message');
        await mapPage.unroute('**/api/v1/villages/map?*');
        await mapPage.locator('#retry').click();
        await until(async () => await markers.count() === 5, 'Retry recovers');
        assert.equal(await mapPage.locator('#retry').isVisible(), false);
    });
    await check('missing map deep link', async () => {
        await mapPage.goto(base + '/map.html?village=999999');
        await until(async () => (await mapStatus()).includes('غير موجودة'), 'Missing deep link message');
        assert.equal(await markers.count(), 5);
    });
    await check('mobile map and list views', async () => {
        await mapPage.setViewportSize({width:375,height:812}); await mapPage.goto(base + '/map.html');
        await until(async () => await markers.count() === 5, 'Mobile markers');
        assert.ok(await mapPage.locator('#map').isVisible());
        assert.equal(await mapPage.locator('#villageList').isVisible(), false);
        assert.ok(await mapPage.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await mapPage.screenshot({path:join(results,'map-mobile.png'),fullPage:true});
        await mapPage.locator('#viewList').click();
        assert.ok(await mapPage.locator('#villageList').isVisible());
        assert.equal(await mapPage.locator('#map').isVisible(), false);
        assert.ok(await mapPage.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await mapPage.locator('#villageList .village-item').first().click();
        await mapPage.locator('.leaflet-popup-content').waitFor();
        assert.ok(await mapPage.locator('#map').isVisible());
        assert.ok(await mapPage.locator('#details').isVisible());
        await assertPopupOnSelectedMarker(mapPage);
        assert.ok(await mapPage.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await mapPage.screenshot({path:join(results,'map-mobile-selected.png'),fullPage:true});
        await mapPage.setViewportSize({width:1280,height:900});
    });
    // Optional because it needs internet and uses OpenFreeMap's servers: keep it occasional.
    if (process.env.QARYATI_BROWSER_REAL_TILES === '1') await check('real base map shows Arabic labels and no Hebrew', async () => {
        const tilePage = await newPage({allowTiles:true});
        const baseMapReady = () => until(() => tilePage.evaluate(() => {
            const baseMap = typeof baseLayer !== 'undefined' && baseLayer?.getMaplibreMap();
            return Boolean(baseMap) && baseMap.isStyleLoaded() && baseMap.areTilesLoaded();
        }), 'Base map did not finish loading');
        const labels = () => tilePage.evaluate(() => {
            const baseMap = baseLayer.getMaplibreMap();
            const textLayers = baseMap.getStyle().layers.filter(layer => layer.layout?.['text-field']);
            const nameLayers = textLayers.filter(layer => JSON.stringify(layer.layout['text-field']).includes('name:ar')).map(layer => layer.id);
            const shown = baseMap.queryRenderedFeatures({layers:nameLayers});
            return {shown:shown.map(feature => feature.properties['name:ar'] ?? feature.properties['name:latin'] ?? ''),
                fields:textLayers.map(layer => JSON.stringify(layer.layout['text-field'])),
                state:baseMap.getLayoutProperty('label_state', 'visibility')};
        });
        const assertLabels = async () => {
            const {shown, fields, state} = await labels();
            assert.ok(shown.some(text => /[؀-ۿ]/.test(text)), 'No Arabic label rendered among ' + shown.length + ': ' + shown.slice(0, 12).join(' | '));
            assert.deepEqual(shown.filter(text => /[֐-׿]/.test(text)), [], 'Hebrew label rendered');
            assert.ok(fields.every(field => field.includes('name:ar') || !field.includes('name')), 'A label layer still uses local names');
            assert.equal(state, 'none');
        };
        await tilePage.goto(base + '/map.html');
        await until(async () => await tilePage.locator('.leaflet-marker-icon').count() === 5, 'Markers with real tiles');
        await baseMapReady(); await pause(1500);
        await tilePage.screenshot({path:join(results,'map-desktop.png')});
        await assertLabels();
        await tilePage.locator('.leaflet-marker-icon[title="سبسطية"]').click();
        await until(async () => await tilePage.locator('#nearbyList .village-item').count() === 2, 'Nearby with real tiles');
        await assertPopupOnSelectedMarker(tilePage);
        await baseMapReady(); await pause(1000);
        await assertLabels();
        await tilePage.screenshot({path:join(results,'map-desktop-zoomed.png')});
        await tilePage.locator('#radius').selectOption('50');
        await until(async () => await tilePage.locator('#nearbyList .village-item').count() > 2, 'Nearby radius with real tiles');
        await baseMapReady(); await pause(2000);
        await assertLabels();
        assert.equal(await tilePage.locator('#tileNotice').isVisible(), false);
        const credits = await tilePage.locator('.leaflet-control-attribution').textContent();
        for (const credit of ['OpenFreeMap', 'OpenMapTiles', 'OpenStreetMap']) assert.ok(credits.includes(credit), 'Missing credit: ' + credit);
        assert.ok(await tilePage.locator('.leaflet-control-attribution').isVisible());
        const attribution = await tilePage.locator('.leaflet-control-attribution').boundingBox();
        assert.ok(attribution.y + attribution.height <= 900, 'Attribution is below the fold');
        await tilePage.screenshot({path:join(results,'map-desktop-selected.png')});
        // Street-level zooms carry the most local names, so check them as well as the overview.
        await tilePage.locator('#villageList .village-item', {hasText:'دير استيا'}).click();
        for (const zoom of [12, 15]) {
            await tilePage.evaluate(level => map.setZoom(level, {animate:false}), zoom);
            await pause(500); await baseMapReady(); await pause(1500);
            await tilePage.screenshot({path:join(results,'map-desktop-zoom-' + zoom + '.png')});
            await assertLabels();
        }
        // Named places, so this cannot pass merely because the rule hid everything or nothing.
        const placesAt = async (latitude, longitude, zoom) => {
            await tilePage.evaluate(([lat, lon, level]) => map.setView([lat, lon], level, {animate:false}), [latitude, longitude, zoom]);
            await pause(500); await baseMapReady(); await pause(1000);
            return tilePage.evaluate(() => baseLayer.getMaplibreMap().queryRenderedFeatures({layers:baseLayer.getMaplibreMap().getStyle().layers
                .filter(layer => layer['source-layer'] === 'place').map(layer => layer.id)}).map(feature => feature.properties.name));
        };
        const listed = await tilePage.evaluate(() => HIDDEN_PLACE_NAMES);
        for (const name of ['אריאל', 'מעלה אדומים', 'מודיעין עילית', 'קרית ארבע', 'גילה', 'פסגת זאב', 'נווה יעקב']) assert.ok(listed.includes(name), 'Settlement not listed: ' + name);
        for (const name of ['קריית לוזה', 'סילוואן', "שייח' ג'ראח", 'שועפט', 'עיסוויה', 'ירושלים', 'בית חנינא']) assert.ok(!listed.includes(name), 'Palestinian place hidden: ' + name);
        const nearMaaleAdumim = await placesAt(31.771, 35.298, 12);
        await tilePage.screenshot({path:join(results,'map-maale-adumim-area.png')});
        const hiddenShown = nearMaaleAdumim.filter(name => listed.includes(name));
        assert.deepEqual(hiddenShown, [], 'Settlement label rendered near Ma\'ale Adumim');
        const nearAriel = await placesAt(32.106, 35.185, 12);
        await tilePage.screenshot({path:join(results,'map-ariel-area.png')});
        assert.deepEqual(nearAriel.filter(name => listed.includes(name)), [], 'Settlement label rendered near Ariel');
        assert.ok(nearAriel.length > 0, 'No place labels at all near Ariel');
        const nearJerusalem = await placesAt(31.79, 35.23, 13);
        await tilePage.screenshot({path:join(results,'map-east-jerusalem.png')});
        assert.deepEqual(nearJerusalem.filter(name => listed.includes(name)), [], 'Settlement label rendered in Jerusalem');
        assert.ok(nearJerusalem.some(name => ["שייח' ג'ראח", 'סילוואן', 'ואדי ג\'וז', 'שועפט'].includes(name)), 'Palestinian quarter label missing in Jerusalem');
        await tilePage.locator('#villageList .village-item', {hasText:'سبسطية'}).click();
        await tilePage.locator('#radius').selectOption('50');
        await pause(500); await baseMapReady();
        await tilePage.setViewportSize({width:375,height:812}); await pause(1500);
        await tilePage.screenshot({path:join(results,'map-mobile-real-tiles.png'),fullPage:true});
        await tilePage.context().close();
    });
    await milestoneChecks({base, api, newPage, check, until, results});
    const visitorPage = await newPage(), editorPage = await newPage(), verifierPage = await newPage(), adminPage = await newPage();
    let visitor, editor, verifier;
    await check('registration login and visitor permissions', async () => {
        visitor = await register(visitorPage, 'visitor'); await login(visitorPage, visitor.email);
        assert.equal(await visitorPage.locator('#editorSection').isVisible(), false);
        assert.equal(await visitorPage.locator('#reviewSection').isVisible(), false);
        assert.equal(await visitorPage.locator('#adminSection').isVisible(), false);
        assert.equal(await visitorPage.locator('[data-nav-page=review]').isVisible(), false);
        assert.equal(await visitorPage.locator('[data-nav-page=admin]').isVisible(), false);
        editor = await register(editorPage, 'editor'); verifier = await register(verifierPage, 'verifier');
    });
    await check('admin role management and role-specific interfaces', async () => {
        await login(adminPage, adminEmail); await adminPage.locator('#reloadUsers').click();
        assert.deepEqual(await adminPage.locator('#roleForm [name=role] option').evaluateAll(options => options.map(option => option.value)),
            ['VISITOR','EDITOR','VERIFIER','ADMIN']);
        await until(async () => (await adminPage.locator('#userList').textContent()).includes('browser-admin-'), 'Admin user list');
        await setRole(adminPage, editor.id, 'EDITOR'); await setRole(adminPage, verifier.id, 'VERIFIER');
        await login(editorPage, editor.email); await login(verifierPage, verifier.email);
        assert.ok(await editorPage.locator('#editorSection').isVisible());
        assert.equal(await editorPage.locator('#reviewSection').isVisible(), false);
        assert.ok(await verifierPage.locator('#reviewSection').isVisible());
        assert.equal(await verifierPage.locator('#editorSection').isVisible(), false);
        assert.ok(await adminPage.locator('[data-nav-page=admin]').isVisible());
        assert.ok(await verifierPage.locator('[data-nav-page=review]').isVisible());
        assert.equal(await editorPage.locator('[data-nav-page=review]').isVisible(), false);
    });
    let approved;
    await check('editor pending proposal and verifier publication', async () => {
        approved = await submit(editorPage, 'قرية اختبار آلي أولى');
        assert.equal((await api('/api/v1/villages')).length, 5);
        await review(verifierPage, approved, 'APPROVED');
        assert.equal((await api('/api/v1/villages')).length, 6);
        await editorPage.locator('#reloadMine').click();
        await until(async () => (await editorPage.locator('#mineList').textContent()).includes('مقبول'), 'Editor approval history');
    });
    await check('required rejection reason and unchanged publication', async () => {
        const id = await submit(editorPage, 'قرية اختبار مرفوضة'); await review(verifierPage, id, 'REJECTED');
        assert.equal((await api('/api/v1/villages')).length, 6);
    });
    await check('admin approval and homepage pagination', async () => {
        const id = await submit(editorPage, 'قرية اختبار آلي ثانية'); await review(adminPage, id, 'APPROVED');
        await publicPage.goto(base); await until(async () => await publicPage.locator('#cards .card').count() === 6, 'First page size');
        await publicPage.locator('#next').click(); await until(async () => await publicPage.locator('#cards .card').count() === 1, 'Second page size');
        await publicPage.locator('#previous').click(); await until(async () => await publicPage.locator('#cards .card').count() === 6, 'Return to first page');
    });
    await check('update prefill preserves coordinates and revision', async () => {
        const villages = await api('/api/v1/villages'); const fixture = villages.find(v => v.nameAr === 'قرية اختبار آلي أولى');
        await editorPage.locator('#editForm [name=changeType]').selectOption('UPDATE');
        await editorPage.locator('#editForm [name=villageId]').fill(String(fixture.id)); await editorPage.locator('#loadVillage').click();
        await until(async () => await editorPage.locator('#editForm [name=nameAr]').inputValue() === fixture.nameAr, 'Village prefill');
        assert.equal(await editorPage.locator('#editForm [name=latitude]').inputValue(), '31.5');
        assert.equal(await editorPage.locator('#editForm [name=longitude]').inputValue(), '35.25');
    });
    await check('role revocation and draft clearing', async () => {
        await setRole(adminPage, editor.id, 'VISITOR'); await editorPage.locator('#reloadMine').click();
        await editorPage.locator('#loginForm').waitFor({state:'visible'});
        assert.equal(await editorPage.locator('#editForm [name=nameAr]').inputValue(), '');
        assert.equal(await editorPage.locator('#editorSection').isVisible(), false);
    });
    await check('offline logout clears the local session', async () => {
        await visitorPage.route('**/api/v1/auth/logout', route => route.abort());
        await visitorPage.locator('#logout').click(); await visitorPage.locator('#loginForm').waitFor({state:'visible'});
        assert.equal(await visitorPage.locator('#mineSection').isVisible(), false);
    });
    await check('invalid login feedback', async () => {
        await visitorPage.locator('#loginForm [name=email]').fill(visitor.email);
        await visitorPage.locator('#loginForm [name=password]').fill('incorrect-test-password');
        await visitorPage.locator('#loginForm button').click();
        await until(async () => (await visitorPage.locator('#message').textContent()).includes('غير صحيحة'), 'Invalid login feedback');
    });
    await check('browser runtime and resource checks', async () => {
        assert.deepEqual(runtimeErrors, []); assert.deepEqual(unexpectedConsole, []); assert.deepEqual(unexpectedResponses, []);
        await adminPage.setViewportSize({width:375,height:812});
        assert.ok(await adminPage.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await adminPage.screenshot({path:join(results,'review-mobile.png'),fullPage:true});
    });
    console.log('BROWSER VERIFIED: ' + passed + ' checks passed, 0 failed. Synthetic disposable data only.');
} catch (error) {
    // Avoid dumping driver call logs, request bodies, passwords or tokens on failure.
    console.error('Browser verification failed during: ' + phase + ' (' + error.name + '). Inspect the local test code/artifacts.');
    // Assertion messages are written in this file and carry no request data.
    if (error.code === 'ERR_ASSERTION') console.error(error.message.slice(0, 1000));
    if (unexpectedResponses.length) console.error('Unexpected resource responses: ' + JSON.stringify(unexpectedResponses));
    process.exitCode = 1;
} finally {
    if (browser) await browser.close();
    if (app.exitCode === null) { const closed = once(app, 'exit'); app.kill(); await closed; }
    appLog.end();
}
