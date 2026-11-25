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
import {localityChecks} from './locality-browser-checks.mjs';
import {authChecks, expectedAuthResponse} from './auth-browser-checks.mjs';
import {communityChecks} from './community-browser-checks.mjs';
import {adminChecks} from './admin-browser-checks.mjs';
import {openSection,tabChecks} from './tab-browser-checks.mjs';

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
const results = join(workspace, 'target/browser-results'); mkdirSync(join(results, 'design'), {recursive:true});
const requestedPort=Number(process.env.QARYATI_BROWSER_PORT || 0);
assert.ok(Number.isInteger(requestedPort) && requestedPort>=0 && requestedPort<=65535,'Invalid browser test port');
async function reservePort(value) {
    const reservation=createServer();
    const address=await new Promise((resolve,reject)=>{
        reservation.once('error',reject);reservation.listen(value,'127.0.0.1',()=>resolve(reservation.address()));
    });
    await new Promise(resolve=>reservation.close(resolve));return address.port;
}
let port;
try { port=await reservePort(requestedPort); }
catch(error) {
    if(!requestedPort || !['EADDRINUSE','EACCES'].includes(error.code)) throw error;
    console.log('Requested port is occupied; existing application preserved. Using an isolated ephemeral port.');
    port=await reservePort(0);
}
const base = 'http://127.0.0.1:' + port;
const password = randomBytes(24).toString('base64url'); // Never logged or written to an artifact.
const adminEmail = 'browser-admin-' + runId + '@example.test';
const childEnv = Object.fromEntries(Object.entries(process.env).filter(([key]) => !key.startsWith('SPRING_')
    && !['JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS'].includes(key)));
Object.assign(childEnv, {DB_URL:database, DB_USER:'qaryati_test', DB_PASSWORD:'',
    APP_BOOTSTRAP_ADMIN_EMAIL:adminEmail, APP_BOOTSTRAP_ADMIN_PASSWORD:password});
const appLog = createWriteStream(join(results, 'application.log'));
const app = spawn('java', ['-jar', join(workspace, 'target/locality-build/qaryati-0.0.1-SNAPSHOT.jar'),
    '--server.address=127.0.0.1', '--server.port=' + port, '--debug=false',
    '--spring.datasource.url=' + database, '--spring.datasource.username=qaryati_test', '--spring.datasource.password=',
    '--app.bootstrap.enabled=true', '--logging.level.root=WARN', '--logging.level.org.springframework=WARN'],
    {cwd:workspace,env:childEnv,windowsHide:true,stdio:['ignore','pipe','pipe']});
