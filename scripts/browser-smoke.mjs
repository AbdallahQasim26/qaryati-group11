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
async function newPage() {
    const context = await browser.newContext({viewport:{width:1280,height:900},locale:'ar',serviceWorkers:'block'});
    // The test never navigates to external destinations or uses a real browser profile.
    await context.route('**/*', route => new URL(route.request().url()).origin === base ? route.continue() : route.abort());
    const page = await context.newPage(); page.setDefaultTimeout(15000);
    page.on('pageerror', () => runtimeErrors.push(phase));
    page.on('console', message => { if (message.type() === 'error' && !message.text().startsWith('Failed to load resource:')) unexpectedConsole.push(phase); });
    page.on('response', response => {
        if (response.status() < 400) return;
        const path = new URL(response.url()).pathname;
        const expected = (phase === 'missing profiles' && path.endsWith('/999999/profile') && response.status() === 404)
            || (phase === 'role revocation and draft clearing' && path === '/api/v1/edit-requests/mine' && response.status() === 401)
            || (phase === 'invalid login feedback' && path === '/api/v1/auth/login' && response.status() === 401);
        if (!expected) unexpectedResponses.push({phase,path,status:response.status()});
    });
    return page;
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
        await publicPage.goto(base); await until(async () => await publicPage.locator('.card').count() === 5, 'Expected five villages');
        assert.equal(await publicPage.locator('html').getAttribute('dir'), 'rtl');
        await publicPage.locator('#name').fill('سبسطية'); await publicPage.locator('#searchForm button').click();
        await until(async () => await publicPage.locator('.card').count() === 1, 'Arabic search');
        await publicPage.locator('#name').fill('Battir'); await publicPage.locator('#searchForm button').click();
        await until(async () => (await publicPage.locator('.card').textContent()).includes('Battir'), 'English search');
        await publicPage.locator('#name').fill(''); await publicPage.locator('#governorate').selectOption('Nablus');
        await publicPage.locator('#searchForm button').click(); await until(async () => await publicPage.locator('.card').count() === 2, 'Governorate filter');
        await publicPage.locator('#governorate').selectOption(''); await publicPage.locator('#sortBy').selectOption('nameEn');
        await publicPage.locator('#searchForm button').click(); await until(async () => await publicPage.locator('.card').count() === 5, 'Reset search');
        assert.ok((await publicPage.locator('.card').first().textContent()).includes('Battir'));
        await publicPage.locator('.card').first().getByRole('link', {name:'الملف الكامل'}).click();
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
    const visitorPage = await newPage(), editorPage = await newPage(), verifierPage = await newPage(), adminPage = await newPage();
    let visitor, editor, verifier;
    await check('registration login and visitor permissions', async () => {
        visitor = await register(visitorPage, 'visitor'); await login(visitorPage, visitor.email);
        assert.equal(await visitorPage.locator('#editorSection').isVisible(), false);
        assert.equal(await visitorPage.locator('#reviewSection').isVisible(), false);
        assert.equal(await visitorPage.locator('#adminSection').isVisible(), false);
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
        await publicPage.goto(base); await until(async () => await publicPage.locator('.card').count() === 6, 'First page size');
        await publicPage.locator('#next').click(); await until(async () => await publicPage.locator('.card').count() === 1, 'Second page size');
        await publicPage.locator('#previous').click(); await until(async () => await publicPage.locator('.card').count() === 6, 'Return to first page');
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
    if (unexpectedResponses.length) console.error('Unexpected resource responses: ' + JSON.stringify(unexpectedResponses));
    process.exitCode = 1;
} finally {
    if (browser) await browser.close();
    if (app.exitCode === null) { const closed = once(app, 'exit'); app.kill(); await closed; }
    appLog.end();
}
