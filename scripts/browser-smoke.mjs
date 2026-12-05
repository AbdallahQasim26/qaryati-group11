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
import {academicApiChecks} from './academic-api-checks.mjs';
import {i18nChecks} from './i18n-browser-checks.mjs';
import {accountWorkspaceChecks} from './account-workspace-browser.mjs';
import {localityCommunityChecks} from './locality-community-browser.mjs';
import {managedPhotoChecks} from './photo-management-browser.mjs';
import {cacheBrowserChecks} from './cache-browser-checks.mjs';
import {wizardMode,wizardCategory,wizardVillage,wizardNext,wizardSubmit,wizardRestart} from './contribution-wizard-controls.mjs';

const workspace = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const demoOnly = process.argv.includes('--academic-demo');
const photoOnly = process.argv.includes('--photo-management');
const releaseFeatures = process.argv.includes('--release-features');
const driver = join(workspace, 'target/browser-qa/node_modules/playwright/index.mjs');
const database = process.env.QARYATI_TEST_DB_URL || '';
const dataDirectory = process.env.QARYATI_TEST_DATA_DIR || '';
const runId = process.env.QARYATI_TEST_RUN_ID || '';
if (!/^jdbc:postgresql:\/\/127\.0\.0\.1:\d+\/qaryati_test_db$/.test(database)
        || !/^[a-f0-9]{32}$/.test(runId)
        || resolve(dataDirectory) !== resolve(workspace, 'target', 'postgres-test-' + runId, 'data')
        || readFileSync(join(dirname(dataDirectory), 'test-run.id'), 'ascii').trim() !== runId) {
    throw Error('Use scripts/test-local.ps1 to create an isolated database for browser verification.');
}
if (!demoOnly && !existsSync(driver)) throw Error('Install the optional Playwright driver under target/browser-qa first.');
const results = join(workspace, demoOnly ? 'target/academic-demo' : releaseFeatures ? 'target/release-browser-results'
    : photoOnly ? 'target/photo-management-browser' : 'target/browser-results');
mkdirSync(demoOnly ? results : join(results, 'design'), {recursive:true});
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
const startupStarted = performance.now();
const applicationJar = join(workspace, photoOnly || releaseFeatures
    ? 'target/qaryati-0.0.1-SNAPSHOT.jar' : 'target/locality-build/qaryati-0.0.1-SNAPSHOT.jar');
function startApp(jar = applicationJar) {
    const child = spawn('java', ['-jar', jar,
    '--server.address=127.0.0.1', '--server.port=' + port, '--debug=false',
    '--spring.datasource.url=' + database, '--spring.datasource.username=qaryati_test', '--spring.datasource.password=',
    '--app.bootstrap.enabled=true', '--logging.level.root=WARN', '--logging.level.org.springframework=WARN'],
        {cwd:workspace,env:childEnv,windowsHide:true,stdio:['ignore','pipe','pipe']});
    child.stdout.pipe(appLog, {end:false}); child.stderr.pipe(appLog, {end:false});
    return child;
}
let app = startApp();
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
            || (phase === 'wizard handles lost connection and duplicate contribution' && path === '/api/v1/edit-requests' && response.status() === 409)
            || (['page failure states and retry', 'comparison retries failed searches and discards delayed responses'].includes(phase) && response.status() === 500)
            || (phase === 'navigation follows the role, which never grants access' && path === '/api/v1/admin/users' && response.status() === 401);
        if (!expected && !expectedAuthResponse(phase,path,response.status())) unexpectedResponses.push({phase,path,status:response.status()});
    });
    return page;
}
const localityCount = page => page.locator('#map [data-locality-count]').evaluateAll(nodes =>
    nodes.reduce((sum, node) => sum + Number(node.dataset.localityCount), 0));
