// All fixtures below are browser response overrides in a fresh test context.
// They are never written to the application database.
import assert from 'node:assert/strict';
import {join} from 'node:path';
import {setTimeout as pause} from 'node:timers/promises';

export async function milestoneChecks({base, api, newPage, check, until, results}) {
    const page = await newPage();
    const villages = (await api('/api/v1/villages/map')).villages;
    const first = String(villages[0].id), second = String(villages[1].id);
    const selectVillages = async (a = first, b = second) => {
        await page.locator('#firstVillage').waitFor({state:'visible'});
        await until(async () => !(await page.locator('#firstVillage').isDisabled()), 'Village choices not ready');
        await page.locator('#firstVillage').selectOption(a); await page.locator('#secondVillage').selectOption(b);
    };
    await check('shared homepage navigation and mobile menu', async () => {
        await page.goto(base);
        for (const [label, href] of [['الرئيسية','/'],['استكشف التجمعات','/villages.html'],['خريطة التجمعات','/map.html'],['مقارنة التجمعات','/compare.html'],['المفضلة','/favorites.html'],['الإحصائيات','/statistics.html']]) {
            assert.equal(await page.locator('.site-nav').getByRole('link', {name:label,exact:true}).getAttribute('href'), href);
        }
        await page.locator('.account-box').getByRole('link', {name:'تسجيل الدخول',exact:true}).waitFor();
        assert.equal(await page.locator('.account-box').getByRole('link', {name:'تسجيل الدخول',exact:true}).getAttribute('href'), '/review.html?mode=login#accountSection');
        assert.equal(await page.locator('.account-box').getByRole('link', {name:'إنشاء حساب',exact:true}).getAttribute('href'), '/review.html?mode=register#accountSection');
        assert.equal(await page.locator('.site-nav [data-nav-page=account],.site-nav [data-nav-page=editor]').count(), 0);
        assert.equal(await page.locator('[data-nav-page=review]').isVisible(), false);
        assert.equal(await page.locator('[data-nav-page=admin]').isVisible(), false);
        await page.setViewportSize({width:375,height:812});
        const toggle = page.getByRole('button', {name:'القائمة',exact:true});
        assert.equal(await toggle.getAttribute('aria-expanded'), 'false');
        await toggle.click(); assert.equal(await toggle.getAttribute('aria-expanded'), 'true');
        await page.keyboard.press('Escape'); assert.equal(await toggle.getAttribute('aria-expanded'), 'false');
        await toggle.click(); await page.locator('.site-nav').getByRole('link', {name:'المفضلة',exact:true}).click();
        await page.waitForURL('**/favorites.html');
        await until(async () => (await page.locator('#message').textContent()).includes('لم تضف'), 'Empty favorites');
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.setViewportSize({width:1280,height:900});
    });
    await check('comparison choices handle network failure retry and empty catalog', async () => {
        const pattern = '**/api/v1/villages/map';
        await page.route(pattern, route => route.abort()); await page.goto(base + '/compare.html');
        await until(() => page.locator('#retry').isVisible(), 'Choice loading failure');
        assert.ok(await page.locator('#compareNow').isDisabled());
        await page.unroute(pattern); await page.locator('#retry').click();
        await until(async () => !(await page.locator('#compareNow').isDisabled()), 'Choice retry');
        await page.route(pattern, route => route.fulfill({json:{villages:[],total:0,locatedCount:0,governorates:[]}}));
        await page.reload(); await until(async () => (await page.locator('#message').textContent()).includes('لا توجد تجمعات'), 'Empty comparison catalog');
        assert.ok(await page.locator('#compareNow').isDisabled()); await page.unroute(pattern);
    });
    await check('comparison uses real profiles and handles missing information', async () => {
        await page.goto(base + '/compare.html'); await selectVillages(); await page.locator('#compareNow').click();
        await page.locator('#comparison table').waitFor({state:'visible'});
        assert.equal(await page.locator('#comparison tbody tr').count(), 14);
        for (const label of ['نوع التجمع','الحالة التاريخية','القضاء التاريخي']) assert.equal(await page.locator('#comparison tbody th').filter({hasText:label}).count(),1);
        assert.ok((await page.locator('#comparison').textContent()).includes(villages[0].nameAr));
        assert.ok((await page.locator('#comparison').textContent()).includes('لا تتوفر معلومات موثقة'));
        assert.equal(await page.locator('#comparison').getByRole('link', {name:'الملف الكامل'}).count(), 2);
        assert.equal(await page.locator('#comparison').getByRole('link', {name:'على الخريطة'}).count(), 2);
        assert.equal(await page.locator(`#firstVillage option[value="${second}"]`).isDisabled(), true);
        await page.locator('#firstVillage').selectOption(String(villages[2].id)); assert.equal(await page.locator('#comparison').isVisible(), false);
    });
    await check('same village is rejected and comparison can reset', async () => {
        await page.goto(base + `/compare.html?first=${first}&second=${first}`);
        await until(async () => !(await page.locator('#compareNow').isDisabled()), 'Same-village deep link loaded');
        let profileRequests = 0;
        const listener = request => { if (/\/villages\/\d+\/profile$/.test(new URL(request.url()).pathname)) profileRequests++; };
        page.on('request', listener);
        await page.locator('#compareNow').click();
        await until(async () => (await page.locator('#message').textContent()).includes('بنفسه'), 'Same village validation');
        assert.equal(profileRequests, 0); page.off('request', listener);
        await page.locator('#resetCompare').click();
        assert.equal(await page.locator('#firstVillage').inputValue(), '');
        assert.equal(await page.locator('#secondVillage').inputValue(), '');
        assert.equal(await page.locator('#comparison').isVisible(), false);
    });
    await check('comparison labels population years and rejects unsafe content', async () => {
        const profiles = await Promise.all([first,second].map(id => api('/api/v1/villages/' + id + '/profile')));
        const attack = '<img src=x onerror="globalThis.milestoneXss=true">';
        profiles[0].nameAr = attack;
        profiles[0].population = [{referenceYear:2000,populationCount:123,sourceTitle:'Synthetic source',sourceUrl:'javascript:globalThis.milestoneXss=true'}];
        profiles[1].population = [{referenceYear:2010,populationCount:456}];
        profiles[1].latitude = null; profiles[1].longitude = null;
        const patterns = [first,second].map(id => '**/api/v1/villages/' + id + '/profile');
        for (let i=0; i<2; i++) await page.route(patterns[i], route => route.fulfill({json:profiles[i]}));
        await selectVillages(); await page.locator('#compareNow').click(); await page.locator('#comparison table').waitFor({state:'visible'});
        const population = await page.locator('#comparison tr').filter({hasText:'السكان حسب السنة'}).textContent();
        assert.ok(population.includes('2000') && population.includes('2010'));
        assert.equal(await page.locator('#comparison img, a[href^="javascript:"]').count(), 0);
        assert.equal(await page.evaluate(() => globalThis.milestoneXss), undefined);
        assert.equal(await page.locator('#comparison').getByRole('link', {name:'على الخريطة'}).count(), 1);
        await page.setViewportSize({width:375,height:812});
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.screenshot({path:join(results,'comparison-mobile.png'),fullPage:true});
        for (const pattern of patterns) await page.unroute(pattern);
        await page.setViewportSize({width:1280,height:900});
    });
    await check('comparison handles network failure and retry', async () => {
        const pattern = '**/api/v1/villages/' + first + '/profile';
        await page.route(pattern, route => route.abort()); await selectVillages(); await page.locator('#compareNow').click();
        await until(async () => (await page.locator('#message').textContent()).includes('تعذر الاتصال'), 'Comparison network error');
        assert.equal(await page.locator('#comparison').isVisible(), false);
        await page.unroute(pattern); await page.locator('#compareNow').click(); await page.locator('#comparison table').waitFor({state:'visible'});
    });
    await check('reset cancels an in-flight comparison without restoring stale results', async () => {
        const fixture = await api('/api/v1/villages/' + first + '/profile');
        const pattern = '**/api/v1/villages/' + first + '/profile';
        let release;
        const gate = new Promise(resolve => { release = resolve; });
        await page.route(pattern, async route => { await gate; try { await route.fulfill({json:fixture}); } catch { /* The request was cancelled by reset. */ } });
        await selectVillages(); const pending = page.waitForRequest(pattern);
        await page.locator('#compareNow').click(); await pending;
        await page.locator('#resetCompare').click(); release(); await pause(400);
        assert.equal(await page.locator('#comparison').isVisible(), false);
        assert.equal(await page.locator('#firstVillage').inputValue(), '');
        assert.ok((await page.locator('#message').textContent()).includes('اختر تجمعين'));
        await page.unroute(pattern);
    });
    await check('favorites add remove persist and link to profiles', async () => {
        await page.goto(base); await page.locator('#cards .favorite-button').first().waitFor();
        const card = page.locator('#cards .card').first(), name = await card.locator('h3').textContent();
        await card.locator('.favorite-button').click(); assert.equal(await card.locator('.favorite-button').getAttribute('aria-pressed'), 'true');
        await page.reload(); await page.locator('#cards .favorite-button[aria-pressed=true]').waitFor();
        await page.goto(base + '/favorites.html'); await page.locator('#favorites .card').waitFor();
        assert.ok((await page.locator('#favorites').textContent()).includes(name));
        await page.setViewportSize({width:375,height:812}); assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.screenshot({path:join(results,'favorites-mobile.png'),fullPage:true});
        await page.setViewportSize({width:1280,height:900});
        await page.locator('#favorites').getByRole('link', {name:'الملف الكامل'}).click(); await page.locator('#profile').waitFor({state:'visible'});
        assert.equal(await page.locator('#profileActions .favorite-button').getAttribute('aria-pressed'), 'true');
        await page.locator('#profileActions .favorite-button').click();
        await page.goto(base + '/favorites.html'); await until(async () => (await page.locator('#message').textContent()).includes('لم تضف'), 'Removed favorite');
        assert.equal(await page.locator('#favorites .card').count(), 0);
    });
    await check('favorites tolerate deleted IDs malformed data and blocked storage', async () => {
        await page.evaluate(() => localStorage.setItem('qaryati.favorites.v1', JSON.stringify(['999999'])));
        await page.reload(); await page.locator('#favorites .card').waitFor();
        assert.ok((await page.locator('#favorites').textContent()).includes('غير متاح'));
        await page.locator('#favorites .favorite-button').click();
        await until(async () => (await page.locator('#message').textContent()).includes('لم تضف'), 'Removed unavailable village');
        await page.evaluate(() => localStorage.setItem('qaryati.favorites.v1', '{bad json'));
        await page.reload(); await page.locator('#favoriteStorageStatus').waitFor();
        assert.ok((await page.locator('#favoriteStorageStatus').textContent()).includes('تعذر قراءة'));
        await page.evaluate(() => localStorage.removeItem('qaryati.favorites.v1'));
        await page.goto(base); await page.locator('#cards .favorite-button').first().waitFor();
        await page.evaluate(() => { Storage.prototype.setItem = () => { throw new DOMException('Blocked', 'SecurityError'); }; });
        await page.locator('#cards .favorite-button').first().click();
        assert.equal(await page.locator('#cards .favorite-button').first().getAttribute('aria-pressed'), 'true');
        assert.equal(await page.evaluate(() => localStorage.getItem('qaryati.favorites.v1')), null, 'Failed writes must not claim persistence');
        assert.ok((await page.locator('#favoriteStorageStatus').textContent()).includes('تعذر حفظ'));
        await page.reload();
    });
    await check('statistics reflect the live API and empty data charts', async () => {
        const data = await api('/api/v1/statistics/overview'); await page.goto(base + '/statistics.html');
        await page.locator('#dashboard').waitFor({state:'visible'});
        assert.equal(await page.locator('[data-metric=totalVillages] strong').textContent(), String(data.totalVillages));
        assert.equal(await page.locator('#governorateChart .bar-fill').count(), data.villagesByGovernorate.length);
        assert.equal(await page.locator('#populationChart .bar-fill').count(), data.populationByYear.length);
        const empty = Object.fromEntries(Object.keys(data).map(key => [key, Array.isArray(data[key]) ? [] : 0]));
        await page.route('**/api/v1/statistics/overview', route => route.fulfill({json:empty}));
        await page.locator('#refresh').click();
        await until(async () => (await page.locator('[data-metric=totalVillages] strong').textContent()) === '0', 'Zero statistics');
        assert.equal(await page.locator('.bar-fill').evaluateAll(nodes => nodes.every(n => !n.style.width.includes('NaN'))), true);
        const populated = {...data,populationRecords:3,villagesWithPopulationRecords:2,populationByYear:[{year:2000,records:2,villages:1},{year:2010,records:1,villages:1}]};
        await page.unroute('**/api/v1/statistics/overview');
        await page.route('**/api/v1/statistics/overview', route => route.fulfill({json:populated}));
        await page.locator('#refresh').click(); await until(async () => await page.locator('#populationChart .bar-fill').count() === 2, 'Population-year chart');
        assert.ok((await page.locator('#populationChart').textContent()).includes('2000'));
        await page.setViewportSize({width:375,height:812}); assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.screenshot({path:join(results,'statistics-mobile.png'),fullPage:true});
        await page.unroute('**/api/v1/statistics/overview'); await page.setViewportSize({width:1280,height:900});
    });
    await check('statistics network failure can recover', async () => {
        await page.route('**/api/v1/statistics/overview', route => route.abort()); await page.locator('#refresh').click();
        await until(async () => (await page.locator('#message').textContent()).includes('تعذر الاتصال'), 'Statistics error');
        assert.equal(await page.locator('#dashboard').isVisible(), false);
        await page.unroute('**/api/v1/statistics/overview'); await page.locator('#refresh').click(); await page.locator('#dashboard').waitFor({state:'visible'});
    });
    await check('timeline sorts dates keeps undated events and expands descriptions', async () => {
        const fixture = await api('/api/v1/villages/' + first + '/profile');
        fixture.history = [{id:3,eventYear:null,title:'Synthetic undated',description:null},
            {id:2,eventYear:2010,title:'Synthetic later',description:'Synthetic description '.repeat(40),sourceTitle:'Synthetic source',sourceUrl:'https://example.invalid/source'},
            {id:1,eventYear:1900,title:'Synthetic earlier',description:'Synthetic short description'}];
        const pattern = '**/api/v1/villages/' + first + '/profile';
        await page.route(pattern, route => route.fulfill({json:fixture})); await page.goto(base + '/village.html?id=' + first);
        await page.locator('#historyTimeline .timeline').waitFor();
        assert.deepEqual(await page.locator('#historyTimeline li').evaluateAll(nodes => nodes.map(n => n.dataset.eventYear)), ['1900','2010','']);
        assert.ok((await page.locator('#historyTimeline').textContent()).includes('تاريخ غير محدد'));
        const more = page.locator('#historyTimeline .more'); assert.equal(await more.getAttribute('aria-expanded'), 'false');
        await more.click(); assert.equal(await more.getAttribute('aria-expanded'), 'true');
        await more.click(); assert.equal(await more.getAttribute('aria-expanded'), 'false');
        assert.equal(await page.locator('#historyTimeline a').getAttribute('rel'), 'noopener noreferrer');
        await page.setViewportSize({width:375,height:812}); assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.screenshot({path:join(results,'timeline-mobile.png'),fullPage:true});
        await page.unroute(pattern);
        await page.route(pattern, route => route.fulfill({json:{...fixture,history:[]}})); await page.reload(); await page.locator('#profile').waitFor({state:'visible'});
        assert.ok((await page.locator('#historyTimeline').textContent()).includes('لا تتوفر أحداث تاريخية موثقة لهذا التجمع حاليًا'));
        await page.unroute(pattern);
    });
    await check('search keeps a governorate loading error visible while results succeed', async () => {
        const pattern = '**/api/v1/statistics/overview'; await page.route(pattern, route => route.abort());
        await page.goto(base + '/villages.html'); await page.locator('#cards .card').first().waitFor();
        await until(async () => (await page.locator('#filterMessage').textContent()).includes('تعذر تحميل'), 'Governorate loading feedback');
        assert.equal(await page.locator('#cards .card').count(), Math.min(6, villages.length)); await page.unroute(pattern);
    });
    await check('clear search restores counts and homepage mobile layout', async () => {
        await page.goto(base + '/villages.html'); await page.locator('#cards .card').first().waitFor();
        await page.locator('#name').fill('no-such-village'); await page.locator('#searchForm button[type=submit]').click();
        await until(async () => (await page.locator('#state').textContent()).includes('لا توجد تجمعات'), 'Search empty state');
        assert.equal(await page.locator('#cards .card').count(), 0);
        await page.locator('#clear').click(); await until(async () => await page.locator('#cards .card').count() === Math.min(6, villages.length), 'Clear filters');
        assert.ok((await page.locator('#count').textContent()).includes(String(villages.length)));
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.goto(base); await page.locator('#cards .card').first().waitFor();
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.screenshot({path:join(results,'home-mobile.png'),fullPage:true});
    });
    await page.context().close();
}
