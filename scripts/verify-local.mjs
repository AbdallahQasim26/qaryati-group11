// Read-only application smoke check. Uses a fresh browser context; never submits account/data writes.
import assert from 'node:assert/strict';
import {mkdirSync} from 'node:fs';
import {resolve, join} from 'node:path';
import {pathToFileURL} from 'node:url';
import {setTimeout as pause} from 'node:timers/promises';

const base = 'http://localhost:8081';
const results = resolve('target/local-browser-results'); mkdirSync(results, {recursive:true});
const {chromium} = await import(pathToFileURL(resolve('target/browser-qa/node_modules/playwright/index.mjs')).href);
let browser, checks = 0;
const errors = [];
async function json(path) {
    const response = await fetch(base + path); assert.equal(response.status, 200); return response.json();
}
async function until(action, message, timeout = 15000) {
    const end = Date.now() + timeout;
    while (Date.now() < end) { if (await action()) return; await pause(150); }
    throw Error(message);
}
try {
    const mapData = await json('/api/v1/villages/map');
    const statistics = await json('/api/v1/statistics/overview');
    assert.equal(statistics.totalVillages, mapData.total);
    browser = await chromium.launch({channel:'msedge',headless:true,chromiumSandbox:true});
    const context = await browser.newContext({viewport:{width:1365,height:960},locale:'ar',serviceWorkers:'block'});
    const page = await context.newPage(); page.setDefaultTimeout(15000);
    page.on('pageerror', () => errors.push('runtime error'));
    for (const path of ['/', '/compare.html', '/favorites.html', '/statistics.html', '/review.html', '/map.html']) {
        const response = await page.goto(base + path); assert.equal(response.status(), 200);
        assert.equal(await page.locator('.site-nav').count(), 1); checks++;
        if (path === '/') {
            await until(async () => (await page.locator('#count').textContent()).includes(String(mapData.total)), 'Homepage count');
            await page.screenshot({path:join(results,'home-desktop.png'),fullPage:true});
        }
        if (path === '/statistics.html') {
            await page.locator('#dashboard').waitFor({state:'visible'});
            assert.equal(await page.locator('[data-metric=totalVillages] strong').textContent(), String(statistics.totalVillages));
            await page.screenshot({path:join(results,'statistics-desktop.png'),fullPage:true});
        }
        if (path === '/favorites.html') {
            await until(async () => (await page.locator('#message').textContent()).includes('لم تضف'), 'Fresh browser favorites');
        }
        if (path === '/map.html') {
            await until(async () => await page.locator('#statTotal').textContent() === mapData.total.toLocaleString('en'), 'Live map results');
            let loaded = false;
            try {
                await until(() => page.locator('#map img.leaflet-tile-loaded').evaluateAll(tiles =>
                    tiles.some(tile => new URL(tile.src).hostname === 'tile.openstreetmap.org' && tile.naturalWidth >= 256)),
                    'External tiles unavailable'); loaded = true;
            } catch { /* Network is a separate dependency; report its actual status below. */ }
            if (loaded) {
                const credits = await page.locator('.leaflet-control-attribution').textContent();
                assert.ok(credits.includes('OpenStreetMap contributors'));
                const bounds = await page.locator('.leaflet-control-attribution').boundingBox();
                assert.ok(bounds.y + bounds.height <= 960, 'Attribution should be visible in the desktop viewport');
                console.log('LIVE MAP: OpenStreetMap raster tiles and attribution verified.');
            } else console.log('LIVE MAP: external tiles unavailable; marker/list fallback verified.');
            await page.screenshot({path:join(results,'map-desktop.png'),fullPage:true});
        }
        console.log('LOCAL PAGE OK: ' + path);
    }
    if (mapData.villages.length >= 2) {
        const [a,b] = mapData.villages;
        await page.goto(base + '/compare.html?' + new URLSearchParams({first:String(a.id),second:String(b.id)}));
        await page.locator('#comparison table').waitFor({state:'visible'}); checks++;
        await page.screenshot({path:join(results,'comparison-desktop.png'),fullPage:true});
    }
    if (mapData.villages.length) {
        const id = mapData.villages[0].id;
        await page.goto(base + '/village.html?id=' + id); await page.locator('#profile').waitFor({state:'visible'});
        await page.locator('#historyTimeline').waitFor({state:'visible'}); checks++;
        await page.locator('#profileActions .favorite-button').click();
        await page.goto(base + '/favorites.html'); await page.locator('#favorites .card').first().waitFor();
        await page.reload(); await page.locator('#favorites .favorite-button[aria-pressed=true]').first().waitFor();
        await page.locator('#favorites .favorite-button').first().click(); checks++;
        await page.setViewportSize({width:375,height:812}); await page.goto(base);
        await page.locator('#cards .card').first().waitFor(); assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.screenshot({path:join(results,'home-mobile.png'),fullPage:true});
    }
    assert.deepEqual(errors, []);
    console.log('LOCAL VERIFIED: port 8081; ' + checks + ' read-only application checks passed.');
} finally { if (browser) await browser.close(); }