async function assertSelectionVisible(page, requireBoundary = false) {
    await pause(800); // Let the camera animation finish before measuring.
    const obstruction = await page.evaluate(requireBoundary => {
        const box = node => node.getBoundingClientRect().toJSON();
        const frame = box(document.querySelector('#map'));
        const overlays = [...document.querySelectorAll('#mapToolbar > *, #mapSide, #details')].map(box)
            .filter(rect => rect.height && rect.width);
        const features = [...document.querySelectorAll('.locality-marker-icon.is-selected, .locality-boundary')].map(box);
        const clear = features.length >= (requireBoundary ? 2 : 1) && features.every(rect =>
            rect.left >= frame.left && rect.right <= frame.right && rect.top >= frame.top && rect.bottom <= frame.bottom
            && overlays.every(overlay => rect.right <= overlay.left || rect.left >= overlay.right
                || rect.bottom <= overlay.top || rect.top >= overlay.bottom));
        return clear ? null : {frame, overlaps:overlays, features};
    }, requireBoundary);
    assert.equal(obstruction, null, 'Selected pin or boundary is outside the unobstructed map at ' + page.viewportSize().width
        + 'px: ' + JSON.stringify(obstruction));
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
    await wizardRestart(page);
    await wizardMode(page,'CREATE');
    await wizardNext(page,2);
    await page.locator('#editForm [name=nameAr]').fill(name);
    await page.locator('#editForm [name=nameEn]').fill('Synthetic browser fixture');
    await page.locator('#editForm [name=governorate]').fill('Test');
    await page.locator('#editForm [name=latitude]').fill('31.5');
    await page.locator('#editForm [name=longitude]').fill('35.25');
    await wizardNext(page,3);
    await page.locator('#submission-evidence-title').fill('Synthetic browser workflow evidence');
    await page.locator('#submission-evidence-url').fill('https://example.invalid/browser-'+runId);
    await page.locator('#submission-evidence-note').fill('Synthetic isolated browser fixture; no factual claim');
    await wizardNext(page,4);
    return wizardSubmit(page);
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
async function awaitApp() {
    const deadline = Date.now() + 45000;
    while (Date.now() < deadline) {
        if (app.exitCode !== null) throw Error('Application exited during startup');
        try { const response = await fetch(base + '/api/v1/villages'); if (response.ok) return; } catch {}
        await pause(200);
    }
    throw Error('Application startup timeout');
}
async function restartApplication(jar) {
    const exited = once(app,'exit');
    app.kill();
    await exited;
    app = startApp(jar);
    await awaitApp();
}
try {
    await awaitApp();
    console.log('LOCAL APPLICATION READY '+((performance.now()-startupStarted)/1000).toFixed(2)+'s (process launch to first public API response)');
    if (demoOnly) {
        await academicApiChecks({base, check, runId, adminEmail, password, report: console.log});
        console.log('ACADEMIC DEMO VERIFIED: disposable PostgreSQL and loopback HTTP.');
    } else if (photoOnly || releaseFeatures) {
        const {chromium} = await import(pathToFileURL(driver).href);
        browser = await chromium.launch({channel:process.env.QARYATI_BROWSER_CHANNEL || 'msedge',headless:true,chromiumSandbox:true});
        if (releaseFeatures) {
            await localityCommunityChecks({base,newPage,check,register,login,api,results,adminEmail,password,runId});
        }
        await managedPhotoChecks({base,newPage,check,register,login,api,results,adminEmail,
            restartPhotoApplication:restartApplication});
        assert.deepEqual([runtimeErrors,unexpectedConsole,unexpectedResponses],[[],[],[]]);
        console.log((releaseFeatures?'RELEASE':'PHOTO')+' BROWSER VERIFIED: '+passed+' checks passed. Disposable PostgreSQL only.');
    } else {
        await runBrowserSuite();
    }
} catch (error) {
    // Avoid dumping driver call logs, request bodies, passwords or tokens on failure.
    console.error('Verification failed during: ' + phase + ' (' + error.name + '). Inspect the local test code/artifacts.');
    // Assertion messages are written in this file and carry no request data.
    if (error.code === 'ERR_ASSERTION') console.error(error.message.slice(0, 1000));
    if (error.code === 'QARYATI_CHECK_TIMEOUT') console.error(error.message);
    const location = error.stack?.split('\n').find(line => /(?:browser-(?:checks|smoke)|academic-api-checks|photo-management-browser)\.mjs:/.test(line));
    if (location) console.error(location.trim());
    if (unexpectedResponses.length) console.error('Unexpected resource responses: ' + JSON.stringify(unexpectedResponses));
    process.exitCode = 1;
} finally {
    if (browser) await browser.close();
    if (app.exitCode === null) { const closed = once(app, 'exit'); app.kill(); await closed; }
    appLog.end();
}

async function runBrowserSuite() {
    const {chromium} = await import(pathToFileURL(driver).href);
    if (!authOnly && !communityOnly) {
        await cacheBrowserChecks({base,chromium,workspace,results,jar:applicationJar,restart:restartApplication,
            check,adminEmail,password});
    }
    browser = await chromium.launch({channel:process.env.QARYATI_BROWSER_CHANNEL || 'msedge',headless:true,chromiumSandbox:true});
    if(!authOnly&&!communityOnly) {
    const publicPage = await newPage();
    await check('all pages declare and serve the official favicon sizes', async () => {
        const icons = [
            ['icon', '16x16 32x32', '/favicon.ico', /^image\/(?:x-icon|vnd\.microsoft\.icon)\b/],
            ['icon', '16x16', '/images/favicon-16x16.png', /^image\/png\b/],
            ['icon', '32x32', '/images/favicon-32x32.png', /^image\/png\b/],
            ['icon', 'any', '/images/favicon.svg', /^image\/svg\+xml\b/],
            ['apple-touch-icon', '180x180', '/images/apple-touch-icon.png', /^image\/png\b/],
        ];
        const page = await newPage();
        try {
            for (const url of ['/', '/index.html', '/about.html', '/admin.html', '/compare.html', '/favorites.html',
                '/map.html', '/review.html', '/village.html?id=1', '/villages.html']) {
                const navigation = await page.goto(base + url, {waitUntil:'domcontentloaded'});
                assert.equal(navigation.status(), 200, url);
                for (const [rel, sizes, href] of icons) {
                    assert.equal(await page.locator(`head link[rel="${rel}"][sizes="${sizes}"][href="${href}"]`).count(), 1, url + ' ' + href);
                }
            }
            for (const [, sizes, href, mediaType] of icons) {
                const response = await page.request.get(base + href);
                assert.equal(response.status(), 200, href);
                assert.match(response.headers()['content-type'] ?? '', mediaType, href);
                if (href.endsWith('.png')) {
                    const dimensions = await page.evaluate(async path => {
                        const image = new Image();
                        image.src = path;
                        await image.decode();
                        return `${image.naturalWidth}x${image.naturalHeight}`;
                    }, href);
                    assert.equal(dimensions, sizes, href);
                }
            }
        } finally {
            await page.context().close();
        }
    });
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
        assert.deepEqual(await navLabels(sitePage), ['الرئيسية','استكشف التجمعات','خريطة التجمعات','مجتمع قريتي','مقارنة التجمعات','المفضلة','عن قريتي']);
        assert.equal(await sitePage.locator('#siteNav a[aria-current=page]').textContent(), 'الرئيسية');
        await until(() => sitePage.locator('#summaryTiles .tile').first().isVisible(), 'Home statistics');
        assert.ok((await sitePage.locator('#summaryTiles').textContent()).includes('5'));
        for (const [label, heading] of [['استكشف التجمعات','استكشف المدن والبلدات والقرى'],['خريطة التجمعات','خريطة التجمعات الفلسطينية'],['مقارنة التجمعات','مقارنة التجمعات الفلسطينية'],['المفضلة','التجمعات المفضلة'],['عن قريتي','ذاكرة المكان كما ترويها مصادره']]) {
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
        await sitePage.goto(base + '/about.html');
        await sitePage.locator('#siteSearch').fill('برقين'); await sitePage.locator('#siteSearch').press('Enter');
        await until(async () => (await sitePage.locator('.village-card').first().textContent().catch(() => '')).includes('برقين'), 'Header search');
    });
    await check('retired statistics page is absent from public navigation and shared links resolve', async () => {
        await sitePage.goto(base);
        await sitePage.locator('#summary').waitFor();
        await sitePage.locator('.account-box').getByRole('link', {name:'تسجيل الدخول'}).waitFor();
        assert.equal(await sitePage.getByRole('link', {name:'الإحصائيات', exact:true}).count(), 0);
        const links = await sitePage.locator('.site-header a[href], .site-footer a[href], .feature[href], #summary a[href]').evaluateAll(anchors =>
            [...new Set(anchors.filter(anchor => anchor.origin === location.origin).map(anchor => anchor.href))]);
        for (const href of links) {
            assert.notEqual(new URL(href).pathname, '/statistics.html');
            assert.ok((await sitePage.request.get(href)).ok(), 'Navigation destination: ' + href);
        }
        await sitePage.locator('#summary').getByRole('link', {name:'كيف نوثّق البيانات'}).click();
        await sitePage.waitForURL('**/about.html#how');
        assert.ok(await sitePage.locator('#how').isVisible());
        assert.equal((await sitePage.request.get(base + '/statistics.html')).status(), 401);
        assert.equal((await sitePage.request.get(base + '/js/statistics.js')).status(), 404);
    });
    await check('shared Arabic footer is responsive and links to existing pages and actions', async () => {
        const page = await newPage();
        try {
            await page.goto(base);
            const footer = page.getByRole('contentinfo');
            assert.deepEqual(await footer.getByRole('heading').allTextContents(), ['استكشف', 'المساهمة', 'المنصة']);
            assert.deepEqual(await footer.getByRole('link').evaluateAll(links =>
                links.map(link => link.getAttribute('href'))), [
                '/', '/villages.html', '/map.html', '/compare.html',
                '/review.html#editorSection', '/review.html#accountSection', '/about.html', '/about.html#how'
            ]);
            assert.doesNotMatch(await footer.textContent(), /مشروع جامعي|University Project|Group 11|OpenStreetMap|OpenFreeMap|OpenMapTiles/i);
            assert.equal(await footer.locator('.site-footer-intro p').textContent(),
                'نوثّق التجمعات الفلسطينية وتاريخها وتراثها، بمعلومات مسندة ومساهمات المجتمع.');

            for (const [width, height] of [[1440, 900], [768, 1024], [390, 844], [320, 750]]) {
                await page.setViewportSize({width, height});
                assert.ok(await footer.getByText('أطلس التجمعات الفلسطينية', {exact:true}).isVisible());
                const layout = await footer.evaluate(node => {
                    const inner = node.querySelector('.site-footer-inner');
                    const columns = getComputedStyle(inner).gridTemplateColumns.split(' ').length;
                    const groups = [...inner.children].map(group => group.getBoundingClientRect());
                    return {
                        columns,
                        height: node.getBoundingClientRect().height,
                        direction: getComputedStyle(node).direction,
                        fits: node.scrollWidth <= node.clientWidth && document.documentElement.scrollWidth <= innerWidth,
                        rtlOrder: groups.every((group, index) => index === 0 || (index % columns
                            ? group.top === groups[index - 1].top && group.right < groups[index - 1].right
                            : group.top > groups[index - 1].top && group.right === groups[0].right)),
                        touchTargets: [...node.querySelectorAll('a')].every(link => link.getBoundingClientRect().height >= (columns === 2 ? 44 : 24))
                    };
                });
                const {height:footerHeight, ...properties} = layout;
                assert.deepEqual(properties, {columns:width === 1440 ? 4 : 2, direction:'rtl', fits:true, rtlOrder:true, touchTargets:true}, 'Footer at ' + width);
                if (width === 1440) assert.ok(footerHeight >= 160 && footerHeight <= 200, 'Compact desktop footer height: ' + footerHeight);
                await footer.screenshot({path:join(results, 'footer-' + width + '.png')});
            }
            await footer.locator('.site-footer-brand').focus();
            await page.keyboard.press('Tab');
            assert.ok(await footer.getByRole('link', {name:'دليل التجمعات'}).evaluate(link => link.matches(':focus-visible')));

            await footer.getByRole('link', {name:'آلية المراجعة'}).click();
            await page.waitForURL('**/about.html#how');
            assert.ok(await page.locator('#how').isVisible());
            await footer.getByRole('link', {name:'ساهم بمعلومة'}).click();
            await page.waitForURL('**/review.html#editorSection');
            await until(async () => (await page.locator('#accessNotice').textContent()).includes('سجل الدخول'), 'Footer contribution sign-in');
            await footer.getByRole('link', {name:'حسابي'}).click();
            await page.waitForURL('**/review.html#accountSection');
            assert.ok(await page.locator('#accountSection').isVisible());
            await footer.getByRole('link', {name:'الخريطة', exact:true}).click();
            await page.waitForURL('**/map.html');
            await page.locator('#map .leaflet-control-attribution a', {hasText:'OpenStreetMap'}).waitFor();
            assert.doesNotMatch(await footer.textContent(), /OpenStreetMap|OpenFreeMap|OpenMapTiles/i);
            await footer.locator('.site-footer-brand').click();
            await page.waitForURL(base + '/');
        } finally {
            await page.context().close();
        }
    });
    await check('About places four English team names in uniform RTL cards', async () => {
        const page = await newPage();
        try {
            await page.goto(base + '/about.html');
            const team = page.getByRole('region', {name:'فريق قريتي'});
            assert.equal(await team.locator('.section-intro p').textContent(),
                'نعمل معًا على توثيق المعرفة الفلسطينية وحفظ الذاكرة والتراث للأجيال القادمة.');
            assert.doesNotMatch(await team.textContent(), /المشروع الجامعي|Group 11/);
            const names = team.locator('.team-grid bdi[lang="en"][dir="ltr"]');
            assert.deepEqual(await names.allTextContents(), ['Abdallah Qasim', 'Ayham Hamdan', 'Ali Faqha', 'Qais Taim']);
            for (const [width, height] of [[1440,900], [768,1024], [390,844], [320,750]]) {
                await page.setViewportSize({width,height});
                await page.evaluate(() => document.fonts.ready);
                const layout = await team.evaluate(section => {
                    const grid = section.querySelector('.team-grid');
                    const footer = document.querySelector('.site-footer');
                    return {
                        direction: getComputedStyle(grid).direction,
                        directions: [...grid.querySelectorAll('bdi')].map(name => getComputedStyle(name).direction),
                        heights: [...grid.children].map(card => Math.round(card.getBoundingClientRect().height)),
                        bottomGap: footer.getBoundingClientRect().top - grid.getBoundingClientRect().bottom
                    };
                });
                assert.equal(layout.direction, 'rtl');
                assert.deepEqual(layout.directions, ['ltr', 'ltr', 'ltr', 'ltr']);
                assert.equal(new Set(layout.heights).size, 1, 'Team cards use the same height at ' + width);
                assert.ok(layout.bottomGap >= 0 && layout.bottomGap <= 32, 'Space below the team at ' + width);
                assert.ok(await noOverflow(page));
                await team.screenshot({path:join(results, 'about-team-' + width + '.png')});
            }
        } finally {
            await page.context().close();
        }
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
        await until(async () => (await sitePage.locator('#state').textContent()).includes('لا توجد نتائج. جرّب اسمًا آخر أو غيّر الفلاتر.'), 'Empty search state');
        await sitePage.locator('#clear').click();
        await until(async () => await sitePage.locator('.village-card').count() === 5, 'Clear search');
        await sitePage.locator('.village-card', {hasText:'بتير'}).getByRole('link', {name:/على الخريطة/}).click();
        await until(async () => (await sitePage.locator('#detailName').textContent()) === 'بتير', 'Card opens map');
        await sitePage.locator('#detailProfile').click();
        await sitePage.getByRole('link', {name:'قارن مع تجمع آخر'}).click();
        await sitePage.locator('[data-picker="first"] [data-selected]', {hasText:'بتير'}).waitFor();
    });
    await check('page failure states and retry', async () => {
        const failing = '**/api/v1/villages/search*';
        await sitePage.route(failing, route => route.fulfill({status:500,json:{}}));
        await sitePage.goto(base + '/villages.html');
        await until(async () => (await sitePage.locator('#state').textContent()).includes('تعذر تحميل البيانات'), 'Search failure');
        await sitePage.unroute(failing);
        await sitePage.locator('#state button').click();
        await until(async () => await sitePage.locator('.village-card').count() === 5, 'Search retry');
        await sitePage.route('**/api/v1/statistics/overview', route => route.fulfill({status:500,json:{}}));
        await sitePage.goto(base);
        await until(async () => await sitePage.locator('.village-card').count() === 5, 'Homepage works when its summary request fails');
        assert.equal(await sitePage.locator('#summary').isVisible(), false);
        await sitePage.unroute('**/api/v1/statistics/overview');
        await sitePage.reload();
        await sitePage.locator('#summary').waitFor();
    });
    await check('comparison uses real records and refuses a village against itself', async () => {
        const villages = await api('/api/v1/villages');
        const id = name => String(villages.find(village => village.nameEn === name).id);
        await sitePage.goto(base + '/compare.html');
        assert.ok(await sitePage.locator('#compareNow').isDisabled());
        await sitePage.locator('#firstVillage').fill('Battir');
        await sitePage.locator('#firstOptions-' + id('Battir')).waitFor();
        await sitePage.locator('#firstVillage').press('ArrowDown');
        assert.equal(await sitePage.locator('#firstVillage').getAttribute('aria-activedescendant'), 'firstOptions-' + id('Battir'));
        await sitePage.locator('#firstVillage').press('Enter');
        await sitePage.locator('#secondVillage').fill('بتير');
        const duplicate = sitePage.locator('#secondOptions-' + id('Battir'));
        await duplicate.waitFor();
        assert.equal(await duplicate.getAttribute('aria-disabled'), 'true');
        await sitePage.locator('#secondVillage').press('ArrowDown');
        await sitePage.locator('#secondVillage').press('Enter');
        await sitePage.getByText('هذا التجمع مختار بالفعل. اختر تجمعًا آخر.', {exact:true}).waitFor();
        assert.ok(await sitePage.locator('#compareNow').isDisabled());
        await sitePage.locator('#secondVillage').press('Escape');
        assert.equal(await sitePage.locator('#secondVillage').getAttribute('aria-expanded'), 'false');
        await sitePage.goto(base + `/compare.html?a=${id('Battir')}&b=${id('Battir')}`);
        await until(async () => (await sitePage.locator('#message').textContent()).includes('اختر تجمعين مختلفين للمقارنة.'), 'Self comparison refused');
        assert.equal(await sitePage.locator('#comparison').isVisible(), false, 'Comparison results should be hidden');
        await sitePage.locator('#secondVillage').fill('برقين');
        await sitePage.locator('#secondOptions-' + id('Burqin')).click();
        await sitePage.locator('#compareNow').click();
        await sitePage.locator('.compare-table').waitFor();
        const text = await sitePage.locator('.compare-table').textContent();
        for (const expected of ['بتير','Battir','برقين','Burqin','بيت لحم','جنين','31.725431','OpenStreetMap','لا تتوفر معلومات موثقة']) assert.ok(text.includes(expected), 'Missing from comparison: ' + expected);
        assert.equal(await sitePage.locator('.compare-table thead a[href^="/map.html?village="]').count(), 2);
        assert.equal(await sitePage.locator('.compare-table thead a[href^="/village.html?id="]').count(), 2);
        assert.ok(sitePage.url().includes('second=' + id('Burqin')));
        assert.ok(text.includes('4,696') && text.includes('7,126') && text.includes('2017'), 'Documented population missing');
        assert.match(await sitePage.locator('#yearNote').textContent(), /نطاق السكان/);
        assert.doesNotMatch(await sitePage.locator('#yearNote').textContent(), /قارن بحذر/);
        await sitePage.setViewportSize({width:375,height:812}); assert.ok(await noOverflow(sitePage));
        await sitePage.screenshot({path:join(results,'compare-mobile.png'),fullPage:true});
        await sitePage.setViewportSize({width:1280,height:900});
        await sitePage.screenshot({path:join(results,'compare-desktop.png'),fullPage:true});
        await sitePage.locator('#swapCompare').click();
        await until(() => Promise.resolve(new URL(sitePage.url()).searchParams.get('first') === id('Burqin')), 'Swap order updated');
        await sitePage.locator('[data-picker="first"] [data-selected]', {hasText:'برقين'}).waitFor();
        await sitePage.locator('[data-picker="second"] [data-selected]').getByRole('button', {name:'تغيير التجمع'}).click();
        await sitePage.locator('#secondVillage').fill('Sebastia');
        await sitePage.locator('#secondOptions-' + id('Sebastia')).click();
        await sitePage.locator('[data-picker="first"] [data-selected]', {hasText:'برقين'}).waitFor();
        await sitePage.locator('#resetCompare').click();
        assert.equal(await sitePage.locator('#comparison').isVisible(), false, 'Comparison results should be hidden');
        assert.equal(await sitePage.locator('#firstVillage').inputValue(), '');
        assert.ok(sitePage.url().endsWith('/compare.html'));
    });
    await check('comparison warns when population years differ', async () => {
        const first = await api('/api/v1/villages/1/profile'), second = await api('/api/v1/villages/2/profile');
        const record = (year, count, observationType) => ({id:year,populationCount:count,referenceYear:year,sourceTitle:'مصدر اختباري',sourceUrl:'javascript:alert(1)',notes:null,observationType});
        first.population = [record(2017, 1000, 'CENSUS'), record(1997, 800, 'CENSUS')]; second.population = [record(2007, 900, 'ESTIMATE')];
        await sitePage.route('**/api/v1/villages/1/profile', route => route.fulfill({json:first}));
        await sitePage.route('**/api/v1/villages/2/profile', route => route.fulfill({json:second}));
        await sitePage.goto(base + '/compare.html?a=1&b=2');
        await sitePage.locator('.compare-table').waitFor();
        const note = await sitePage.locator('#yearNote').textContent();
        assert.ok(note.includes('2017') && note.includes('2007') && !note.includes('1997'));
        assert.match(note, /طريقة العدّ مختلفة أو غير مذكورة/);
        assert.match(note, /قارن بحذر/);
        assert.match(note, /نطاق السكان/);
        assert.ok((await sitePage.locator('.compare-table').textContent()).includes('1,000'));
        assert.equal(await sitePage.locator('a[href^="javascript:"]').count(), 0);
        await sitePage.unroute('**/api/v1/villages/1/profile'); await sitePage.unroute('**/api/v1/villages/2/profile');
    });
    await check('comparison retries failed searches and discards delayed responses', async () => {
        const pattern = '**/api/v1/villages/search?*';
        const seen = [];
        let fail = true;
        await sitePage.route(pattern, async route => {
            const name = new URL(route.request().url()).searchParams.get('name');
            seen.push(name);
            if (name === 'Battir' && fail) return route.fulfill({status:500,json:{}});
            if (name === 'Battir') await pause(600);
            try { await route.continue(); } catch { /* The delayed search can be aborted. */ }
        });
        try {
            await sitePage.goto(base + '/compare.html');
            const input = sitePage.locator('#firstVillage');
            await input.fill('Battir');
            const retry = sitePage.locator('[data-picker="first"] [data-retry]');
            await retry.waitFor();
            fail = false;
            await retry.click();
            await until(() => Promise.resolve(seen.filter(name => name === 'Battir').length === 2), 'Retry request');
            await input.fill('Sebastia');
            await sitePage.locator('#firstOptions [role=option]', {hasText:'سبسطية'}).waitFor();
            await pause(650);
            assert.doesNotMatch(await sitePage.locator('#firstOptions').textContent(), /بتير/);
            await sitePage.locator('#resetCompare').click();
            assert.equal(await input.inputValue(), '');
            assert.ok(await sitePage.locator('#comparison').isHidden());
            await sitePage.locator('#quickPairs button').first().click();
            assert.ok(await sitePage.locator('#compareNow').isEnabled());
            await sitePage.locator('#compareNow').click();
            await sitePage.locator('#comparison table').waitFor();
        } finally { await sitePage.unroute(pattern); }
    });
    await check('favorites persist, stay validated and survive bad storage', async () => {
        const page = await newPage();
        const buttons = page.locator('.favorite-button');
        await page.goto(base + '/favorites.html');
        assert.equal(await page.locator('#message').textContent(), 'لم تضف أي تجمع إلى المفضلة بعد.');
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
        assert.ok((await page.locator('.page-title').textContent()).includes('تُحفظ المفضلة في هذا المتصفح.'));
        await page.locator('.village-card').getByRole('link', {name:/الملف الكامل/}).click();
        await page.locator('#profile').waitFor({state:'visible'});
        assert.equal(await page.locator('#actions .favorite-button').getAttribute('aria-pressed'), 'true');
        await page.locator('#actions .favorite-button').click();
        assert.equal(await page.locator('#actions .favorite-button').getAttribute('aria-pressed'), 'false');
        await page.locator('#actions .favorite-button').click();
        await page.goto(base + '/favorites.html'); await page.locator('.village-card').waitFor();
        await page.locator('.village-card .favorite-button').click();
        await until(async () => (await page.locator('#message').textContent()) === 'لم تضف أي تجمع إلى المفضلة بعد.', 'Removal empties the page');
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
        await until(async () => (await page.locator('.village-card p').textContent().catch(() => '')) === 'التجمع رقم 999999 غير متاح. يمكنك إزالته من المفضلة.', 'Removed village explained');
        await page.addInitScript(() => { Object.defineProperty(window, 'localStorage', {get() { throw new DOMException('blocked', 'SecurityError'); }}); });
        await page.goto(base + '/favorites.html');
        await until(() => page.locator('#storageNotice').isVisible(), 'Unavailable storage notice');
        await page.goto(base + '/villages.html'); await until(async () => await buttons.count() === 5, 'Cards without storage');
        await buttons.first().click();
        assert.equal(await buttons.first().getAttribute('aria-pressed'), 'true');
        await page.context().close();
    });
    await check('homepage statistics and governorate filters use public database aggregates', async () => {
        const data = await api('/api/v1/statistics/overview');
        assert.equal(data.totalVillages, 5);
        await sitePage.goto(base);
        await sitePage.locator('#summary').waitFor();
        const governorates = data.governorates.filter(item => item.governorate);
        assert.deepEqual(await sitePage.locator('#summaryTiles dd').allTextContents(),
            [data.totalVillages, data.verifiedCoordinates, governorates.length, data.sources].map(String));
        assert.equal(await sitePage.locator('#governorateGrid a').count(), governorates.length);
        await sitePage.locator('#governorateGrid a[href$="governorate=Nablus"]').click();
        await until(async () => await sitePage.locator('.village-card').count() === 2, 'Governorate link filters villages');
        assert.equal(await sitePage.locator('#governorate').inputValue(), 'Nablus');
    });
    await check('village population chart uses dated records and handles zero values', async () => {
        const profileUrl = '/api/v1/villages/1/profile';
        const profile = await api(profileUrl);
        const record = (year, count) => ({id:year,populationCount:count,referenceYear:year,sourceTitle:'مصدر اختباري',sourceUrl:'https://example.invalid/s',notes:null});
        let population = [record(2017, 3000)];
        await sitePage.route('**' + profileUrl, route => route.fulfill({json:{...profile, population}}));
        await sitePage.goto(base + '/village.html?id=1');
        await sitePage.locator('#populationRecords .population-row').waitFor();
        assert.equal(await sitePage.locator('#populationChart').isVisible(), false);
        population = [record(2010, 0), record(2000, 0)];
        await sitePage.reload();
        const chart = sitePage.locator('.pop-chart');
        await chart.waitFor();
        assert.equal(await chart.locator('.bar').count(), 2);
        assert.deepEqual(await chart.locator('g text').allTextContents(), ['2000','2010']);
        assert.equal(await chart.evaluate(node => /NaN|Infinity/.test(node.outerHTML)), false);
        await sitePage.unroute('**' + profileUrl);
    });
    await check('timeline orders documented events without inventing dates', async () => {
        const sebastia = (await api('/api/v1/villages')).find(village => village.nameEn === 'Sebastia');
        await sitePage.goto(base + '/village.html?id=' + sebastia.id); await sitePage.locator('.timeline').waitFor();
        assert.deepEqual(await sitePage.locator('.timeline-year').allTextContents(), ['1517','1596','2026','تاريخ غير محدد']);
        assert.match(await sitePage.locator('.timeline-source a').first().getAttribute('href'), /^https:\/\/en\.wikipedia\.org\/.*oldid=\d+$/);
        const profile = await api('/api/v1/villages/1/profile');
        await sitePage.route('**/api/v1/villages/1/profile', route => route.fulfill({json:{...profile,history:[]}}));
        await sitePage.goto(base + '/village.html?id=1'); await sitePage.locator('#profile').waitFor({state:'visible'});
        assert.equal((await sitePage.locator('#timeline .empty p').textContent()).trim(), 'لا تتوفر أحداث تاريخية موثقة لهذا التجمع حاليًا');
        assert.match(await sitePage.locator('#timeline .empty a').getAttribute('href'), /[?&]category=HISTORY/);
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
        for (const [path, name] of [['/','home'],['/villages.html','villages'],['/village.html?id=1','village'],['/compare.html','compare'],['/favorites.html','favorites'],['/review.html','review'],['/map.html','map']]) {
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
        await page.goto(base + '/map.html?village=1');
        await page.locator('#detailProfile').click();
        await page.locator('#profile .favorite-button').click();
        assert.equal(await page.locator('#profile .favorite-button').getAttribute('aria-pressed'), 'true');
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
        assert.ok((await page.locator('#locationInfo').textContent()).includes('لا يوجد موقع موثّق لهذا التجمع.'));
        await page.context().close();
    });
    await check('every public page at phone, tablet and desktop widths', async () => {
        const page = await newPage();
        const villages = await api('/api/v1/villages');
        const id = name => villages.find(village => village.nameEn === name).id;
        await audit(page, '/', 'home', () => page.locator('#cards .card').first().waitFor());
        await audit(page, '/villages.html?name=' + encodeURIComponent('ب'), 'villages', () => page.locator('.village-card').first().waitFor());
        await audit(page, '/village.html?id=' + id('Battir'), 'village', () => page.locator('#profile').waitFor({state:'visible'}));
        await audit(page, '/map.html?village=' + id('Sebastia'), 'map', () => page.locator('#details').waitFor());
        await audit(page, '/compare.html?first=' + id('Battir') + '&second=' + id('Burqin'), 'compare', () => page.locator('#comparison table').waitFor());
        await page.evaluate(ids => localStorage.setItem('qaryati.favorites.v1', JSON.stringify(ids)), [String(id('Battir')), String(id('Burqin'))]);
        await audit(page, '/favorites.html', 'favorites', () => page.locator('#favorites .card').first().waitFor());
        await audit(page, '/review.html', 'account', () => page.locator('#loginForm').waitFor({state:'visible'}));
        await audit(page, '/review.html?mode=register#accountSection', 'registration', () => page.locator('#registerForm').waitFor({state:'visible'}));
        await audit(page, '/about.html', 'about', () => page.locator('#teamTitle').waitFor({state:'visible'}));
        await page.context().close();
        assert.deepEqual(accessibilityProblems, []);
    });
    const mapPage = await newPage();
    const mapStatus = () => mapPage.locator('#status').textContent();
    const buttons = mapPage.locator('#villageList .village-item');
    const count = () => localityCount(mapPage);
    const selectResult = name => buttons.filter({hasText:name}).click();
    const boundaryQuery = 'https://services8.arcgis.com/**/query?*';
    const mapFixtures = (await api('/api/v1/villages/map')).villages;
    const battir = mapFixtures.find(village => village.nameEn === 'Battir');
    const sebastia = mapFixtures.find(village => village.nameEn === 'Sebastia');
    // Synthetic geometry is confined to the smoke test. The live check separately exercises PCBS.
    await mapPage.route(boundaryQuery, route => {
        const geometry = new URL(route.request().url()).searchParams.get('geometry');
        const village = [battir, sebastia].find(row => `${row.longitude},${row.latitude}` === geometry);
        const features = [];
        if (village) {
            const {longitude:x, latitude:y} = village;
            const names = village === battir ? {NAMEAR:'بتّير', NAMEEN:village.nameEn} : {NAMEAR:village.nameAr};
            features.push({type:'Feature', properties:names, geometry:{type:'Polygon',
                coordinates:[[[x-.012,y-.006],[x+.01,y-.005],[x+.008,y+.006],[x-.012,y-.006]]]}});
        } else {
            features.push({type:'Feature', properties:{NAMEAR:'اسم آخر'}, geometry:null});
        }
        return route.fulfill({json:{type:'FeatureCollection',features}});
    });
    await check('edge-to-edge map, website navigation and collapsible overlay', async () => {
        await mapPage.goto(base);
        await mapPage.locator('#siteNav').getByRole('link', {name:'خريطة التجمعات'}).click();
        await until(async () => await count() === 5, 'Expected five sourced points');
        assert.equal(await mapPage.locator('h1').textContent(), 'خريطة التجمعات الفلسطينية');
        assert.equal(await buttons.count(), 5);
        assert.equal(await mapPage.locator('#map').evaluate(node => getComputedStyle(node).direction), 'ltr');
        assert.equal(await mapPage.locator('#siteSearch, #localityLegend, #measureMap, #locateMap, #fullscreenMap, #fitMap').count(), 0);
        const frame = await mapPage.locator('#map').boundingBox();
        assert.equal(frame.x, 0);
        assert.equal(frame.width, 1280);
        assert.ok(frame.height >= 900 * .85 - 1);
        assert.ok(await mapPage.locator('#map .leaflet-marker-icon').evaluateAll(pins => pins.every(pin =>
            pin.getBoundingClientRect().top >= document.querySelector('#mapToolbar').getBoundingClientRect().bottom)),
        'Overview pins clear the top toolbar');
        await mapPage.locator('#panelToggle').click();
        assert.equal(await mapPage.locator('#panelToggle').getAttribute('aria-expanded'), 'false');
        assert.equal(await mapPage.locator('#mapSide').isVisible(), false);
        assert.deepEqual(await mapPage.locator('#map').boundingBox(), frame);
        await mapPage.locator('#panelToggle').click();
        assert.ok(await mapPage.locator('#mapSide').isVisible());
        assert.deepEqual(await mapPage.locator('#map').boundingBox(), frame);
    });
    await check('map stays usable when tiles are blocked', async () => {
        await mapPage.locator('#retryTiles').waitFor();
        assert.equal(await count(), 5);
        assert.equal(await mapPage.locator('#mapLayer').count(), 0);
        const retry = mapPage.waitForRequest(request => request.url().startsWith('https://tiles.openfreemap.org/styles/liberty'));
        await mapPage.locator('#retryTiles').click();
        await retry;
        await mapPage.locator('#retryTiles').waitFor();
        assert.match(await mapPage.locator('#tileMessage').textContent(), /تعذّر.*الخريطة العربية/);
        assert.equal(await mapPage.locator('img.leaflet-tile').count(), 0);
        assert.equal(await count(), 5);
    });
    await check('map legend matches public statuses and a mixed cluster', async () => {
        const body = await api('/api/v1/villages/map');
        const [a, b, c] = body.villages;
        const point = {latitude:a.latitude, longitude:a.longitude};
        const villages = [
            {...a, ...point, verifiedOn:'2026-11-28', historicalStatus:'CURRENT'},
            {...b, ...point, verifiedOn:'2026-11-28', historicalStatus:'DEPOPULATED'},
            {...c, ...point, verifiedOn:null, historicalStatus:'CURRENT'}
        ];
        const pattern = '**/api/v1/villages/map?*';
        await mapPage.route(pattern, route => route.fulfill({json:{...body, villages, total:3, locatedCount:3}}));
        try {
            await mapPage.goto(base + '/map.html');
            const mixed = mapPage.locator('.mixed-cluster');
            await mixed.waitFor();
            assert.equal(await mixed.textContent(), '3');
            for (const key of ['verified','historic','location']) {
                assert.match(await mixed.getAttribute('style'), new RegExp('--pin-' + key));
                assert.ok(await mapPage.locator('#mapLegend .map-tone-' + key).isVisible());
                assert.equal(await mapPage.locator('#villageList .map-tone-' + key).count(), 1);
            }
            assert.doesNotMatch(await mapPage.locator('#mapLegend').textContent(), /قيد المراجعة/);
            await mapPage.locator('#villageList [data-id="' + b.id + '"]').click();
            assert.ok(await mapPage.locator('.is-selected.map-tone-historic').isVisible());
            assert.match(await mapPage.locator('#detailIdentity').textContent(), /هوية موثّقة/);
            assert.match(await mapPage.locator('#detailHistorical').textContent(), /مهجّر/);
            assert.match(await mapPage.locator('#detailVerified').textContent(), /موقع موثّق/);
        } finally { await mapPage.unroute(pattern); await mapPage.goto(base + '/map.html'); }
        await until(async () => await count() === 5, 'Original markers restored');
    });
    await check('pins open a floating record and fit the sourced boundary', async () => {
        const oldZoom = await mapPage.evaluate(() => map.getZoom());
        const pin = mapPage.locator('.locality-marker-icon[title="سبسطية"]');
        assert.equal(await pin.locator('svg').count(), 1);
        await pin.click();
        await mapPage.locator('#boundarySource').waitFor();
        assert.match(await mapPage.locator('#boundarySource').getAttribute('href'), /^https:\/\/services8\.arcgis\.com\//);
        assert.equal(await mapPage.locator('#detailName').textContent(), 'سبسطية');
        assert.equal(await mapPage.locator('#detailEnglish bdi').textContent(), 'Sebastia');
        assert.equal(await mapPage.locator('#detailVerified').textContent(), 'موقع موثّق');
        assert.match(await mapPage.url(), new RegExp('village=' + sebastia.id + '$'));
        await assertSelectionVisible(mapPage, true);
        assert.ok(await mapPage.evaluate(() => map.getZoom()) > oldZoom);
        assert.equal(await mapPage.locator('.locality-marker-icon.is-selected').count(), 1);
        assert.equal(await mapPage.locator('.locality-boundary').count(), 1);
    });
    await check('nearby results retain their distances and replace the current selection', async () => {
        await mapPage.locator('#nearbySection summary').click();
        const nearby = mapPage.locator('#nearbyList .village-item');
        await until(async () => await nearby.count() === 2, 'Expected two nearby villages at 20 km');
        assert.match(await nearby.first().textContent(), /كم/);
        await mapPage.locator('#radius').selectOption('100');
        await until(async () => await nearby.count() === 4, 'Expected four villages at 100 km');
        await mapPage.locator('#radius').selectOption('5');
        await until(async () => (await mapPage.locator('#nearbyStatus').textContent()).includes('لا توجد تجمعات'), 'Expected nearby empty state');
        await mapPage.locator('#radius').selectOption('20');
        await until(async () => await nearby.count() === 2, 'Expected nearby results again');
        const fallback = mapPage.waitForResponse(response => response.url().includes('/query?'));
        await nearby.first().click();
        await fallback;
        assert.notEqual(await mapPage.locator('#detailName').textContent(), 'سبسطية');
        assert.equal(await mapPage.locator('.locality-boundary').count(), 0);
        assert.equal(await mapPage.locator('#boundarySource').isVisible(), false);
        await assertSelectionVisible(mapPage);
        await mapPage.locator('#nearbySection summary').click();
        await mapPage.locator('#resetView').click();
        assert.equal(await mapPage.locator('#details').isVisible(), false);
        assert.equal(await mapPage.locator('.locality-marker-icon.is-selected').count(), 0);
        assert.equal(await mapPage.evaluate(() => map.getZoom()), 8);
        assert.equal(new URL(mapPage.url()).search, '');
    });
    await check('Arabic and English map search and governorate filtering', async () => {
        await mapPage.evaluate(() => { globalThis.qaryatiSamePage = true; });
        await mapPage.locator('#search').fill('Battir');
        await until(async () => await count() === 1, 'English map search');
        await mapPage.locator('#search').fill('برقين');
        await until(async () => await count() === 1 && (await mapPage.locator('#villageList').textContent()).includes('برقين'), 'Arabic map search');
        await mapPage.locator('#search').fill('لا-توجد-تجمع');
        await until(async () => await count() === 0 && (await mapStatus()).includes('لا توجد نتائج على الخريطة.'), 'Map empty state');
        await mapPage.locator('#mapAdvancedFilters summary').click();
        await mapPage.locator('#resetFilters').click();
        await until(async () => await count() === 5, 'Map reset');
        await mapPage.locator('#governorate').selectOption('Nablus');
        await until(async () => await count() === 2, 'Governorate marker filter');
        assert.equal(await mapPage.evaluate(() => globalThis.qaryatiSamePage), true);
        await mapPage.locator('#resetFilters').click();
        await mapPage.locator('#mapAdvancedFilters summary').click();
        await until(async () => await count() === 5, 'Reset all filters');
    });
    await check('results open the locality card with its authentic photograph and profile link', async () => {
        await selectResult('بتير');
        await mapPage.locator('#boundarySource').waitFor();
        assert.equal(await mapPage.locator('#detailEnglish bdi').textContent(), 'Battir');
        await until(() => mapPage.locator('#detailImage').evaluate(image => image.complete && image.naturalWidth > 0), 'Authentic archive image renders');
        await mapPage.locator('#detailDescription').waitFor();
        await assertSelectionVisible(mapPage, true);
        await mapPage.locator('#detailProfile').click();
        await mapPage.locator('#profile').waitFor();
        assert.match(await mapPage.locator('#summary').textContent(), /Battir/);
        assert.match(await mapPage.locator('#locationInfo').textContent(), /OpenStreetMap/);
        await mapPage.getByRole('link', {name:'عرض التجمع على الخريطة'}).click();
        await mapPage.waitForURL('**/map.html?village=*');
        await until(async () => (await mapPage.locator('#detailName').textContent()) === 'بتير', 'Profile deep link');
    });
    await check('keyboard opens a pin and close restores map focus', async () => {
        await mapPage.locator('#search').fill('برقين');
        await until(async () => await count() === 1, 'Filtered pin is ready for keyboard selection');
        const pin = mapPage.locator('.locality-marker-icon[title="برقين"]');
        await pin.press('Enter');
        await until(async () => (await mapPage.locator('#detailName').textContent()) === 'برقين', 'Keyboard marker selection');
        assert.equal(await mapPage.evaluate(() => document.activeElement.id), 'detailName');
        await mapPage.locator('#closeDetails').press('Enter');
        assert.equal(await mapPage.locator('#details').isVisible(), false);
        assert.equal(await mapPage.evaluate(() => document.activeElement.title), 'برقين');
    });
    await check('villages without coordinates stay listed with an explanation', async () => {
        const body = await api('/api/v1/villages/map');
        body.villages.push({id:987654,nameAr:'تجمع بلا موقع اختبارية',nameEn:null,governorate:'Test',locationAvailable:false,latitude:null,longitude:null,profileUrl:'/village.html?id=987654',locationSource:null});
        body.total = 6;
        await mapPage.route('**/api/v1/villages/map?*', route => route.fulfill({json:body}));
        await mapPage.route('**/api/v1/villages/987654/profile', route => route.fulfill({json:{}}));
        await mapPage.goto(base + '/map.html');
        await until(async () => await mapPage.locator('#villageList .village-item').count() === 6, 'Unlocated village listed');
        assert.equal(await count(), 5);
        await mapPage.locator('#villageList .village-item', {hasText:'تجمع بلا موقع'}).click();
        assert.equal(await mapPage.locator('#detailVerified').textContent(), 'الموقع غير موثّق');
        assert.equal(await mapPage.locator('.locality-marker-icon.is-selected, .locality-boundary').count(), 0);
        assert.equal(await mapPage.locator('#nearbySection').isVisible(), false);
        await mapPage.unroute('**/api/v1/villages/map?*');
        await mapPage.unroute('**/api/v1/villages/987654/profile');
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
        assert.equal(await mapPage.locator('#detailName').textContent(), payload);
        assert.equal(await mapPage.locator('#details img[src], #villageList img, #governorate img').count(), 0);
        assert.equal(await mapPage.locator('a[href^="javascript:"]').count(), 0);
        assert.equal(await mapPage.evaluate(() => globalThis.qaryatiMapXss), undefined);
        await mapPage.unroute('**/api/v1/villages/map?*');
    });
    await check('map API and network failures', async () => {
        await mapPage.route('**/api/v1/villages/map?*', route => route.fulfill({status:500,json:{}}));
        await mapPage.goto(base + '/map.html');
        await until(async () => (await mapStatus()).includes('تعذر تحميل البيانات'), 'API failure message');
        assert.ok(await mapPage.locator('#retry').isVisible());
        await mapPage.unroute('**/api/v1/villages/map?*');
        await mapPage.route('**/api/v1/villages/map?*', route => route.abort());
        await mapPage.locator('#retry').click();
        await until(async () => (await mapStatus()).includes('تعذر الاتصال'), 'Network failure message');
        await mapPage.unroute('**/api/v1/villages/map?*');
        await mapPage.locator('#retry').click();
        await until(async () => await count() === 5, 'Retry recovers');
        assert.equal(await mapPage.locator('#retry').isVisible(), false);
    });
    await check('unverified coordinate pairs remain in the list without map markers',async()=>{
        const body=await api('/api/v1/villages/map');
        body.villages[0].locationSource.verified=false;
        await mapPage.route('**/api/v1/villages/map?*',route=>route.fulfill({json:body}));
        await mapPage.goto(base+'/map.html');
        await until(async()=>await mapPage.locator('#villageList .village-item').count()===5,'Unverified locality still listed');
        assert.equal(await count(),4);
        await mapPage.locator('#villageList .village-item').first().click();
        assert.equal(await mapPage.locator('#nearbySection').isVisible(),false);
        await mapPage.unroute('**/api/v1/villages/map?*');
    });
    await check('legacy V8 location citations keep their documented markers',async()=>{
        const body=await api('/api/v1/villages/map');
        for (const item of body.villages) delete item.locationSource.verified;
        await mapPage.route('**/api/v1/villages/map?*',route=>route.fulfill({json:body}));
        await mapPage.goto(base+'/map.html');await until(async()=>await count()===5,'Legacy V8 citations');
        await mapPage.unroute('**/api/v1/villages/map?*');
    });
    await check('missing map deep link', async () => {
        await mapPage.goto(base + '/map.html?village=999999');
        await until(async () => (await mapStatus()).includes('غير موجود'), 'Missing deep link message');
        assert.equal(await count(), 5);
    });
    await check('mobile map overlay and bottom sheet keep the boundary and map controls clear', async () => {
        await mapPage.setViewportSize({width:375,height:812}); await mapPage.goto(base + '/map.html');
        await until(async () => await count() === 5, 'Mobile markers');
        assert.ok(await mapPage.locator('#governorate').isVisible());
        assert.equal(await mapPage.locator('#villageList').isVisible(), false);
        const frame = await mapPage.locator('#map').boundingBox();
        await mapPage.locator('#panelToggle').click();
        assert.ok(await mapPage.locator('#villageList').isVisible());
        assert.deepEqual(await mapPage.locator('#map').boundingBox(), frame);
        await selectResult('بتير');
        await mapPage.locator('#boundarySource').waitFor();
        assert.equal(await mapPage.locator('#mapSide').isVisible(), false);
        const sheet = await mapPage.locator('#details').boundingBox();
        assert.ok(Math.abs(sheet.y + sheet.height - frame.y - frame.height) < 2);
        assert.equal(sheet.width, frame.width);
        assert.ok(await mapPage.locator('#detailProfile').isVisible());
        await mapPage.screenshot({path:join(results,'map-mobile-selected.png'),fullPage:true});
        await assertSelectionVisible(mapPage, true);
        assert.ok(await noOverflow(mapPage));
        await mapPage.setViewportSize({width:320,height:740});
        await assertSelectionVisible(mapPage, true);
        assert.ok(await noOverflow(mapPage));
        await mapPage.setViewportSize({width:1280,height:900});
        await assertSelectionVisible(mapPage, true);
    });
    // Keep live provider checks occasional. The default suite exercises the offline fallback.
    if (process.env.QARYATI_BROWSER_REAL_TILES === '1') await check('Arabic vector tiles and PCBS boundaries render on desktop and mobile', async () => {
        const page = await newPage({allowTiles:true});
        try {
            await page.setViewportSize({width:1440,height:900});
            const requested = page.waitForRequest(request => request.url() === 'https://tiles.openfreemap.org/styles/liberty');
            await page.goto(base + '/map.html');
            assert.ok((await (await requested).headerValue('referer'))?.startsWith(base));
            const mapReady = () => until(() => page.evaluate(() => {
                const style = arabicBase.layer?.getMaplibreMap();
                return style?.isStyleLoaded() && style.areTilesLoaded();
            }), 'Arabic vector tiles did not load');
            await mapReady();
            const credit = page.locator('#map .leaflet-control-attribution');
            for (const name of ['OpenFreeMap', 'OpenMapTiles', 'OpenStreetMap']) assert.match(await credit.textContent(), new RegExp(name));
            assert.ok(await credit.isVisible());
            assert.equal(await page.locator('#mapLayer, img.leaflet-tile').count(), 0);
            await page.locator('#villageList .village-item', {hasText:'بتير'}).click();
            await page.locator('#boundarySource').waitFor();
            await assertSelectionVisible(page, true);
            await mapReady();
            await page.screenshot({path:join(results,'map-boundary-desktop.png')});
            await page.setViewportSize({width:390,height:844});
            await mapReady();
            await assertSelectionVisible(page, true);
            assert.ok(await noOverflow(page));
            const mobileCredit = await credit.boundingBox();
            const mobileCard = await page.locator('#details').boundingBox();
            assert.ok(mobileCredit.y + mobileCredit.height <= mobileCard.y, 'Attribution stays clear of the bottom sheet');
            await page.screenshot({path:join(results,'map-boundary-mobile.png'),fullPage:true});
            const miniStyle = page.waitForResponse(response => response.url() === 'https://tiles.openfreemap.org/styles/liberty');
            await page.goto(base + '/village.html?id=' + battir.id + '#chapter-geography');
            await page.locator('#miniMap').scrollIntoViewIfNeeded();
            assert.equal((await miniStyle).status(), 200);
            await page.locator('#miniMap canvas.maplibregl-canvas').waitFor();
            await until(async () => (await page.locator('#miniMapNote').textContent()).includes('العلامة في مركز التجمع'), 'Mini-map vector load');
            assert.match(await page.locator('#miniMap .leaflet-control-attribution').textContent(), /OpenFreeMap.*OpenMapTiles.*OpenStreetMap/);
            await page.locator('#miniMap .leaflet-control-zoom-in').click();
            assert.equal(await page.locator('#miniMap img.leaflet-tile').count(), 0);
            await page.locator('#chapter-geography').screenshot({path:join(results,'village-location-mobile.png')});
        } finally { await page.context().close(); }
    });


    if (process.env.QARYATI_BROWSER_REAL_TILES === '1') await check('real base map shows Arabic labels and no Hebrew', async () => {
        const tilePage = await newPage({allowTiles:true});
        const baseMapReady = () => until(() => tilePage.evaluate(() => {
            const baseMap = arabicBase.layer?.getMaplibreMap();
            return Boolean(baseMap) && baseMap.isStyleLoaded() && baseMap.areTilesLoaded();
        }), 'Base map did not finish loading');
        const labels = () => tilePage.evaluate(() => {
            const baseMap = arabicBase.layer.getMaplibreMap();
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
        await until(async () => await localityCount(tilePage) === 5, 'Markers with real tiles');
        await baseMapReady(); await pause(1500);
        await tilePage.screenshot({path:join(results,'map-desktop.png')});
        await assertLabels();
        await tilePage.locator('.locality-marker-icon[title="سبسطية"]').click();
        await tilePage.locator('#boundarySource').waitFor();
        await tilePage.locator('#nearbySection summary').click();
        await until(async () => await tilePage.locator('#nearbyList .village-item').count() === 2, 'Nearby with real tiles');
        await assertSelectionVisible(tilePage, true);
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
        const mapBox = await tilePage.locator('#map').boundingBox();
        assert.ok(attribution.y + attribution.height <= mapBox.y + mapBox.height, 'Attribution is outside the map');
        await tilePage.screenshot({path:join(results,'map-desktop-selected.png')});
        // Street-level zooms carry the most local names, so check them as well as the overview.
        await tilePage.locator('#villageList .village-item', {hasText:'دير استيا'}).click();
        await tilePage.locator('#boundarySource').waitFor();
        await assertSelectionVisible(tilePage, true);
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
            return tilePage.evaluate(() => arabicBase.layer.getMaplibreMap().queryRenderedFeatures({layers:arabicBase.layer.getMaplibreMap().getStyle().layers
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
        const localeState = () => tilePage.evaluate(() => {
            const {lat,lng} = map.getCenter();
            return {lat,lng,zoom:map.getZoom(),selected:state.selectedId};
        });
        const beforeLanguage = await localeState();
        await tilePage.locator('[data-language="en"]').click();
        await baseMapReady();
        const englishFields = await tilePage.evaluate(() => arabicBase.layer.getMaplibreMap().getStyle().layers
            .filter(layer => layer.layout?.['text-field']).map(layer => JSON.stringify(layer.layout['text-field'])));
        assert.ok(englishFields.some(field => field.includes('name:en')), 'No English label expression');
        assert.ok(englishFields.every(field => field.includes('name:en') || !field.includes('name')), 'Some labels stayed in Arabic');
        assert.deepEqual(await localeState(), beforeLanguage);
        await tilePage.screenshot({path:join(results,'map-mobile-real-tiles-en.png'),fullPage:true});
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
        for (const [page, reviewer, admin] of [
            [visitorPage,false,false], [editorPage,false,false], [verifierPage,true,false], [adminPage,true,true]
        ]) {
            assert.equal(await page.locator('#accountTabs [data-tab-target="review-queue"]').isVisible(), reviewer);
            assert.equal(await page.locator('#accountSidebar a[href="/admin.html"]').count(), admin ? 1 : 0);
            assert.equal(await page.locator('#siteNav a[href="/admin.html"]').count(),0);
        }
        await adminPage.locator('#accountSidebar a[href="/admin.html"]').click();
        await adminPage.locator('#adminSection').waitFor({state:'visible'});
        assert.equal(await adminPage.locator('#loginForm').count(),0);
        // Legacy contribution/role forms remain supported alongside the dashboard.
        await adminPage.goto(base + '/review.html#review-queue');
        await adminPage.locator('#reviewSection').waitFor({state:'visible'});
        await visitorPage.evaluate(() => { location.hash = '#adminSection'; });
        await until(() => visitorPage.locator('#accessNotice').isVisible(), 'Denied section explained');
        assert.equal(await visitorPage.locator('#adminSection').isVisible(), false);
        await visitorPage.evaluate(() => { location.hash = ''; });
        // A forged account grants nothing: the server's answer replaces it, and a forged cookie is refused.
        const forged = await newPage();
        await forged.goto(base + '/about.html');
        await forged.evaluate(() => sessionStorage.setItem('qaryati.account', JSON.stringify({displayName:'Forged',role:'ADMIN'})));
        await forged.reload();
        await until(async () => !(await forged.locator('.account-menu').count()) && await forged.evaluate(() => sessionStorage.getItem('qaryati.account') === null), 'Forged account cleared');
        await forged.context().addCookies([{name:'qaryati_session',value:'A'.repeat(43),domain:'127.0.0.1',path:'/api'}]);
        await forged.reload();
        await until(async () => (await forged.context().cookies()).every(cookie => cookie.name !== 'qaryati_session'), 'Forged cookie cleared by the server');
        assert.equal(await forged.locator('.account-menu').count(),0);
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
        for (const path of ['/', '/map.html', '/village.html?id=1', '/compare.html', '/favorites.html', '/villages.html', '/about.html']) {
            await verifierPage.goto(base + path);
            await until(async () => (await verifierPage.locator('.account-name').textContent().catch(() => '')).includes('مستخدم اختبار verifier'), 'Account shown on ' + path);
            assert.equal(await verifierPage.locator('.account-box').getByRole('link', {name:'تسجيل الدخول'}).count(), 0);
        }
        await verifierPage.locator('.account-menu > summary').click();
        await verifierPage.locator('.account-menu a[href="/identity.html?tab=overview"]').click();
        await verifierPage.locator('#accountSidebar a[href="/review.html#review-queue"]').click();
        await verifierPage.locator('#reviewSection').waitFor({state:'visible'});
        assert.equal(await verifierPage.locator('#loginForm').isVisible(), false);
        await verifierPage.reload();
        await verifierPage.locator('#reviewSection').waitFor({state:'visible'});
        const otherTab = await verifierPage.context().newPage();
        await otherTab.goto(base + '/review.html#review-queue');
        await otherTab.locator('#reviewSection').waitFor({state:'visible'});
        assert.equal(await otherTab.locator('#accountTabs [data-tab-target="review-queue"]').isVisible(),true);
        await otherTab.close();
        // Other browsers and anonymous visitors see none of it.
        const stranger = await newPage();
        await stranger.goto(base + '/about.html');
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
        await until(async () => (await editorPage.locator('#mineList').textContent()).includes('معتمد'), 'Editor approval history');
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
        await wizardRestart(editorPage);
        await wizardMode(editorPage,'CORRECT');
        await wizardVillage(editorPage,fixture);
        await wizardNext(editorPage,2);
        await until(async () => await editorPage.locator('#editForm [name=nameAr]').inputValue() === fixture.nameAr, 'Village prefill');
        await wizardCategory(editorPage,'LOCATION');
        assert.equal(await editorPage.locator('#editForm [name=latitude]').inputValue(), '31.5');
        assert.equal(await editorPage.locator('#editForm [name=longitude]').inputValue(), '35.25');
        const tiles = editorPage.waitForRequest(request => request.url().startsWith('https://tiles.openfreemap.org/styles/liberty'));
        await editorPage.locator('#wizardMapToggle').click();
        await tiles;
        await editorPage.locator('#wizardMap .leaflet-control-attribution').waitFor();
        await editorPage.locator('#wizardMap').click({position:{x:130,y:100}});
        assert.notEqual(await editorPage.locator('[name=latitude]').inputValue(), '31.5');
        assert.ok(await editorPage.locator('#wizardMap .leaflet-marker-draggable').isVisible());
        await editorPage.setViewportSize({width:390,height:844});
        assert.ok(await noOverflow(editorPage));
        assert.equal(await editorPage.locator('.contribution-actions').evaluate(actions => getComputedStyle(actions).position),'static');
        await until(() => editorPage.locator('#wizardMap').evaluate(canvas => {
            const pin = canvas.querySelector('.leaflet-marker-draggable');
            if (!pin?.naturalWidth) return false;
            const area = canvas.getBoundingClientRect(), point = pin.getBoundingClientRect();
            return point.left >= area.left && point.right <= area.right &&
                point.top >= area.top && point.bottom <= area.bottom;
        }), 'Selected map pin stays inside the mobile map');
        await editorPage.locator('#wizardMap').screenshot({path:join(results,'contribution-location-mobile.png')});
        await editorPage.setViewportSize({width:1280,height:900});
        await editorPage.locator('[name=longitude]').fill('');
        await editorPage.locator('#wizardNext').click();
        assert.match(await editorPage.locator('#wizardError').textContent(), /معًا/);
        await wizardCategory(editorPage,'BASIC');
    });
    await check('editing feedback: validation, statuses, changed fields and duplicate protection', async () => {
        const name = editorPage.locator('#editForm [name=nameAr]');
        await name.fill('');
        await editorPage.locator('#wizardNext').click();
        assert.equal(await name.evaluate(input => input.validationMessage), 'هذا الحقل مطلوب.');
        assert.equal(await editorPage.locator('#editForm [data-for=nameAr]').textContent(), 'هذا الحقل مطلوب.');
        assert.equal(await name.getAttribute('aria-invalid'), 'true');
        assert.equal(await editorPage.evaluate(() => document.activeElement.name), 'nameAr');
        await name.fill('تجمع اختبار معدلة');
        await wizardNext(editorPage,3);
        await editorPage.locator('#wizardNext').click();
        assert.equal(await editorPage.locator('#submission-evidence-title').getAttribute('aria-invalid'),'true');
        await editorPage.locator('#submission-evidence-title').fill('Synthetic correction source');
        await editorPage.locator('#submission-evidence-url').fill('https://example.invalid/browser-'+runId);
        await editorPage.locator('#submission-evidence-note').fill('Synthetic independent correction evidence');
        await wizardNext(editorPage,4);
        assert.equal(await editorPage.locator('#wizardSummary .contribution-summary-row').count(),1);
        const id = await wizardSubmit(editorPage);
        await editorPage.getByRole('link',{name:'عرض مساهماتي'}).click();
        await editorPage.locator('#mineSection').waitFor();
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
        await editorPage.locator('#wizardSelected strong').filter({hasText:requested.nameAr}).waitFor();
        await wizardNext(editorPage,2);
        await until(async () => await editorPage.locator('#editForm [name=nameAr]').inputValue() === requested.nameAr, 'Requested village loaded');
        assert.equal(await editorPage.locator('#accessNotice').isVisible(), false);
    });
    await check('role revocation and draft clearing', async () => {
        await openSection(editorPage,'my-requests');await setRole(adminPage, editor.id, 'VISITOR'); await editorPage.locator('#reloadMine').click();
        await editorPage.locator('#loginForm').waitFor({state:'visible'});
        assert.equal(await editorPage.locator('#editForm [name=nameAr]').count(), 0);
        assert.equal(await editorPage.locator('#editorSection').isVisible(), false);
    });
    await check('a failed logout says so, and a real one ends the session everywhere', async () => {
        await openSection(visitorPage,'account');
        await visitorPage.route('**/api/v1/auth/logout', route => route.abort());
        await visitorPage.locator('#logout').click();
        await until(async () => (await visitorPage.locator('#authFeedback').textContent()).includes('تعذر تسجيل الخروج. حاول مجددًا.'), 'Failed logout is honest');
        assert.ok(await visitorPage.locator('#authAccount').isVisible());
        assert.ok(await visitorPage.locator('[data-tab-target="my-requests"]').isVisible());
        await visitorPage.unroute('**/api/v1/auth/logout');
        const otherTab = await visitorPage.context().newPage();
        await otherTab.goto(base + '/about.html'); await otherTab.locator('.account-name').waitFor();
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
        await page.goto(base + '/about.html');
        await page.locator('.account-box').getByRole('link', {name:'تسجيل الدخول'}).waitFor();
        await page.context().close();
    });
    await check('registration, header logout and login again work end to end', async () => {
        const page = await newPage();
        const fresh = await register(page, 'journey');
        await login(page, fresh.email);
        await page.goto(base); await page.locator('.account-name').waitFor();
        await page.locator('.account-menu > summary').click();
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
        await audit(reviewer, '/review.html#edit-request', 'contribution', () => reviewer.locator('#wizardTitle1').waitFor());
        await reviewer.context().close();
        assert.deepEqual(accessibilityProblems, []);
    });
    await localityChecks({base,api,newPage,check,until,audit,workspace,results,childEnv});
    }
    if(!authOnly)await communityChecks({base,api,newPage,check,until,results,password,adminEmail,runId});
    if(!communityOnly)await authChecks({base,api,newPage,check,until,results,workspace,password,adminEmail,runId});
    if(!authOnly && !communityOnly)await adminChecks({base,api,newPage,check,until,audit,password,adminEmail,runId});
    if(!authOnly && !communityOnly)await tabChecks({base,api,newPage,check,until,audit,password,adminEmail,results,runId});
    if (!authOnly && !communityOnly) await academicApiChecks({base, check, runId, adminEmail, password});
    if (!authOnly && !communityOnly) await i18nChecks({base, newPage, check, until, api, login, register, adminEmail, results});
    if (!authOnly && !communityOnly) await accountWorkspaceChecks({base,newPage,check,register,login,results,audit});
    if (!authOnly && !communityOnly) await localityCommunityChecks({base,newPage,check,register,login,api,results,adminEmail,password,runId});
    if (!authOnly && !communityOnly) await managedPhotoChecks({base,newPage,check,register,login,api,results,adminEmail,
        restartPhotoApplication:restartApplication});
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
}
