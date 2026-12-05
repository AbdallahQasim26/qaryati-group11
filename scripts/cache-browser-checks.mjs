import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {copyFileSync, mkdirSync, mkdtempSync, readFileSync, writeFileSync} from 'node:fs';
import {dirname, join, resolve} from 'node:path';

const assetReference = /(?:src|href)=["'](\/assets\/[a-f0-9]{64}\/(?:css|js)\/[^"']+)["']/g;

async function inspectPage(base, path) {
    const response = await fetch(base + path);
    assert.equal(response.status, 200, path);
    assert.equal(response.headers.get('cache-control'), 'no-cache', path);
    const etag = response.headers.get('etag');
    assert.match(etag, /^"[a-f0-9]{64}"$/);
    const html = await response.text();
    assert.doesNotMatch(html, /(?:src|href)=["']\/(?:css|js)\//);
    const assets = Array.from(html.matchAll(assetReference), match => match[1]);
    assert.ok(assets.some(url => url.endsWith('/js/site.js')), path);
    assert.ok(assets.some(url => url.endsWith('/css/site.css')), path);
    return {etag, assets, script: assets.find(url => url.endsWith('/js/site.js'))};
}

function nextRelease(jar, workspace, results) {
    // Change only one stylesheet and one script in a copy of the executable JAR.
    const staging = mkdtempSync(join(results, 'cache-release-'));
    const nextJar = resolve(staging, 'application.jar');
    copyFileSync(jar, nextJar);
    for (const [path, snippet] of [
        ['css/site.css', '\n:root { --qaryati-cache-probe: refreshed; }\n'],
        ['js/site.js', '\nwindow.qaryatiCacheProbe = "refreshed";\n']
    ]) {
        const asset = join('BOOT-INF', 'classes', 'static', ...path.split('/'));
        const fixture = join(staging, asset);
        mkdirSync(dirname(fixture), {recursive:true});
        writeFileSync(fixture, readFileSync(join(workspace, 'src/main/resources/static', path), 'utf8') + snippet);
    }
    execFileSync('jar', ['--update', '--file', nextJar, 'BOOT-INF'], {cwd:staging, windowsHide:true});
    return nextJar;
}

export async function cacheBrowserChecks({base, chromium, workspace, results, jar, restart, check, adminEmail, password}) {
    let initial;
    await check('cache: all HTML revalidates while only current fingerprinted assets are immutable', async () => {
        initial = await inspectPage(base, '/');
        const prefix = initial.script.slice(0, -'/js/site.js'.length);
        for (const page of ['index', 'villages', 'village', 'review', 'admin', 'map', 'compare',
            'favorites', 'about', 'community', 'identity', 'photos']) {
            const {assets} = await inspectPage(base, '/' + page + '.html');
            assert.ok(assets.every(asset => asset.startsWith(prefix + '/')), page);
        }
        for (const [path, expected] of [
            [initial.script, /^text\/javascript\b/],
            [prefix + '/css/site.css', /^text\/css\b/],
            [prefix + '/css/vendor/fonts/alexandria-arabic.woff2', /woff/],
            [prefix + '/css/vendor/leaflet/images/marker-icon.png', /^image\/png\b/],
            [prefix + '/js/vendor/maplibre/mapbox-gl-rtl-text.js', /^text\/javascript\b/]
        ]) {
            const response = await fetch(base + path);
            assert.equal(response.status, 200, path);
            assert.match(response.headers.get('content-type'), expected, path);
            assert.match(response.headers.get('cache-control'), /max-age=31536000/);
            assert.match(response.headers.get('cache-control'), /public/);
            assert.match(response.headers.get('cache-control'), /immutable/);
        }
        for (const path of ['/css/site.css', '/js/site.js']) {
            const response = await fetch(base + path);
            assert.equal(response.status, 200);
            assert.equal(response.headers.get('cache-control'), 'no-cache');
        }
        const image = await fetch(base + '/images/battir-terraces.jpg');
        assert.equal(image.status, 200);
        assert.match(image.headers.get('cache-control'), /max-age=3600/);
        assert.match(image.headers.get('cache-control'), /public/);
        const unchanged = await fetch(base + '/', {headers:{'If-None-Match':initial.etag}});
        assert.equal(unchanged.status, 304);
        assert.equal(unchanged.headers.get('cache-control'), 'no-cache');
    });

    await check('cache: authenticated account and administrative responses remain no-store', async () => {
        const login = await fetch(base + '/api/v1/auth/login', {
            method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({email:adminEmail, password})
        });
        assert.equal(login.status, 200);
        assert.match(login.headers.get('cache-control'), /no-store/);
        const {accessToken} = await login.json();
        for (const path of ['/api/v1/auth/session', '/api/v1/auth/me', '/api/v1/admin/overview',
            '/api/v1/community/identity', '/api/v1/photo-submissions']) {
            const response = await fetch(base + path, {headers:{Authorization:'Bearer ' + accessToken}});
            assert.equal(response.status, 200, path);
            const cacheControl = response.headers.get('cache-control');
            assert.match(cacheControl, /no-store/, path);
            assert.doesNotMatch(cacheControl, /\bpublic\b/, path);
        }
    });

    await check('cache: a persistent browser reuses unchanged assets and picks up a new release', async () => {
        const context = await chromium.launchPersistentContext(mkdtempSync(join(results, 'cache-profile-')), {
            channel:process.env.QARYATI_BROWSER_CHANNEL || 'msedge', headless:true, chromiumSandbox:true
        });
        try {
            // Do not intercept requests or disable the browser cache.
            const page = context.pages()[0];
            const errors = [];
            page.on('pageerror', error => errors.push(error.name));
            await page.goto(base + '/');
            await page.evaluate(() => QaryatiI18n.setLanguage('en'));
            assert.equal(await page.evaluate(() => window.qaryatiCacheProbe), undefined);
            await page.goto(base + '/about.html');
            const transfer = await page.evaluate(script =>
                performance.getEntriesByName(new URL(script, location.origin).href)[0]?.transferSize, initial.script);
            assert.equal(transfer, 0, 'Chromium should reuse the immutable script');

            await restart(nextRelease(jar, workspace, results));
            const changed = await fetch(base + '/', {headers:{'If-None-Match':initial.etag}});
            assert.equal(changed.status, 200);
            assert.notEqual(changed.headers.get('etag'), initial.etag);
            const end = await inspectPage(base, '/');
            assert.notEqual(end.script, initial.script);
            const obsolete = await fetch(base + initial.script);
            assert.equal(obsolete.status, 404, 'Do not serve new bytes with the obsolete fingerprint');
            assert.doesNotMatch(obsolete.headers.get('cache-control') || '', /immutable/);

            await page.goto(base + '/');
            assert.equal(await page.evaluate(() => window.qaryatiCacheProbe), 'refreshed');
            assert.equal(await page.evaluate(() =>
                getComputedStyle(document.documentElement).getPropertyValue('--qaryati-cache-probe').trim()), 'refreshed');
            assert.equal(await page.locator('html').getAttribute('lang'), 'en');
            assert.deepEqual(errors, []);
        } finally {
            await context.close();
            await restart(jar);
        }
    });
}
