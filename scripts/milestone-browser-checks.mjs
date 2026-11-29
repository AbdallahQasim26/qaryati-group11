// All fixtures below are browser response overrides in a fresh test context.
// They are never written to the application database.
import assert from 'node:assert/strict';
import {join} from 'node:path';
import {setTimeout as pause} from 'node:timers/promises';

export async function milestoneChecks({base, api, newPage, check, until, results}) {
    const page = await newPage();
    const villages = (await api('/api/v1/villages/map')).villages;
    const first = String(villages[0].id), second = String(villages[1].id);
    const picker = name => page.locator('[data-picker="' + name + '"]');
    const option = (name, id) => page.locator('#' + name + 'Options-' + id);
    const openPicker = async name => {
        const change = picker(name).getByRole('button', {name:'تغيير التجمع'});
        if (await change.isVisible()) await change.click();
        return page.locator('#' + name + 'Village');
    };
    const selectVillages = async () => {
        await page.goto(base + '/compare.html');
        for (const [name,id] of [['first',first],['second',second]]) {
            await (await openPicker(name)).fill(villages.find(village => String(village.id) === id).nameAr);
            await option(name, id).click();
        }
    };
    await check('shared homepage navigation and mobile menu', async () => {
        await page.goto(base);
        for (const [label, href] of [['الرئيسية','/'],['استكشف التجمعات','/villages.html'],['خريطة التجمعات','/map.html'],['مقارنة التجمعات','/compare.html'],['المفضلة','/favorites.html'],['عن قريتي','/about.html']]) {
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
        assert.equal(await page.locator('#siteNav').getByRole('link', {name:'الإحصائيات',exact:true}).count(), 0);
        await page.keyboard.press('Escape'); assert.equal(await toggle.getAttribute('aria-expanded'), 'false');
        await toggle.click(); await page.locator('.site-nav').getByRole('link', {name:'المفضلة',exact:true}).click();
        await page.waitForURL('**/favorites.html');
        await until(async () => (await page.locator('#message').textContent()).includes('لم تضف'), 'Empty favorites');
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.setViewportSize({width:1280,height:900});
    });
    await check('comparison choices handle network failure retry and empty catalog', async () => {
        const pattern = '**/api/v1/villages/search?*';
        await page.route(pattern, route => route.abort()); await page.goto(base + '/compare.html');
        await page.locator('#firstVillage').fill(villages[0].nameAr);
        const retry = picker('first').locator('[data-retry]');
        await retry.waitFor();
        assert.ok(await page.locator('#compareNow').isDisabled());
        await page.unroute(pattern); await retry.click();
        await option('first', first).waitFor();
        await page.route(pattern, route => route.fulfill({json:{villages:[],totalElements:0,totalPages:0}}));
        await page.reload();
        await page.locator('#secondVillage').focus();
        await until(async () => (await picker('second').locator('[data-feedback]').textContent()).includes('لا توجد تجمعات'), 'Empty comparison catalog');
        assert.ok(await page.locator('#compareNow').isDisabled()); await page.unroute(pattern);
    });
    await check('comparison uses real profiles and handles missing information', async () => {
        await selectVillages(); await page.locator('#compareNow').click();
        await page.locator('#comparison table').waitFor({state:'visible'});
        assert.deepEqual(await page.locator('#comparison tbody th').allTextContents(), [
            'المعلومات الأساسية', 'الموقع الجغرافي', 'السكان', 'التاريخ',
            'التراث والمعالم', 'الزراعة والاقتصاد', 'المرافق والخدمات', 'المصادر والمراجع'
        ]);
        assert.ok((await page.locator('#comparison').textContent()).includes(villages[0].nameAr));
        assert.ok((await page.locator('#comparison').textContent()).includes('لا تتوفر معلومات موثقة'));
        assert.equal(await page.locator('#comparison').getByRole('link', {name:'الملف الكامل'}).count(), 2);
        assert.equal(await page.locator('#comparison').getByRole('link', {name:'على الخريطة'}).count(), 2);
        const input = await openPicker('first');
        await input.fill(villages[1].nameAr);
        await option('first', second).waitFor();
        assert.equal(await option('first', second).getAttribute('aria-disabled'), 'true');
        await input.fill(villages[2].nameAr);
        await option('first', villages[2].id).click();
        assert.ok(await page.locator('#comparison').isHidden());
    });
    await check('same village is rejected and comparison can reset', async () => {
        let profileRequests = 0;
        const listener = request => { if (/\/villages\/\d+\/profile$/.test(new URL(request.url()).pathname)) profileRequests++; };
        page.on('request', listener);
        await page.goto(base + `/compare.html?first=${first}&second=${first}`);
        await until(async () => (await page.locator('#message').textContent()) === 'اختر تجمعين مختلفين للمقارنة.', 'Same village validation');
        assert.ok(await page.locator('#compareNow').isDisabled());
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
        const population = await page.locator('#comparison tr').filter({has:page.getByRole('rowheader', {name:'السكان',exact:true})}).textContent();
        assert.ok(population.includes('2000') && population.includes('2010'));
        assert.ok((await page.locator('#comparison').textContent()).includes(attack));
        assert.equal(await page.locator('#comparison img[onerror], #comparison img[src="x"], a[href^="javascript:"]').count(), 0);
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
        await until(async () => (await page.locator('#message').textContent()).includes('تعذّر تحميل المقارنة'), 'Comparison network error');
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
        assert.match(await page.locator('#message').textContent(), /تعيين المقارنة/);
        assert.equal(new URL(page.url()).search, '');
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
        await page.goto(base + '/favorites.html'); await until(async () => (await page.locator('#message').textContent()) === 'لم تضف أي تجمع إلى المفضلة بعد.', 'Removed favorite');
        assert.equal(await page.locator('#favorites .card').count(), 0);
    });
    await check('favorites tolerate deleted IDs malformed data and blocked storage', async () => {
        await page.evaluate(() => localStorage.setItem('qaryati.favorites.v1', JSON.stringify(['999999'])));
        await page.reload(); await page.locator('#favorites .card').waitFor();
        assert.ok((await page.locator('#favorites').textContent()).includes('غير متاح'));
        await page.locator('#favorites .favorite-button').click();
        await until(async () => (await page.locator('#message').textContent()) === 'لم تضف أي تجمع إلى المفضلة بعد.', 'Removed unavailable village');
        await page.evaluate(() => localStorage.setItem('qaryati.favorites.v1', '{bad json'));
        await page.reload(); await page.locator('#favoriteStorageStatus').waitFor();
        assert.equal(await page.locator('#favoriteStorageStatus').textContent(), 'تعذر فتح المفضلة المحفوظة.');
        await page.evaluate(() => localStorage.removeItem('qaryati.favorites.v1'));
        await page.goto(base); await page.locator('#cards .favorite-button').first().waitFor();
        await page.evaluate(() => { Storage.prototype.setItem = () => { throw new DOMException('Blocked', 'SecurityError'); }; });
        await page.locator('#cards .favorite-button').first().click();
        assert.equal(await page.locator('#cards .favorite-button').first().getAttribute('aria-pressed'), 'true');
        assert.equal(await page.evaluate(() => localStorage.getItem('qaryati.favorites.v1')), null, 'Failed writes must not claim persistence');
        assert.equal(await page.locator('#favoriteStorageStatus').textContent(), 'ستبقى المفضلة في هذه الصفحة فقط.');
        await page.reload();
    });
    await check('homepage statistics display zero counts and no empty governorate links', async () => {
        const data = await api('/api/v1/statistics/overview');
        const empty = Object.fromEntries(Object.keys(data).map(key => [key, Array.isArray(data[key]) ? [] : 0]));
        await page.route('**/api/v1/statistics/overview', route => route.fulfill({json:empty}));
        await page.goto(base);
        await page.locator('#summary').waitFor({state:'visible'});
        assert.deepEqual(await page.locator('#summaryTiles dd').allTextContents(), ['0','0','0','0']);
        assert.equal(await page.locator('#governorates').isVisible(), false);
        await page.unroute('**/api/v1/statistics/overview');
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
        await until(async () => (await page.locator('#state').textContent()) === 'لا توجد نتائج. جرّب اسمًا آخر أو غيّر الفلاتر.', 'Search empty state');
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