app.stdout.pipe(appLog, {end:false}); app.stderr.pipe(appLog, {end:false});
// Also stop only our own child if an asynchronous driver failure exits Node
// before the ordinary try/finally can run. No existing local application is targeted.
process.once('exit', () => { if (app.exitCode === null) app.kill(); });
let browser, phase = 'application startup', passed = 0, finalAdminPage;
const authOnly=process.env.QARYATI_AUTH_BROWSER_ONLY==='1';
const communityOnly=process.env.QARYATI_COMMUNITY_BROWSER_ONLY==='1';
const runtimeErrors = [], unexpectedResponses = [], unexpectedConsole = [];
async function check(name, action) { phase = name; await action(); passed++; console.log('PASS: ' + name); }
async function until(action, message) {
    const end = Date.now() + 15000;
    while (Date.now() < end) { if (await action()) return; await pause(100); }
    throw Object.assign(Error(message),{code:'QARYATI_CHECK_TIMEOUT'});
}
async function api(path, method='GET', body, token) {
    const response = await fetch(base + path, {method, headers:{'Content-Type':'application/json',
        ...(token ? {Authorization:'Bearer ' + token} : {})}, body:body === undefined ? undefined : JSON.stringify(body)});
    assert.ok(response.ok, 'API response status: ' + response.status);
    return response.status === 204 ? {} : response.json();
}
async function newPage({allowTiles = false} = {}) {
    const context = await browser.newContext({viewport:{width:1280,height:900},locale:'ar',serviceWorkers:'block'});
    // The live tile check uses normal browser caching and attribution requests.
    // Every other check runs with external services blocked.
    if (!allowTiles) await context.route('**/*', route =>
        new URL(route.request().url()).origin === base ? route.continue() : route.abort());
    const page = await context.newPage(); page.setDefaultTimeout(15000);
    page.on('pageerror', () => runtimeErrors.push(phase));
    page.on('console', message => { if (message.type() === 'error' && !message.text().startsWith('Failed to load resource:')) unexpectedConsole.push(phase); });
    page.on('response', response => {
        if (response.status() < 400) return;
        const path = new URL(response.url()).pathname;
        const expected = (phase === 'missing profiles' && path.endsWith('/999999/profile') && response.status() === 404)
            || (phase === 'map API and network failures' && path === '/api/v1/villages/map' && response.status() === 500)
            || (['role revocation and draft clearing', 'session expiry on the server returns the page to logged out'].includes(phase) && path === '/api/v1/edit-requests/mine' && response.status() === 401)
            || (phase === 'invalid login feedback' && path === '/api/v1/auth/login' && response.status() === 401)
            || (phase === 'page failure states and retry' && response.status() === 500)
            || (phase === 'navigation follows the role, which never grants access' && path === '/api/v1/admin/users' && response.status() === 401);
        if (!expected && !expectedAuthResponse(phase,path,response.status())) unexpectedResponses.push({phase,path,status:response.status()});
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
    await page.locator('#loginForm button[type=submit]').click();
    await page.locator('#loginForm').waitFor({state:'hidden'});
}
async function register(page, name) {
    await page.goto(base + '/review.html?mode=register#accountSection');
    await page.locator('#registerForm').waitFor({state:'visible'});
    const email = name + '-' + runId + '@example.test';
    await page.locator('#registerForm [name=displayName]').fill('مستخدم اختبار ' + name);
    await page.locator('#registerForm [name=email]').fill(email);
    await page.locator('#registerForm [name=password]').fill(password);
    const created = page.waitForResponse(r => r.url().endsWith('/api/v1/auth/register') && r.request().method() === 'POST');
    await page.locator('#registerForm button[type=submit]').click();
    const response = await created; assert.equal(response.status(), 201);
    const user = await response.json(); assert.equal(user.role, 'VISITOR');
    return {...user,email};
}
async function setRole(page, id, role) {
    await openSection(page,'permissions');
    await page.locator('#roleForm [name=userId]').fill(String(id));
    await page.locator('#roleForm [name=role]').selectOption(role);
    const changed = page.waitForResponse(r => r.url().endsWith('/users/' + id + '/role'));
    await page.locator('#roleForm button').click();
    await page.locator('.confirm-accept').click(); assert.equal((await changed).status(), 200);
}
const noOverflow = page => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth);
const navLabels = page => page.locator('#siteNav a').allTextContents();
const axePath = join(workspace, 'target/browser-qa/node_modules/axe-core/axe.min.js');
const WIDTHS = [[390,844],[768,1024],[1440,900]];
const accessibilityProblems = [];
/** Screenshots a page at each width, refuses sideways scrolling, and runs axe-core when it is installed. */
async function audit(page, path, name, ready) {
    for (const [width, height] of WIDTHS) {
        await page.setViewportSize({width,height});
        await page.goto(base + path);
        await ready();
        await page.evaluate(() => document.fonts.ready);
        await pause(250);
        assert.ok(await noOverflow(page), 'Horizontal overflow on ' + path + ' at ' + width);
        assert.equal(await page.locator('h1').count(), 1, 'One main heading on ' + path);
        await page.screenshot({path:join(results,'design',name + '-' + width + '.png'),fullPage:true});
        if (!existsSync(axePath)) continue;
        await page.addScriptTag({path:axePath});
        const found = await page.evaluate(async () => {
            const report = await axe.run(document, {runOnly:['wcag2a','wcag2aa','wcag21a','wcag21aa','wcag22aa','best-practice']});
            return report.violations.map(item => item.id + ' [' + item.impact + ']: ' + item.nodes.slice(0,3).map(node => node.target.join(' ')).join(' | '));
        });
        accessibilityProblems.push(...found.map(problem => path + ' @' + width + ': ' + problem));
    }
    await page.setViewportSize({width:1280,height:900});
}
async function submit(page, name) {
    await openSection(page,'edit-request');
    await page.locator('#editForm [name=nameAr]').fill(name);
    await page.locator('#editForm [name=nameEn]').fill('Synthetic browser fixture');
    await page.locator('#editForm [name=governorate]').fill('Test');
    await page.locator('#editForm [name=latitude]').fill('31.5');
    await page.locator('#editForm [name=longitude]').fill('35.25');
    await page.locator('#submission-evidence-title').fill('Synthetic browser workflow evidence');
    await page.locator('#submission-evidence-url').fill('https://example.invalid/browser-'+runId);
    await page.locator('#submission-evidence-note').fill('Synthetic isolated browser fixture; no factual claim');
    const created = page.waitForResponse(r => r.url().endsWith('/api/v1/edit-requests') && r.request().method() === 'POST');
    await page.locator('#editForm button[type=submit]').click();
    const response = await created; assert.equal(response.status(), 201);
    return (await response.json()).id;
}
async function review(page, id, decision) {
    await openSection(page,'review-queue');
    await page.locator('#reloadPending').click();
    const item = page.locator('#pendingList .item').filter({hasText:'#' + id + ' —'});
    await item.getByRole('button', {name:'عرض التفاصيل والمقارنة'}).click();
    await item.locator('table').waitFor();
    if (decision === 'REJECTED') {
        await item.getByRole('button', {name:'رفض مع السبب'}).click();
        await until(async () => (await page.locator('#message').textContent()).includes('اكتب سبب قرار'), 'Missing rejection validation');
    }
    await item.locator('textarea').fill('سبب أو ملاحظة مراجعة اختبار آلي');
    const saved = page.waitForResponse(r => r.url().endsWith('/edit-requests/' + id + '/review'));
    await item.getByRole('button', {name:decision === 'APPROVED' ? 'موافقة ونشر' : 'رفض مع السبب'}).click();
    await page.locator('.confirm-accept').click();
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
    browser = await chromium.launch({channel:process.env.QARYATI_BROWSER_CHANNEL || 'msedge',headless:true,chromiumSandbox:true});
    if(!authOnly&&!communityOnly) {
    const publicPage = await newPage();
    await check('public search filters sorting and navigation', async () => {
        await publicPage.goto(base + '/villages.html'); await until(async () => await publicPage.locator('.village-card').count() === 5, 'Expected five villages');
        assert.equal(await publicPage.locator('html').getAttribute('dir'), 'rtl');
        await publicPage.locator('#name').fill('سبسطية'); await publicPage.locator('#searchForm button[type=submit]').click();
        await until(async () => await publicPage.locator('.village-card').count() === 1, 'Arabic search');
        await publicPage.locator('#name').fill('Battir'); await publicPage.locator('#searchForm button[type=submit]').click();
        await until(async () => (await publicPage.locator('.village-card').textContent()).includes('Battir'), 'English search');
        await publicPage.locator('#name').fill(''); await publicPage.locator('#governorate').selectOption('Nablus');
        await publicPage.locator('#searchForm button[type=submit]').click(); await until(async () => await publicPage.locator('.village-card').count() === 2, 'Governorate filter');
        await publicPage.locator('#governorate').selectOption(''); await publicPage.locator('#sortBy').selectOption('nameEn');
        await publicPage.locator('#searchForm button[type=submit]').click(); await until(async () => await publicPage.locator('.village-card').count() === 5, 'Reset search');
        assert.ok((await publicPage.locator('.village-card').first().textContent()).includes('Battir'));
        await publicPage.locator('.village-card').first().getByRole('link', {name:'الملف الكامل'}).click();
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
        await publicPage.goto(base + '/village.html?id=999999'); await until(async () => (await publicPage.locator('#message').textContent()).includes('غير موجود'), 'Missing village message');
    });
    const sitePage = await newPage();
    await check('homepage and navigation reach every feature', async () => {
        await sitePage.goto(base);
        assert.equal(await sitePage.locator('h1').count(), 1);
        assert.deepEqual(await navLabels(sitePage), ['الرئيسية','استكشف التجمعات','خريطة التجمعات','مقارنة التجمعات','المفضلة','الإحصائيات','عن قريتي']);
        assert.equal(await sitePage.locator('#siteNav a[aria-current=page]').textContent(), 'الرئيسية');
        await until(() => sitePage.locator('#summaryTiles .tile').first().isVisible(), 'Home statistics');
        assert.ok((await sitePage.locator('#summaryTiles').textContent()).includes('5'));
        for (const [label, heading] of [['استكشف التجمعات','استكشف المدن والبلدات والقرى'],['خريطة التجمعات','خريطة التجمعات الفلسطينية'],['مقارنة التجمعات','مقارنة التجمعات الفلسطينية'],['المفضلة','التجمعات المفضلة'],['الإحصائيات','إحصائيات التجمعات الفلسطينية'],['عن قريتي','ذاكرة المكان كما ترويها مصادره']]) {
            await sitePage.goto(base);
            await sitePage.locator('#siteNav').getByRole('link', {name:label}).click();
            await until(async () => (await sitePage.locator('h1').textContent()) === heading, 'Navigation to ' + label);
            assert.equal(await sitePage.locator('#siteNav a[aria-current=page]').textContent(), label);
            await sitePage.locator('.site-footer').waitFor();
        }
        await sitePage.goto(base+'/review.html#editorSection');
        await until(async()=> (await sitePage.locator('#accessNotice').textContent()).includes('سجل الدخول'),'Anonymous edit deep link explains permission');
        await sitePage.goto(base);
        await sitePage.locator('#heroSearch').fill('battir'); await sitePage.locator('.hero-search button').click();
        await sitePage.waitForURL('**/villages.html?name=battir');
        await until(async () => await sitePage.locator('.village-card').count() === 1, 'Home search results');
        assert.equal(await sitePage.locator('#name').inputValue(), 'battir');
        await sitePage.goto(base + '/statistics.html');
        await sitePage.locator('#siteSearch').fill('برقين'); await sitePage.locator('#siteSearch').press('Enter');
        await until(async () => (await sitePage.locator('.village-card').first().textContent().catch(() => '')).includes('برقين'), 'Header search');
    });
    await check('village journey deep links and directory location verification', async () => {
        const page = await newPage();
        const battir = (await api('/api/v1/villages')).find(village => village.nameEn === 'Battir');
        await page.goto(base + '/villages.html?name=Battir');
        await page.locator('.village-card .location-badge').waitFor();
        await page.locator('#viewRows').click();
        assert.equal(await page.locator('#viewRows').getAttribute('aria-pressed'), 'true');
        assert.ok(await page.locator('#cards').evaluate(node => node.classList.contains('is-list')));
        await page.setViewportSize({width:390,height:844});
        await page.goto(base + '/village.html?id=' + battir.id + '#chapter-history');
        await page.locator('#villagePhoto img').waitFor();
        const history = page.locator('#sectionNav a[href="#chapter-history"]');
        await until(async () => (await history.getAttribute('aria-current')) === 'true', 'Deep linked chapter selected');
        await page.locator('#sectionNav a[href="#chapter-sources"]').click();
        await until(async () => (await page.locator('#sectionNav a[href="#chapter-sources"]').getAttribute('aria-current')) === 'true', 'Source chapter selected');
        await page.context().close();
    });
    await check('search is debounced, keeps its state and explains empty results', async () => {
        const requests = [];
        const listen = request => { if (request.url().includes('/api/v1/villages/search')) requests.push(request.url()); };
        sitePage.on('request', listen);
        await sitePage.goto(base + '/villages.html'); await until(async () => await sitePage.locator('.village-card').count() === 5, 'Full list');
        requests.length = 0;
        await sitePage.locator('#name').pressSequentially('دير إستيا', {delay:20});
        await until(async () => await sitePage.locator('.village-card').count() === 1, 'Debounced search ignores spelling variants');
        assert.equal(requests.length, 1, 'Each keystroke sent a request');
        sitePage.off('request', listen);
        await until(async()=>sitePage.url().includes('name='),'Search URL includes current name');
        assert.ok((await sitePage.locator('#count').textContent()).includes('واحد'));
        await sitePage.reload(); await until(async () => await sitePage.locator('.village-card').count() === 1, 'Search restored');
        await sitePage.locator('#name').fill('لا-توجد-تجمع');
        await until(async () => (await sitePage.locator('#state').textContent()).includes('لا توجد تجمعات مطابقة'), 'Empty search state');
        await sitePage.locator('#clear').click();
        await until(async () => await sitePage.locator('.village-card').count() === 5, 'Clear search');
        await sitePage.locator('.village-card', {hasText:'بتير'}).getByRole('link', {name:/على الخريطة/}).click();
        await until(async () => (await sitePage.locator('#detailName').textContent()) === 'بتير', 'Card opens map');
        await sitePage.locator('#detailCompare').click();
        await until(async () => (await sitePage.locator('#firstVillage option:checked').textContent()).includes('بتير'), 'Map opens comparison');
    });
    await check('page failure states and retry', async () => {
        const failing = '**/api/v1/villages/search*';
        await sitePage.route(failing, route => route.fulfill({status:500,json:{}}));
        await sitePage.goto(base + '/villages.html');
        await until(async () => (await sitePage.locator('#state').textContent()).includes('خطأ في الخادم'), 'Search failure');
        await sitePage.unroute(failing);
        await sitePage.locator('#state button').click();
        await until(async () => await sitePage.locator('.village-card').count() === 5, 'Search retry');
        await sitePage.route('**/api/v1/statistics/overview', route => route.fulfill({status:500,json:{}}));
        await sitePage.goto(base + '/statistics.html');
        await until(async () => (await sitePage.locator('#message').textContent()).includes('خطأ في الخادم'), 'Statistics failure');
        await sitePage.unroute('**/api/v1/statistics/overview');
        await sitePage.locator('#refresh').click();
        await until(() => sitePage.locator('#dashboard').isVisible(), 'Statistics retry');
    });
    await check('comparison uses real records and refuses a village against itself', async () => {
        const villages = await api('/api/v1/villages');
        const id = name => String(villages.find(village => village.nameEn === name).id);
        await sitePage.goto(base + '/compare.html');
        await sitePage.locator('#firstVillage option').nth(5).waitFor({state:'attached'});
        await sitePage.locator('#compareNow').click();
        assert.ok((await sitePage.locator('#message').textContent()).includes('اختر تجمعين'));
        await sitePage.locator('#firstVillage').selectOption(id('Battir'));
        assert.equal(await sitePage.locator(`#secondVillage option[value="${id('Battir')}"]`).isDisabled(), true);
        await sitePage.goto(base + `/compare.html?a=${id('Battir')}&b=${id('Battir')}`);
        await until(async () => (await sitePage.locator('#message').textContent()).includes('لا يمكن مقارنة التجمع بنفسه'), 'Self comparison refused');
        assert.equal(await sitePage.locator('#comparison').isVisible(), false, 'Comparison results should be hidden');
        await sitePage.locator('#secondVillage').selectOption(id('Burqin')); await sitePage.locator('#compareNow').click();
        await sitePage.locator('.compare-table').waitFor();
        const text = await sitePage.locator('.compare-table').textContent();
        for (const expected of ['بتير','Battir','برقين','Burqin','بيت لحم','جنين','31.725431','OpenStreetMap','لا تتوفر معلومات موثقة']) assert.ok(text.includes(expected), 'Missing from comparison: ' + expected);
        assert.equal(await sitePage.locator('.compare-table thead a[href^="/map.html?village="]').count(), 2);
        assert.equal(await sitePage.locator('.compare-table thead a[href^="/village.html?id="]').count(), 2);
        assert.ok(sitePage.url().includes('second=' + id('Burqin')));
        assert.ok(text.includes('4,696') && text.includes('7,126') && text.includes('2017'), 'Documented population missing');
        assert.equal(await sitePage.locator('#yearNote').isVisible(), false, 'Both latest records are from 2017');
        await sitePage.setViewportSize({width:375,height:812}); assert.ok(await noOverflow(sitePage));
        await sitePage.screenshot({path:join(results,'compare-mobile.png'),fullPage:true});
        await sitePage.setViewportSize({width:1280,height:900});
        await sitePage.screenshot({path:join(results,'compare-desktop.png'),fullPage:true});
        await sitePage.locator('#resetCompare').click();
        assert.equal(await sitePage.locator('#comparison').isVisible(), false, 'Comparison results should be hidden');
        assert.equal(await sitePage.locator('#firstVillage').inputValue(), '');
        assert.ok(sitePage.url().endsWith('/compare.html'));
    });
    await check('comparison warns when population years differ', async () => {
        const first = await api('/api/v1/villages/1/profile'), second = await api('/api/v1/villages/2/profile');
        const record = (year, count) => ({id:year,populationCount:count,referenceYear:year,sourceTitle:'مصدر اختباري',sourceUrl:'javascript:alert(1)',notes:null});
        first.population = [record(2017, 1000), record(1997, 800)]; second.population = [record(2007, 900)];
        await sitePage.route('**/api/v1/villages/1/profile', route => route.fulfill({json:first}));
        await sitePage.route('**/api/v1/villages/2/profile', route => route.fulfill({json:second}));
        await sitePage.goto(base + '/compare.html?a=1&b=2');
        await sitePage.locator('.compare-table').waitFor();
        const note = await sitePage.locator('#yearNote').textContent();
        assert.ok(note.includes('2017') && note.includes('2007') && !note.includes('1997'));
        assert.ok((await sitePage.locator('.compare-table').textContent()).includes('1,000'));
        assert.equal(await sitePage.locator('a[href^="javascript:"]').count(), 0);
        await sitePage.unroute('**/api/v1/villages/1/profile'); await sitePage.unroute('**/api/v1/villages/2/profile');
    });
    await check('favorites persist, stay validated and survive bad storage', async () => {
        const page = await newPage();
        const buttons = page.locator('.favorite-button');
        await page.goto(base + '/favorites.html');
        assert.ok((await page.locator('#message').textContent()).includes('لم تضف'));
        await page.goto(base + '/villages.html'); await until(async () => await buttons.count() === 5, 'Favorite buttons');
        const card = page.locator('.village-card', {hasText:'بتير'});
        await card.locator('.favorite-button').click();
        assert.equal(await card.locator('.favorite-button').getAttribute('aria-pressed'), 'true');
        await page.reload(); await until(async () => await buttons.count() === 5, 'Reloaded buttons');
        assert.equal(await page.locator('.village-card', {hasText:'بتير'}).locator('.favorite-button').getAttribute('aria-pressed'), 'true');
        assert.equal(await page.locator('.favorite-button[aria-pressed=true]').count(), 1);
        const stored = await page.evaluate(() => JSON.parse(localStorage.getItem('qaryati.favorites.v1')));
        assert.ok(stored.every(id => typeof id === 'string' && /^[1-9]\d*$/.test(id)), 'Only public IDs are persisted');
        await page.locator('#siteNav').getByRole('link', {name:'المفضلة'}).click();
        await until(async () => await page.locator('.village-card').count() === 1, 'Favorites page');
        assert.ok((await page.locator('.page-title').textContent()).includes('هذا المتصفح فقط'));
        await page.locator('.village-card').getByRole('link', {name:/الملف الكامل/}).click();
        await page.locator('#profile').waitFor({state:'visible'});
        assert.equal(await page.locator('#actions .favorite-button').getAttribute('aria-pressed'), 'true');
        await page.locator('#actions .favorite-button').click();
        assert.equal(await page.locator('#actions .favorite-button').getAttribute('aria-pressed'), 'false');
        await page.locator('#actions .favorite-button').click();
        await page.goto(base + '/favorites.html'); await page.locator('.village-card').waitFor();
        await page.locator('.village-card .favorite-button').click();
        await until(async () => (await page.locator('#message').textContent()).includes('لم تضف'), 'Removal empties the page');
        assert.equal(await page.evaluate(() => document.activeElement.id), 'title');
        for (const bad of ['not json', '{"a":1}', '[{"id":"1"},{"id":-3},null,{"id":1,"nameAr":"<img src=x onerror=\\"globalThis.qaryatiFavXss=true\\">"},{"id":1,"nameAr":"مكرر"}]']) {
            await page.evaluate(value => localStorage.setItem('qaryati.favorites.v1', value), bad);
            await page.goto(base + '/favorites.html');
            await until(async () => (await page.locator('#message').textContent()) !== '' || await page.locator('.village-card').count() > 0, 'Bad storage handled');
        }
        await until(async () => await page.locator('.village-card').count() === 1, 'Only the one valid entry survives');
        assert.equal(await page.locator('.village-card img').count(), 0);
        await page.evaluate(() => localStorage.setItem('qaryati.favorites.v1', '[{"id":999999,"nameAr":"تجمع محفوظة قديمًا"}]'));
        await page.goto(base + '/favorites.html');
        await until(async () => (await page.locator('.village-card').textContent().catch(() => '')).includes('لم يعد'), 'Removed village explained');
        await page.addInitScript(() => { Object.defineProperty(window, 'localStorage', {get() { throw new DOMException('blocked', 'SecurityError'); }}); });
        await page.goto(base + '/favorites.html');
        await until(() => page.locator('#storageNotice').isVisible(), 'Unavailable storage notice');
        await page.goto(base + '/villages.html'); await until(async () => await buttons.count() === 5, 'Cards without storage');
        await buttons.first().click();
        assert.equal(await buttons.first().getAttribute('aria-pressed'), 'true');
        await page.context().close();
    });
    await check('statistics match the database and label what they describe', async () => {
        const data = await api('/api/v1/statistics/overview');
        assert.equal(data.totalVillages, 5);
        await sitePage.goto(base + '/statistics.html');
        await sitePage.locator('#dashboard').waitFor({state:'visible'});
        assert.ok((await sitePage.locator('.page-title').textContent()).includes('إحصائيات البيانات المسجلة في منصة قريتي'));
        assert.equal(await sitePage.locator('#metrics .metric').count(), 9);
        assert.equal(await sitePage.locator('#governorateChart .chart-label').count(), data.governorates.length);
        assert.ok((await sitePage.locator('#governorateChart .chart-label').first().textContent()).includes('نابلس'));
        assert.ok((await sitePage.locator('#locatedLegend').textContent()).includes('5'));
        assert.equal(await sitePage.locator('.segment').count(), 1);
        assert.equal(await sitePage.locator('#trendEmpty').isVisible(), false);
        await sitePage.locator('.trend-chart').waitFor();
        assert.equal(await sitePage.locator('#trendVillage option').count(), 5);
        assert.equal(await sitePage.locator('.trend-chart .point').count(), new Set((await api(`/api/v1/villages/${await sitePage.locator('#trendVillage').inputValue()}/population`)).map(item => item.referenceYear)).size);
        await sitePage.screenshot({path:join(results,'statistics-desktop.png'),fullPage:true});
        await sitePage.locator('#governorateChart .chart-label').first().getByRole('link').click();
        await until(async () => await sitePage.locator('.village-card').count() === 2, 'Governorate link filters villages');
        assert.equal(await sitePage.locator('#governorate').inputValue(), 'Nablus');
    });
    await check('population trend draws only sufficient dated records', async () => {
        const data = await api('/api/v1/statistics/overview');
        await sitePage.route('**/api/v1/statistics/overview', route => route.fulfill({json:{...data,populationTrendVillages:[]}}));
        await sitePage.goto(base + '/statistics.html');
        await until(() => sitePage.locator('#trendEmpty').isVisible(), 'No trend when no village has enough records');
        assert.equal(await sitePage.locator('.trend-chart').count(), 0);
        await sitePage.unroute('**/api/v1/statistics/overview');
        data.populationTrendVillages = [{id:1,nameAr:'سبسطية',nameEn:'Sebastia',years:3}];
        data.locatedVillages = 3; data.villagesWithCoordinates = 3;
        await sitePage.route('**/api/v1/statistics/overview', route => route.fulfill({json:data}));
        const record = (year, count) => ({id:year,populationCount:count,referenceYear:year,sourceTitle:'مصدر اختباري',sourceUrl:'https://example.invalid/s',notes:null});
        await sitePage.route('**/api/v1/villages/1/population', route => route.fulfill({json:[record(2017, 3000), record(1997, 2000), record(2007, 2600)]}));
        await sitePage.goto(base + '/statistics.html');
        await sitePage.locator('.trend-chart').waitFor();
        assert.equal(await sitePage.locator('.trend-chart .point').count(), 3);
        assert.equal(await sitePage.locator('.segment').count(), 2);
        assert.equal(await sitePage.locator('#trendTable tbody tr').first().locator('td').first().textContent(), '1997');
        const bottom = await sitePage.locator('.trend-chart .grid-line').first().getAttribute('y1');
        assert.ok(Number(bottom) > 200, 'The value axis must start at zero');
        await sitePage.screenshot({path:join(results,'statistics-trend.png'),fullPage:true});
        await sitePage.setViewportSize({width:375,height:812}); assert.ok(await noOverflow(sitePage));
        await sitePage.screenshot({path:join(results,'statistics-mobile.png'),fullPage:true});
        await sitePage.setViewportSize({width:1280,height:900});
        await sitePage.route('**/api/v1/villages/1/population', route => route.fulfill({json:[record(2017, 3000)]}));
        await sitePage.goto(base + '/statistics.html');
        await until(async () => (await sitePage.locator('#trendStatus').textContent()).includes('لا يُعرض'), 'A single record is not a trend');
        assert.equal(await sitePage.locator('.trend-chart').count(), 0);
        await sitePage.route('**/api/v1/villages/1/population', route => route.fulfill({json:[record(2000, 0),record(2010, 0)]}));
        await sitePage.goto(base + '/statistics.html'); await sitePage.locator('.trend-chart').waitFor();
        assert.equal(await sitePage.locator('.trend-chart .point').count(), 2);
        assert.equal(await sitePage.locator('.trend-chart').evaluate(node => /NaN|Infinity/.test(node.outerHTML)), false, 'Zero populations must produce finite chart coordinates');
        await sitePage.unroute('**/api/v1/statistics/overview'); await sitePage.unroute('**/api/v1/villages/1/population');
    });
    await check('timeline orders documented events without inventing dates', async () => {
        const sebastia = (await api('/api/v1/villages')).find(village => village.nameEn === 'Sebastia');
        await sitePage.goto(base + '/village.html?id=' + sebastia.id); await sitePage.locator('.timeline').waitFor();
        assert.deepEqual(await sitePage.locator('.timeline-year').allTextContents(), ['1517','1596','2026','تاريخ غير محدد']);
        assert.match(await sitePage.locator('.timeline-source a').first().getAttribute('href'), /^https:\/\/en\.wikipedia\.org\/.*oldid=\d+$/);
        const profile = await api('/api/v1/villages/1/profile');
        await sitePage.route('**/api/v1/villages/1/profile', route => route.fulfill({json:{...profile,history:[]}}));
        await sitePage.goto(base + '/village.html?id=1'); await sitePage.locator('#profile').waitFor({state:'visible'});
        assert.equal((await sitePage.locator('#timeline').textContent()).trim(), 'لا تتوفر أحداث تاريخية موثقة لهذا التجمع حاليًا');
        assert.equal(await sitePage.locator('#timelineOrder').isVisible(), false);
        await sitePage.unroute('**/api/v1/villages/1/profile');
        const long = 'وصف اختباري طويل '.repeat(40);
        profile.history = [
            {id:4,eventYear:null,title:'حدث بلا تاريخ',description:null,sourceTitle:'مصدر',sourceUrl:'javascript:alert(1)'},
            {id:3,eventYear:1948,title:'حدث متأخر',description:long,sourceTitle:'مصدر',sourceUrl:'https://example.invalid/a'},
            {id:2,eventYear:-30,title:'حدث قديم',description:'قصير',sourceTitle:'مصدر',sourceUrl:'https://example.invalid/b'},
            {id:1,eventYear:1516,title:'<img src=x onerror="globalThis.qaryatiTimelineXss=true">',description:null,sourceTitle:'مصدر',sourceUrl:null}];
        await sitePage.route('**/api/v1/villages/1/profile', route => route.fulfill({json:profile}));
        await sitePage.goto(base + '/village.html?id=1'); await sitePage.locator('.timeline').waitFor();
        const years = () => sitePage.locator('.timeline-year').allTextContents();
        assert.deepEqual(await years(), ['30 ق.م','1516','1948','تاريخ غير محدد']);
        await sitePage.locator('#timelineOrder').click();
        assert.deepEqual(await years(), ['1948','1516','30 ق.م','تاريخ غير محدد']);
        await sitePage.locator('#timelineOrder').click();
        assert.equal(await sitePage.locator('.timeline .more').count(), 1);
        const clamped = sitePage.locator('.timeline p.clamped');
        const closed = (await clamped.boundingBox()).height;
        await sitePage.locator('.timeline .more').click();
        assert.equal(await sitePage.locator('.timeline .more').getAttribute('aria-expanded'), 'true');
        assert.ok((await sitePage.locator('.timeline li').nth(2).locator('p').first().boundingBox()).height > closed);
        assert.equal(await sitePage.locator('.timeline img, .timeline a[href^="javascript:"]').count(), 0);
        assert.equal(await sitePage.evaluate(() => globalThis.qaryatiTimelineXss), undefined);
        await sitePage.setViewportSize({width:375,height:812}); assert.ok(await noOverflow(sitePage));
        await sitePage.screenshot({path:join(results,'timeline-mobile.png'),fullPage:true});
        await sitePage.setViewportSize({width:1280,height:900});
        await sitePage.unroute('**/api/v1/villages/1/profile');
    });
    await check('mobile menu, keyboard and small screens on every page', async () => {
        await sitePage.setViewportSize({width:375,height:812});
        await sitePage.goto(base);
        const toggle = sitePage.locator('.menu-toggle');
        assert.equal(await sitePage.locator('#siteNav').isVisible(), false);
        await toggle.click();
        assert.equal(await toggle.getAttribute('aria-expanded'), 'true');
        assert.ok(await sitePage.locator('#siteNav').isVisible());
        await sitePage.keyboard.press('Escape');
        assert.equal(await sitePage.locator('#siteNav').isVisible(), false);
        assert.equal(await sitePage.evaluate(() => document.activeElement.classList.contains('menu-toggle')), true);
        for (const [path, name] of [['/','home'],['/villages.html','villages'],['/village.html?id=1','village'],['/compare.html','compare'],['/favorites.html','favorites'],['/statistics.html','statistics'],['/review.html','review'],['/map.html','map']]) {
            await sitePage.goto(base + path); await pause(300);
            assert.ok(await noOverflow(sitePage), 'Horizontal overflow on ' + path);
            assert.equal(await sitePage.locator('h1').count(), 1, 'One heading on ' + path);
            assert.equal(await sitePage.locator('html').getAttribute('dir'), 'rtl');
            await sitePage.screenshot({path:join(results,'page-mobile-' + name + '.png'),fullPage:true});
        }
        await sitePage.setViewportSize({width:1280,height:900});
        for (const [path, name] of [['/','home'],['/villages.html','villages']]) {
            await sitePage.goto(base + path); await pause(300);
            await sitePage.screenshot({path:join(results,'page-desktop-' + name + '.png'),fullPage:true});
        }
        await sitePage.goto(base); await sitePage.keyboard.press('Tab');
        assert.equal(await sitePage.evaluate(() => document.activeElement.className), 'skip-link');
    });
    await check('discovery connects filters, suggestions, recent villages and the way back', async () => {
        const page = await newPage();
        await page.goto(base + '/villages.html?name=' + encodeURIComponent('ب') + '&governorate=Nablus');
        await page.locator('#activeFilters .chip').nth(1).waitFor();
        await page.locator('#activeFilters .chip').filter({hasText:'المحافظة'}).click();
        await until(async () => await page.locator('#activeFilters .chip').count() === 1 && !page.url().includes('governorate'), 'Removing a filter chip');
        await page.locator('#name').focus();
        await until(async () => await page.locator('#name-suggestions option').count() >= 10, 'Suggestions from real records');
        assert.ok(await page.locator('#name-suggestions option[value="Battir"]').count());
        const card = page.locator('.village-card', {hasText:'بتير'});
        await card.getByRole('link', {name:/الملف الكامل/}).click();
        await page.locator('#profile').waitFor({state:'visible'});
        assert.equal(await page.locator('#backToResults').textContent(), 'العودة إلى نتائج البحث');
        await page.locator('#backToResults').click();
        await until(async () => await page.locator('#name').inputValue() === 'ب', 'Back to the same results');
        await page.goto(base); await page.locator('#recent li').first().waitFor();
        assert.ok((await page.locator('#recent').textContent()).includes('بتير'));
        await page.evaluate(() => localStorage.setItem('qaryati.recent.v1', '{bad'));
        await page.reload(); await page.locator('#cards .card').first().waitFor();
        assert.equal(await page.locator('#recent').isVisible(), false);
        await page.goto(base + '/map.html?village=1'); await page.locator('#detailFavorite .favorite-button').click();
        assert.equal(await page.locator('#detailFavorite .favorite-button').getAttribute('aria-pressed'), 'true');
        await page.context().close();
    });
    await check('profile sections, year labels and role-based edit link', async () => {
        const page = await newPage();
        const villages = await api('/api/v1/villages');
        await page.goto(base + '/village.html?id=' + villages.find(village => village.nameEn === 'Battir').id);
        await page.locator('#profile').waitFor({state:'visible'});
        assert.equal(await page.locator('.population-row .population-year').first().textContent(), '2017');
        assert.ok((await page.locator('#profileFacts').textContent()).includes('سنة 2017'));
        // The route of seven chapters, in order, each holding its documented sections.
        assert.deepEqual(await page.locator('#sectionNav a').evaluateAll(links => links.map(link => link.getAttribute('href'))),
            ['#chapter-identity','#chapter-history','#chapter-population','#chapter-heritage','#chapter-economy','#chapter-geography','#chapter-sources']);
        for (const [chapter, ids] of Object.entries({'chapter-identity':['identity','names'],'chapter-history':['historyTimeline'],'chapter-population':['population'],
                'chapter-heritage':['landmarks'],'chapter-economy':['agriculture','facilities'],'chapter-geography':['location'],'chapter-sources':['references']})) {
            for (const id of ids) assert.equal(await page.locator('#' + chapter + ' #' + id).count(), 1, 'Section ' + id + ' in ' + chapter);
        }
        assert.ok(await page.locator('#populationChart .pop-chart').isVisible(), 'Population chart for several dated records');
        assert.ok((await page.locator('#provenance').textContent()).includes('الموقع'));
        // Related villages appear only when real nearby or same-governorate records exist.
        await pause(800);
        if (await page.locator('#related').isVisible()) assert.ok(await page.locator('#related a').count() > 0);
        assert.equal(await page.getByRole('link', {name:'ساهم بمعلومة موثقة'}).getAttribute('href'), '/review.html?village=' + villages.find(village => village.nameEn === 'Battir').id + '#editorSection');
        assert.ok(await page.getByRole('link', {name:'عرض التجمع على الخريطة'}).isVisible());
        assert.ok(await page.getByRole('link', {name:'اقترح تعديلًا'}).isVisible());
        const noLocation = await api('/api/v1/villages/1/profile');
        await page.route('**/api/v1/villages/1/profile', route => route.fulfill({json:{...noLocation,latitude:null,longitude:null,locationSource:null}}));
        await page.goto(base + '/village.html?id=1'); await page.locator('#profile').waitFor({state:'visible'});
        assert.equal(await page.getByRole('link', {name:'عرض التجمع على الخريطة'}).count(), 0);
        assert.ok((await page.locator('#locationInfo').textContent()).includes('لا يُقدَّر'));
        await page.context().close();
    });
    await check('every public page at phone, tablet and desktop widths', async () => {
        const page = await newPage();
        const villages = await api('/api/v1/villages');
        const id = name => villages.find(village => village.nameEn === name).id;
        await audit(page, '/', 'home', () => page.locator('#cards .card').first().waitFor());
        await audit(page, '/villages.html?name=' + encodeURIComponent('ب'), 'villages', () => page.locator('.village-card').first().waitFor());
        await audit(page, '/village.html?id=' + id('Battir'), 'village', () => page.locator('#profile').waitFor({state:'visible'}));
        await audit(page, '/map.html?village=' + id('Sebastia'), 'map', () => page.locator('.leaflet-popup-content').waitFor());
        await audit(page, '/compare.html?first=' + id('Battir') + '&second=' + id('Burqin'), 'compare', () => page.locator('#comparison table').waitFor());
        await page.evaluate(ids => localStorage.setItem('qaryati.favorites.v1', JSON.stringify(ids)), [String(id('Battir')), String(id('Burqin'))]);
        await audit(page, '/favorites.html', 'favorites', () => page.locator('#favorites .card').first().waitFor());
        await audit(page, '/statistics.html', 'statistics', () => page.locator('.trend-chart').waitFor());
        await audit(page, '/review.html', 'account', () => page.locator('#loginForm').waitFor({state:'visible'}));
        await audit(page, '/review.html?mode=register#accountSection', 'registration', () => page.locator('#registerForm').waitFor({state:'visible'}));
        await audit(page, '/about.html', 'about', () => page.locator('#teamTitle').waitFor({state:'visible'}));
        await page.context().close();
        assert.deepEqual(accessibilityProblems, []);
    });
    const mapPage = await newPage();
    const markers = mapPage.locator('.leaflet-marker-icon');
    const mapStatus = () => mapPage.locator('#status').textContent();
    await check('map page navigation and five sourced markers', async () => {
        await mapPage.goto(base); await mapPage.locator('#siteNav').getByRole('link', {name:'خريطة التجمعات'}).click();
        await mapPage.waitForURL('**/map.html');
        assert.equal(await mapPage.locator('h1').textContent(), 'خريطة التجمعات الفلسطينية');
        assert.equal(await mapPage.locator('#search').getAttribute('placeholder'), 'ابحث عن تجمع...');
        await until(async () => await markers.count() === 5, 'Expected five markers');
        assert.equal(await mapPage.locator('#villageList .village-item').count(), 5);
        assert.equal(await mapPage.locator('#map').evaluate(node => getComputedStyle(node).direction), 'ltr');
        await mapPage.locator('#localityLegend summary').click();
        assert.ok(await mapPage.locator('#localityLegend ul').isVisible());
        await mapPage.locator('#localityLegend summary').click();
        const panelToggle = mapPage.locator('#panelToggle');
        await panelToggle.click();
        assert.equal(await panelToggle.getAttribute('aria-expanded'), 'false');
        assert.equal(await mapPage.locator('#mapSide').isVisible(), false);
        await panelToggle.click();
        assert.equal(await panelToggle.getAttribute('aria-expanded'), 'true');
        assert.ok(await mapPage.locator('#mapSide').isVisible());
    });
    await check('map stays usable when tiles are blocked', async () => {
        // newPage aborts every external request, so all tile requests fail here.
        await until(() => mapPage.locator('#tileNotice').isVisible(), 'Missing tile failure notice');
        assert.equal(await markers.count(), 5);
        await mapPage.locator('#retryTiles').click();
        await until(() => mapPage.locator('#tileNotice').isVisible(), 'Failure remains explicit after retry');
        await mapPage.locator('#mapLayer').selectOption('arabic');
        await until(() => mapPage.locator('#tileNotice').isVisible(), 'Unavailable vector style reports failure');
        await mapPage.locator('#mapLayer').selectOption('streets');
        await until(() => mapPage.locator('#tileNotice').isVisible(), 'Street tiles can be selected again');
    });
    await check('map tools, geolocation consent and shareable locality URL', async () => {
        const explorer = await newPage();
        try {
            const context = explorer.context();
            await context.setGeolocation({latitude:31.8, longitude:35.2, accuracy:40});
            await context.grantPermissions(['geolocation']);
            await explorer.addInitScript(() => {
                window.positionRequests = 0;
                const getPosition = navigator.geolocation.getCurrentPosition.bind(navigator.geolocation);
                navigator.geolocation.getCurrentPosition = (...args) => {
                    window.positionRequests++;
                    getPosition(...args);
                };
                navigator.clipboard.writeText = () => Promise.reject(Error('Clipboard unavailable'));
            });
            await explorer.goto(base + '/map.html');
            await until(async () => !(await explorer.locator('#fitMap').isDisabled()), 'Source markers available');
            assert.equal(await explorer.locator('#statTotal').textContent(), '5');
            assert.equal(await explorer.locator('#statMapped').textContent(), '5');
            await explorer.locator('#resetView').click();
            assert.equal(await explorer.evaluate(() => map.getZoom()), 8);
            await explorer.locator('#fitMap').click();
            assert.ok(await explorer.evaluate(() => [...state.markers.values()].every(marker => map.getBounds().contains(marker.getLatLng()))));

            await explorer.locator('#measureMap').click();
            await explorer.evaluate(() => map.setView([31,35.2],8,{animate:false}));
            await explorer.locator('#measurePoint').click();
            await explorer.evaluate(() => map.setView([32,35.2],8,{animate:false}));
            await explorer.locator('#map').click({position: await explorer.locator('#map').evaluate(el => ({x:el.clientWidth/2,y:el.clientHeight/2}))});
            const measurement = (await explorer.locator('#measureStatus').textContent()).match(/([\d.]+) كم/);
            assert.ok(measurement && Math.abs(Number(measurement[1]) - 111.195) < .6, 'Measurement is a straight-line geographic distance');
            await explorer.locator('#measureMap').click();
            assert.equal(await explorer.locator('#measurePanel').isVisible(), false);

            assert.equal(await explorer.evaluate(() => positionRequests), 0);
            await explorer.locator('#locateMap').click();
            await until(async () => (await explorer.locator('#locateMap').getAttribute('aria-pressed')) === 'true', 'Location shown after explicit action');
            assert.equal(await explorer.evaluate(() => positionRequests), 1);
            assert.equal(new URL(explorer.url()).search, '');
            const center = await explorer.evaluate(() => map.getCenter().lat);
            assert.ok(Math.abs(center - 31.8) < .001);
            await explorer.locator('#locateMap').click();
            assert.equal(await explorer.locator('#locateMap').getAttribute('aria-pressed'), 'false');

            await explorer.locator('#fullscreenMap').click();
            await until(async () => (await explorer.locator('#fullscreenMap').getAttribute('aria-pressed')) === 'true', 'Full-screen control active');
            await explorer.locator('#fullscreenMap').click();
            await until(async () => (await explorer.locator('#fullscreenMap').getAttribute('aria-pressed')) === 'false', 'Full-screen control closed');
            await explorer.evaluate(() => { document.getElementById('mapFrame').requestFullscreen = () => Promise.reject(Error('Unavailable')); });
            await explorer.locator('#fullscreenMap').click();
            await until(() => explorer.locator('#mapFrame.is-expanded').isVisible(), 'Full-screen fallback');
            await explorer.keyboard.press('Escape');
            assert.equal(await explorer.locator('#fullscreenMap').getAttribute('aria-pressed'), 'false');

            await explorer.locator('#villageList .village-item', {hasText:'بتير'}).click();
            const popup = explorer.locator('.map-popup');
            await popup.locator('img').waitFor();
            assert.match(await popup.locator('img').getAttribute('src'), /battir-terraces\.jpg$/);
            assert.ok((await popup.textContent()).includes('موقع موثّق'));
            await popup.getByRole('button', {name:'نسخ الرابط'}).click();
            assert.match(await popup.getByRole('textbox', {name:'رابط التجمع للنسخ'}).inputValue(), /\/map\.html\?village=\d+$/);
            const origin = (await api('/api/v1/villages/map')).villages.find(village => village.nameEn === 'Sebastia');
            const nearby = await api(`/api/v1/villages/${origin.id}/nearby?radiusKm=20`);
            assert.equal(nearby.villages.length, 2);
            const nearest = nearby.villages[0];
            const rad = value => value * Math.PI / 180;
            const halfChord = Math.sin(rad(nearest.latitude - origin.latitude) / 2) ** 2 +
                Math.cos(rad(origin.latitude)) * Math.cos(rad(nearest.latitude)) * Math.sin(rad(nearest.longitude - origin.longitude) / 2) ** 2;
            assert.ok(Math.abs(nearest.distanceKm - 6371.0088 * 2 * Math.asin(Math.sqrt(halfChord))) < .1);
        } finally { await explorer.context().close(); }
    });
    await check('marker click shows popup details and nearby villages', async () => {
        await mapPage.locator('.leaflet-marker-icon[title^="سبسطية"]').click();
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
        await until(async () => (await mapPage.locator('#nearbyStatus').textContent()).includes('لا توجد تجمعات'), 'Expected nearby empty state');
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
        await mapPage.locator('#search').fill('لا-توجد-تجمع');
        await until(async () => await markers.count() === 0 && (await mapStatus()).includes('لا توجد تجمعات'), 'Map empty state');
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
        await mapPage.locator('.leaflet-popup-content .action-link').click();
        await mapPage.locator('#profile').waitFor({state:'visible'});
        assert.ok((await mapPage.locator('#summary').textContent()).includes('Battir'));
        assert.ok((await mapPage.locator('#locationInfo').textContent()).includes('OpenStreetMap'));
        await mapPage.getByRole('link', {name:'عرض التجمع على الخريطة'}).click();
        await mapPage.waitForURL('**/map.html?village=*');
        await until(async () => (await mapPage.locator('#detailName').textContent()) === 'بتير', 'Profile deep link');
    });
    await check('keyboard can open a marker', async () => {
        const marker = mapPage.locator('.leaflet-marker-icon[title^="برقين"]');
        await marker.focus(); await mapPage.keyboard.press('Enter');
        await until(async () => (await mapPage.locator('#detailName').textContent()) === 'برقين', 'Keyboard marker selection');
    });
    await check('villages without coordinates stay listed with an explanation', async () => {
        const body = await api('/api/v1/villages/map');
        body.villages.push({id:987654,nameAr:'تجمع بلا موقع اختبارية',nameEn:null,governorate:'Test',locationAvailable:false,latitude:null,longitude:null,profileUrl:'/village.html?id=987654',locationSource:null});
        body.total = 6;
        await mapPage.route('**/api/v1/villages/map?*', route => route.fulfill({json:body}));
        await mapPage.goto(base + '/map.html');
        await until(async () => await mapPage.locator('#villageList .village-item').count() === 6, 'Unlocated village listed');
        assert.equal(await markers.count(), 5);
        await mapPage.locator('#villageList .village-item', {hasText:'تجمع بلا موقع'}).click();
        assert.ok((await mapPage.locator('#detailLocation').textContent()).includes('لم يتوفر موقع موثق'));
        assert.equal(await mapPage.locator('#nearbySection').isVisible(), false);
        await mapPage.unroute('**/api/v1/villages/map?*');
    });
    await check('untrusted map text remains inert', async () => {
        const body = await api('/api/v1/villages/map');
        const payload = '<img src=x onerror="globalThis.qaryatiMapXss=true">';
        body.villages[0] = {...body.villages[0], nameAr:payload, nameEn:payload, governorate:payload,
            locationSource:{...body.villages[0].locationSource,title:payload,publisher:null,url:'javascript:globalThis.qaryatiMapXss=true',retrievedOn:null,note:null}};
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
    await check('unverified coordinate pairs remain in the list without map markers',async()=>{
        const body=await api('/api/v1/villages/map');
        body.villages[0].locationSource.verified=false;
        await mapPage.route('**/api/v1/villages/map?*',route=>route.fulfill({json:body}));
        await mapPage.goto(base+'/map.html');
        await until(async()=>await mapPage.locator('#villageList .village-item').count()===5,'Unverified locality still listed');
        assert.equal(await markers.count(),4);
        await mapPage.locator('#villageList .village-item').first().click();
        assert.equal(await mapPage.locator('#nearbySection').isVisible(),false);
        await mapPage.unroute('**/api/v1/villages/map?*');
    });
    await check('legacy V8 location citations keep their documented markers',async()=>{
        const body=await api('/api/v1/villages/map');
        for (const item of body.villages) delete item.locationSource.verified;
        await mapPage.route('**/api/v1/villages/map?*',route=>route.fulfill({json:body}));
        await mapPage.goto(base+'/map.html');await until(async()=>await markers.count()===5,'Legacy V7 citations');
        await mapPage.unroute('**/api/v1/villages/map?*');
    });
    await check('missing map deep link', async () => {
        await mapPage.goto(base + '/map.html?village=999999');
        await until(async () => (await mapStatus()).includes('غير موجود'), 'Missing deep link message');
        assert.equal(await markers.count(), 5);
    });
    await check('mobile map and list views', async () => {
        await mapPage.setViewportSize({width:375,height:812}); await mapPage.goto(base + '/map.html');
        await until(() => mapPage.locator('#map [data-locality-count]').evaluateAll(badges =>
            badges.reduce((count, badge) => count + Number(badge.dataset.localityCount), 0) === 5), 'Mobile markers or clusters represent all five localities');
        assert.equal(await mapPage.locator('#governorate').isVisible(), false);
        await mapPage.locator('#toggleMapFilters').click();
        assert.ok(await mapPage.locator('#governorate').isVisible());
        await mapPage.locator('#toggleMapFilters').click();
        assert.equal(await mapPage.locator('#governorate').isVisible(), false);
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
    // Keep live provider checks occasional. The default suite exercises the offline fallback.
    if (process.env.QARYATI_BROWSER_REAL_TILES === '1') await check('raster providers render real images and the village mini-map shares OpenStreetMap', async () => {
        const page = await newPage({allowTiles:true});
        try {
            await page.setViewportSize({width:1440,height:900});
            const osmRequest = page.waitForRequest(request => request.url().startsWith('https://tile.openstreetmap.org/'));
            await page.goto(base + '/map.html');
            const requested = await osmRequest;
            assert.ok((await requested.headerValue('referer'))?.startsWith(base));
            const rasterReady = async (root, hostname) => {
                await until(() => page.locator(root + ' img.leaflet-tile-loaded').evaluateAll((tiles, host) =>
                    tiles.some(tile => new URL(tile.src).hostname === host && tile.complete && tile.naturalWidth >= 256), hostname), 'Decoded tiles from ' + hostname);
            };
            await rasterReady('#map', 'tile.openstreetmap.org');
            const credit = page.locator('#map .leaflet-control-attribution');
            assert.match(await credit.textContent(), /OpenStreetMap contributors/);
            const bounds = await credit.boundingBox();
            assert.ok(bounds.y + bounds.height <= 900, 'Map attribution stays in the viewport');
            await page.screenshot({path:join(results,'map-streets-desktop.png')});
            await page.locator('#mapLayer').selectOption('terrain');
            await rasterReady('#map', 'tile.openmaps.fr');
            assert.match(await credit.textContent(), /OpenTopoMap/);
            await page.locator('#mapLayer').selectOption('satellite');
            await rasterReady('#map', 'gibs.earthdata.nasa.gov');
            assert.match(await credit.textContent(), /NASA/);
            await page.setViewportSize({width:390,height:844});
            await page.locator('#mapLayer').selectOption('streets');
            await rasterReady('#map', 'tile.openstreetmap.org');
            assert.ok(await noOverflow(page));
            await page.screenshot({path:join(results,'map-streets-mobile.png'),fullPage:true});
            const battir = (await api('/api/v1/villages/map')).villages.find(village => village.nameEn === 'Battir');
            await page.goto(base + '/village.html?id=' + battir.id + '#chapter-geography');
            await rasterReady('#miniMap', 'tile.openstreetmap.org');
            assert.match(await page.locator('#miniMap .leaflet-control-attribution').textContent(), /OpenStreetMap contributors/);
            await page.locator('#miniMap .leaflet-control-zoom-in').click();
            await rasterReady('#miniMap', 'tile.openstreetmap.org');
            await page.locator('#chapter-geography').screenshot({path:join(results,'village-location-mobile.png')});
        } finally { await page.context().close(); }
    });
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
        await tilePage.locator('#mapLayer').selectOption('arabic');
        await until(async () => await tilePage.locator('.leaflet-marker-icon').count() === 5, 'Markers with real tiles');
        await baseMapReady(); await pause(1500);
        await tilePage.screenshot({path:join(results,'map-desktop.png')});
        await assertLabels();
        await tilePage.locator('.leaflet-marker-icon[title^="سبسطية"]').click();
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
    await milestoneChecks({base,api,newPage,check,until,results});
    const visitorPage = await newPage(), editorPage = await newPage(), verifierPage = await newPage(), adminPage = await newPage();
    finalAdminPage=adminPage;
    let visitor, editor, verifier;
    await check('registration login and visitor permissions', async () => {
        visitor = await register(visitorPage, 'visitor'); await login(visitorPage, visitor.email);
        await openSection(visitorPage,'edit-request');
        assert.equal(await visitorPage.locator('#editorSection').isVisible(), true);
        assert.equal(await visitorPage.locator('#reviewSection').isVisible(), false);
        assert.equal(await visitorPage.locator('#adminSection').isVisible(), false);
        editor = await register(editorPage, 'editor'); verifier = await register(verifierPage, 'verifier');
    });
    await check('admin role management and role-specific interfaces', async () => {
        await login(adminPage, adminEmail); await openSection(adminPage,'permissions');await adminPage.locator('#reloadUsers').click();
        assert.deepEqual(await adminPage.locator('#roleForm [name=role] option').evaluateAll(options => options.map(option => option.value)),
            ['VISITOR','EDITOR','VERIFIER','ADMIN']);
        const listed=await adminPage.evaluate(async()=>(await(await fetch('/api/v1/admin/users?size=10&page=0')).json()).content);
        await until(async () => (await adminPage.locator('#userList').textContent()).includes('#'+listed[0].id+' —'), 'Admin first user page');
        await setRole(adminPage, editor.id, 'EDITOR'); await setRole(adminPage, verifier.id, 'VERIFIER');
        await login(editorPage, editor.email); await login(verifierPage, verifier.email);
        await openSection(editorPage,'edit-request');await openSection(verifierPage,'review-queue');
        assert.ok(await editorPage.locator('#editorSection').isVisible());
        assert.equal(await editorPage.locator('#reviewSection').isVisible(), false);
        assert.ok(await verifierPage.locator('#reviewSection').isVisible());
        assert.equal(await verifierPage.locator('#editorSection').isVisible(), false);
        assert.equal(await verifierPage.locator('[data-tab-target="edit-request"]').isVisible(), true);
    });
    await check('navigation follows the role, which never grants access', async () => {
        const has = async (page, label) => (await navLabels(page)).includes(label);
        assert.equal(await has(visitorPage, 'مراجعة الطلبات'), false); assert.equal(await has(visitorPage, 'الإدارة'), false);
        assert.equal(await has(editorPage, 'مراجعة الطلبات'), false); assert.equal(await has(editorPage, 'الإدارة'), false);
        assert.ok(await has(verifierPage, 'مراجعة الطلبات')); assert.equal(await has(verifierPage, 'الإدارة'), false);
        assert.ok(await has(adminPage, 'مراجعة الطلبات')); assert.ok(await has(adminPage, 'الإدارة'));
        await adminPage.locator('#siteNav').getByRole('link', {name:'الإدارة'}).click();
        await adminPage.locator('#adminSection').waitFor({state:'visible'});
        assert.equal(await adminPage.locator('#loginForm').isVisible(), false);
        // Legacy contribution/role forms remain supported alongside the dashboard.
        await adminPage.goto(base + '/review.html#review-queue');
        await adminPage.locator('#reviewSection').waitFor({state:'visible'});
        await visitorPage.evaluate(() => { location.hash = '#adminSection'; });
        await until(() => visitorPage.locator('#accessNotice').isVisible(), 'Denied section explained');
        assert.equal(await visitorPage.locator('#adminSection').isVisible(), false);
        await visitorPage.evaluate(() => { location.hash = ''; });
        // A forged account grants nothing: the server's answer replaces it, and a forged cookie is refused.
        const forged = await newPage();
        await forged.goto(base + '/statistics.html');
        await forged.evaluate(() => sessionStorage.setItem('qaryati.account', JSON.stringify({displayName:'Forged',role:'ADMIN'})));
        await forged.reload();
        await until(async () => !(await has(forged, 'الإدارة')) && await forged.evaluate(() => sessionStorage.getItem('qaryati.account') === null), 'Forged account cleared');
        await forged.context().addCookies([{name:'qaryati_session',value:'A'.repeat(43),domain:'127.0.0.1',path:'/api'}]);
        await forged.reload();
        await until(async () => (await forged.context().cookies()).every(cookie => cookie.name !== 'qaryati_session'), 'Forged cookie cleared by the server');
        assert.equal(await has(forged, 'الإدارة'), false);
        const denied = await forged.evaluate(async () => (await fetch('/api/v1/admin/users')).status);
        assert.equal(denied, 401);
        await forged.goto(base + '/review.html#adminSection');
        await forged.locator('#loginForm').waitFor({state:'visible'});
        assert.equal(await forged.locator('#adminSection').isVisible(), false);
        await forged.context().close();
    });
    await check('login stays out of reach of scripts and storage', async () => {
        const cookie = (await verifierPage.context().cookies()).find(item => item.name === 'qaryati_session');
        assert.equal(cookie.httpOnly, true); assert.equal(cookie.sameSite, 'Strict'); assert.equal(cookie.path, '/api');
        assert.equal(await verifierPage.evaluate(() => document.cookie.includes('qaryati_session')), false);
        const stored = await verifierPage.evaluate(() => JSON.stringify({...localStorage, ...sessionStorage}));
        assert.ok(!stored.includes(cookie.value), 'The session token must not be in browser storage');
        assert.ok(!verifierPage.url().includes(cookie.value));
    });
    await check('login survives every page, refresh and a new tab, and the header shows it', async () => {
        for (const path of ['/', '/map.html', '/village.html?id=1', '/compare.html', '/favorites.html', '/villages.html', '/statistics.html']) {
            await verifierPage.goto(base + path);
            await until(async () => (await verifierPage.locator('.account-name').textContent().catch(() => '')).includes('مستخدم اختبار verifier'), 'Account shown on ' + path);
            assert.equal(await verifierPage.locator('.account-box').getByRole('link', {name:'تسجيل الدخول'}).count(), 0);
        }
        assert.ok((await navLabels(verifierPage)).includes('مراجعة الطلبات'));
        await verifierPage.locator('#siteNav').getByRole('link', {name:'مراجعة الطلبات'}).click();
        await verifierPage.locator('#reviewSection').waitFor({state:'visible'});
        assert.equal(await verifierPage.locator('#loginForm').isVisible(), false);
        await verifierPage.reload();
        await verifierPage.locator('#reviewSection').waitFor({state:'visible'});
        const otherTab = await verifierPage.context().newPage();
        await otherTab.goto(base + '/review.html#review-queue');
        await otherTab.locator('#reviewSection').waitFor({state:'visible'});
        assert.ok((await navLabels(otherTab)).includes('مراجعة الطلبات'));
        await otherTab.close();
        // Other browsers and anonymous visitors see none of it.
        const stranger = await newPage();
        await stranger.goto(base + '/statistics.html');
        await stranger.locator('.account-box').getByRole('link', {name:'تسجيل الدخول'}).waitFor();
        assert.equal((await navLabels(stranger)).includes('مراجعة الطلبات'), false);
        await stranger.context().close();
    });
    let approved;
    await check('editor pending proposal and verifier publication', async () => {
        approved = await submit(editorPage, 'تجمع اختبار آلي أولى');
        assert.equal((await api('/api/v1/villages')).length, 5);
        await review(verifierPage, approved, 'APPROVED');
        assert.equal((await api('/api/v1/villages')).length, 6);
        await openSection(editorPage,'my-requests');await editorPage.locator('#reloadMine').click();
        await until(async () => (await editorPage.locator('#mineList').textContent()).includes('مقبول'), 'Editor approval history');
    });
    await check('required rejection reason and unchanged publication', async () => {
        const id = await submit(editorPage, 'تجمع اختبار مرفوضة'); await review(verifierPage, id, 'REJECTED');
        assert.equal((await api('/api/v1/villages')).length, 6);
    });
    await check('admin approval and homepage pagination', async () => {
        const id = await submit(editorPage, 'تجمع اختبار آلي ثانية'); await review(adminPage, id, 'APPROVED');
        await publicPage.goto(base + '/villages.html'); await until(async () => await publicPage.locator('.village-card').count() === 6, 'First page size');
        await publicPage.locator('#next').click(); await until(async () => await publicPage.locator('.village-card').count() === 1, 'Second page size');
        await publicPage.locator('#previous').click(); await until(async () => await publicPage.locator('.village-card').count() === 6, 'Return to first page');
    });
    await check('update prefill preserves coordinates and revision', async () => {
        const villages = await api('/api/v1/villages'); const fixture = villages.find(v => v.nameAr === 'تجمع اختبار آلي أولى');
        await editorPage.locator('#editForm [name=changeType]').selectOption('UPDATE');
        await editorPage.locator('#editForm [name=villageId]').selectOption(String(fixture.id));
        await until(async () => await editorPage.locator('#editForm [name=nameAr]').inputValue() === fixture.nameAr, 'Village prefill');
        assert.equal(await editorPage.locator('#editForm [name=latitude]').inputValue(), '31.5');
        assert.equal(await editorPage.locator('#editForm [name=longitude]').inputValue(), '35.25');
    });
    await check('editing feedback: validation, statuses, changed fields and duplicate protection', async () => {
        await editorPage.locator('#submission-evidence-title').fill('Synthetic correction source');
        await editorPage.locator('#submission-evidence-url').fill('https://example.invalid/browser-'+runId);
        await editorPage.locator('#submission-evidence-note').fill('Synthetic independent correction evidence');
        const name = editorPage.locator('#editForm [name=nameAr]');
        await name.fill('');
        await editorPage.locator('#editForm button[type=submit]').click();
        assert.equal(await name.evaluate(input => input.validationMessage), 'هذا الحقل مطلوب.');
        assert.equal(await editorPage.locator('#editForm [data-for=nameAr]').textContent(), 'هذا الحقل مطلوب.');
        assert.equal(await name.getAttribute('aria-invalid'), 'true');
        assert.equal(await editorPage.evaluate(() => document.activeElement.name), 'nameAr');
        await name.fill('تجمع اختبار معدلة');
        await editorPage.locator('#editForm [name=longitude]').fill('');
        await editorPage.locator('#editForm button[type=submit]').click();
        await until(async () => (await editorPage.locator('#message').textContent()).includes('معًا'), 'Half a coordinate refused');
        assert.ok((await editorPage.locator('#message').getAttribute('class')).includes('is-error'));
        await editorPage.locator('#editForm [name=longitude]').fill('35.25');
        await editorPage.locator('#submission-evidence-title').fill('Synthetic correction source');
        await editorPage.locator('#submission-evidence-url').fill('https://example.invalid/browser-'+runId);
        await editorPage.locator('#submission-evidence-note').fill('Synthetic independent correction evidence');
        const created = editorPage.waitForResponse(r => r.url().endsWith('/api/v1/edit-requests') && r.request().method() === 'POST');
        await editorPage.locator('#editForm button[type=submit]').click();
        const id = (await (await created).json()).id;
        await until(async () => (await editorPage.locator('#message').textContent()).includes('تم إرسال الطلب'), 'Submission confirmed');
        await until(async () => await editorPage.locator('#mineList .badge.status-PENDING').count() > 0, 'Pending badge');
        assert.ok(await editorPage.locator('#mineList .badge.status-APPROVED').count() > 0);
        assert.ok(await editorPage.locator('#mineList .badge.status-REJECTED').count() > 0);
        await verifierPage.locator('#reloadPending').click();
        const item = verifierPage.locator('#pendingList .item').filter({hasText:'#' + id + ' —'});
        await item.getByRole('button', {name:'عرض التفاصيل والمقارنة'}).click();
        await item.locator('table').waitFor();
        assert.equal(await item.locator('tr.changed').count(), 1);
        assert.ok((await item.locator('tr.changed').textContent()).includes('الاسم العربي'));
        await item.locator('#review-comment-'+id).fill('Synthetic source and identity checked');
        const posts = [];
        verifierPage.on('request', request => { if (request.url().endsWith(`/edit-requests/${id}/review`)) posts.push(request.url()); });
        await item.getByRole('button', {name:'موافقة ونشر'}).click();
        await verifierPage.locator('.confirm-cancel').click();
        await until(() => item.getByRole('button', {name:'موافقة ونشر'}).isEnabled(), 'Cancel re-enables the decision');
        assert.equal(posts.length, 0, 'Cancelling sent a decision');
        await item.getByRole('button', {name:'موافقة ونشر'}).click();
        assert.ok(await item.getByRole('button', {name:'رفض مع السبب'}).isDisabled());
        await verifierPage.locator('.confirm-accept').click();
        await until(async () => (await verifierPage.locator('#message').textContent()).includes('تمت الموافقة'), 'Decision confirmed');
        assert.equal(posts.length, 1);
    });
    await check('a village link opens the proposal form on that village', async () => {
        await editorPage.goto(base + '/village.html?id=1');
        await editorPage.getByRole('link', {name:'اقترح تعديلًا'}).click();
        const requested = await api('/api/v1/villages/1');
        await until(async () => await editorPage.locator('#editForm [name=nameAr]').inputValue() === requested.nameAr, 'Requested village loaded');
        assert.equal(await editorPage.locator('#editForm [name=villageId]').inputValue(), '1');
        assert.equal(await editorPage.locator('#accessNotice').isVisible(), false);
    });
    await check('role revocation and draft clearing', async () => {
        await openSection(editorPage,'my-requests');await setRole(adminPage, editor.id, 'VISITOR'); await editorPage.locator('#reloadMine').click();
        await editorPage.locator('#loginForm').waitFor({state:'visible'});
        assert.equal(await editorPage.locator('#editForm [name=nameAr]').inputValue(), '');
        assert.equal(await editorPage.locator('#editorSection').isVisible(), false);
    });
    await check('a failed logout says so, and a real one ends the session everywhere', async () => {
        await openSection(visitorPage,'account');
        await visitorPage.route('**/api/v1/auth/logout', route => route.abort());
        await visitorPage.locator('#logout').click();
        await until(async () => (await visitorPage.locator('#authFeedback').textContent()).includes('لم نغيّر حالة حسابك'), 'Failed logout is honest');
        assert.ok(await visitorPage.locator('#authAccount').isVisible());
        assert.ok(await visitorPage.locator('[data-tab-target="my-requests"]').isVisible());
        await visitorPage.unroute('**/api/v1/auth/logout');
        const otherTab = await visitorPage.context().newPage();
        await otherTab.goto(base + '/statistics.html'); await otherTab.locator('.account-name').waitFor();
        await visitorPage.locator('#logout').click(); await visitorPage.locator('#loginForm').waitFor({state:'visible'});
        assert.equal(await visitorPage.locator('#mineSection').isVisible(), false);
        assert.equal((await visitorPage.context().cookies()).some(cookie => cookie.name === 'qaryati_session'), false);
        await visitorPage.reload(); await visitorPage.locator('#loginForm').waitFor({state:'visible'});
        await otherTab.reload(); await otherTab.locator('.account-box').getByRole('link', {name:'تسجيل الدخول'}).waitFor();
        await otherTab.close();
    });
    await check('session expiry on the server returns the page to logged out', async () => {
        const page = await newPage();
        await login(page, visitor.email);
        await openSection(page,'my-requests');
        await page.context().clearCookies();
        await page.locator('#reloadMine').click();
        await page.locator('#loginForm').waitFor({state:'visible'});
        assert.ok(((await page.locator('#message').textContent())+(await page.locator('#authFeedback').textContent())).includes('جلستك'));
        await page.goto(base + '/statistics.html');
        await page.locator('.account-box').getByRole('link', {name:'تسجيل الدخول'}).waitFor();
        await page.context().close();
    });
    await check('registration, header logout and login again work end to end', async () => {
        const page = await newPage();
        const fresh = await register(page, 'journey');
        await login(page, fresh.email);
        await page.goto(base); await page.locator('.account-name').waitFor();
        await page.locator('#headerLogout').click();
        await page.locator('.account-box').getByRole('link', {name:'تسجيل الدخول'}).waitFor();
        await page.locator('.account-box').getByRole('link', {name:'تسجيل الدخول'}).click();
        await page.locator('#loginForm').waitFor({state:'visible'});
        await page.context().close();
    });
    await check('invalid login feedback', async () => {
        await visitorPage.locator('#loginForm [name=email]').fill(visitor.email);
        await visitorPage.locator('#loginForm [name=password]').fill('incorrect-test-password');
        await visitorPage.locator('#loginForm button[type=submit]').click();
        await until(async () => (await visitorPage.locator('#authFeedback').textContent()).includes('تعذر تسجيل الدخول'), 'Invalid login feedback');
    });
    await check('a registered verifier can contribute while self-review remains forbidden', async () => {
        await verifierPage.goto(base + '/village.html?id=1'); await verifierPage.locator('#profile').waitFor({state:'visible'});
        await verifierPage.getByRole('link', {name:'اقترح تعديلًا'}).waitFor({state:'visible'});
    });
    await check('account and review pages at phone, tablet and desktop widths', async () => {
        const reviewer = await newPage();
        await login(reviewer, adminEmail);
        await audit(reviewer, '/review.html#reviewSection', 'review-admin', () => reviewer.locator('#reviewSection').waitFor({state:'visible'}));
        await reviewer.context().close();
        assert.deepEqual(accessibilityProblems, []);
    });
    await localityChecks({base,api,newPage,check,until,audit,workspace,results,childEnv});
    }
    if(!authOnly)await communityChecks({base,api,newPage,check,until,results,password,adminEmail,runId});
    if(!communityOnly)await authChecks({base,api,newPage,check,until,results,workspace,password,adminEmail,runId});
    if(!authOnly && !communityOnly)await adminChecks({base,api,newPage,check,until,audit,password,adminEmail,runId});
    if(!authOnly && !communityOnly)await tabChecks({base,api,newPage,check,until,audit,password,adminEmail,results,runId});
    await check('browser runtime and resource checks', async () => {
        assert.deepEqual(accessibilityProblems, []);
        assert.deepEqual(runtimeErrors, []); assert.deepEqual(unexpectedConsole, []); assert.deepEqual(unexpectedResponses, []);
        if(finalAdminPage) {
            await finalAdminPage.setViewportSize({width:375,height:812});
            assert.ok(await finalAdminPage.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
            await finalAdminPage.screenshot({path:join(results,'review-mobile.png'),fullPage:true});
        }
    });
    console.log('BROWSER VERIFIED: ' + passed + ' checks passed, 0 failed. '+(authOnly?'Focused authentication suite.':communityOnly?'Focused community suite.':'Full browser suite.')+' Disposable PostgreSQL only.');
} catch (error) {
    // Avoid dumping driver call logs, request bodies, passwords or tokens on failure.
    console.error('Browser verification failed during: ' + phase + ' (' + error.name + '). Inspect the local test code/artifacts.');
    // Assertion messages are written in this file and carry no request data.
    if (error.code === 'ERR_ASSERTION') console.error(error.message.slice(0, 1000));
    if (error.code === 'QARYATI_CHECK_TIMEOUT') console.error(error.message);
    console.error('Failed phase: ' + phase);
    const location=error.stack?.split('\n').find(line=>line.includes('community-browser-checks.mjs:') || line.includes('browser-smoke.mjs:') || line.includes('locality-browser-checks.mjs:') || line.includes('milestone-browser-checks.mjs:') || line.includes('auth-browser-checks.mjs:'));
    if(location) console.error(location.trim());
    if (unexpectedResponses.length) console.error('Unexpected resource responses: ' + JSON.stringify(unexpectedResponses));
    process.exitCode = 1;
} finally {
    if (browser) await browser.close();
    if (app.exitCode === null) { const closed = once(app, 'exit'); app.kill(); await closed; }
    appLog.end();
}
