import assert from 'node:assert/strict';
import {join} from 'node:path';
import {wizardMode, wizardCategory, wizardNext, wizardVillage} from './contribution-wizard-controls.mjs';

export async function i18nChecks({base, newPage, check, until, api, login, register, adminEmail, results}) {
    const page = await newPage();
    const lang = value => page.locator(`[data-language="${value}"]`);
    const switchTo = async value => {
        await lang(value).click();
        assert.equal(await page.locator('html').getAttribute('lang'), value);
        assert.equal(await page.locator('html').getAttribute('dir'), value === 'ar' ? 'rtl' : 'ltr');
        assert.equal(await lang(value).getAttribute('aria-pressed'), 'true');
    };
    const sites = [
        ['home', '/', 'Palestine,'],
        ['directory', '/villages.html', 'Explore cities, towns and villages'],
        ['map', '/map.html', 'Map of Palestinian localities'],
        ['compare', '/compare.html', 'Compare Palestinian localities'],
        ['favorites', '/favorites.html', 'Favorite localities'],
        ['about', '/about.html', 'The memory of a place,'],
        ['community', '/community.html', 'Qaryati Community'],
        ['identity', '/identity.html', 'My Qaryati identity'],
        ['account', '/review.html', 'Account and contributions'],
        ['registration', '/review.html?mode=register#accountSection', 'Account and contributions'],
        ['profile', '/village.html?id=1', null],
        ['admin', '/admin.html', 'Admin dashboard'],
    ];
    const labels = page => page.locator('#siteNav a').allTextContents();

    try {
        await check('i18n defaults to Arabic and validates catalog keys, interpolation and fallback', async () => {
            await page.goto(base);
            assert.equal(await page.locator('html').getAttribute('dir'), 'rtl');
            assert.equal(await page.locator('html').getAttribute('lang'), 'ar');
            assert.equal(await lang('ar').getAttribute('aria-pressed'), 'true');
            assert.deepEqual(await page.evaluate(() => Object.keys(QaryatiMessagesAr).sort()),
                await page.evaluate(() => Object.keys(QaryatiMessagesEn).sort()));
            assert.equal(await page.evaluate(() => QaryatiI18n.t('missing.example', {}, 'Safe fallback')), 'Safe fallback');
            assert.equal(await page.evaluate(() => QaryatiI18n.t('missing.example')), '');
            await switchTo('en');
            assert.equal(await page.evaluate(() => QaryatiI18n.count('shared.locality_count', 2)), '2 localities');
            const authored = await page.evaluate(async () => {
                const node = document.createElement('p');
                node.textContent = 'بحث';
                QaryatiI18n.authored(node);
                document.body.append(node);
                await new Promise(resolve => requestAnimationFrame(resolve));
                const badge = node.previousElementSibling;
                const result = [node.textContent, node.lang, badge.textContent];
                badge.remove();
                node.remove();
                return result;
            });
            assert.deepEqual(authored, ['بحث', 'ar', 'Arabic original']);
            assert.match(await page.title(), /Qaryati/);
            await page.reload();
            assert.equal(await page.locator('html').getAttribute('lang'), 'en');
            const state = await page.context().storageState();
            const reopened = await page.context().browser().newContext({storageState: state});
            try {
                const tab = await reopened.newPage();
                await tab.goto(base + '/about.html');
                assert.equal(await tab.locator('html').getAttribute('lang'), 'en');
            } finally { await reopened.close(); }
            await lang('ar').focus();
            await lang('ar').press('Enter');
            assert.equal(await page.locator('html').getAttribute('lang'), 'ar');
        });
        await check('i18n switches all public pages and fits four widths in both directions', async () => {
            for (const [name, path, heading] of sites) {
                await page.goto(base + path);
                await switchTo('en');
                assert.ok((await labels(page)).includes('Home'), name);
                if (heading) assert.ok((await page.locator('main h1').first().textContent()).includes(heading), name);
                assert.match(await page.title(), /Qaryati/);
                if (name === 'profile') await until(async () => Boolean(await page.locator('#villageName').textContent()), 'Profile heading');
                if (name === 'map') await page.locator('.leaflet-container').first().waitFor();
                for (const language of ['en', 'ar']) {
                    await switchTo(language);
                    for (const width of [320, 390, 768, 1440]) {
                        await page.setViewportSize({width,height:940});
                        const overflow = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
                        assert.ok(overflow <= 1, `${name} ${language} ${width}px overflows by ${overflow}px`);
                        if (['home', 'profile', 'map', 'compare'].includes(name) && [390,1440].includes(width)) {
                            await page.screenshot({path:join(results, 'design', `i18n-${name}-${language}-${width}.png`)});
                        }
                    }
                }
            }
        });
        await check('registration shows short password guidance and localizes length errors on demand', async () => {
            await page.goto(base + '/review.html?mode=register#accountSection');
            const form = page.locator('#registerForm');
            const password = form.locator('#registerPassword');
            const hint = form.locator('#registerPasswordHint');
            const error = form.locator('#registerPasswordError');
            await form.waitFor({state:'visible'});
            assert.equal(await password.getAttribute('minlength'), '12');
            assert.equal(await password.getAttribute('maxlength'), '72');
            assert.equal(await hint.textContent(), '12 حرفًا على الأقل.');
            assert.ok(await error.isHidden());
            await form.locator('#registerName').fill('مستخدم اختبار');
            await form.locator('#registerEmail').fill('password-guidance@example.test');
            await password.fill('short');
            await form.locator('#registerSubmit').click();
            assert.equal(await error.textContent(), 'استخدم كلمة مرور من 12 حرفًا على الأقل.');
            await switchTo('en');
            assert.equal(await hint.textContent(), 'At least 12 characters.');
            assert.equal(await error.textContent(), 'Use at least 12 characters.');
            await password.fill('ب'.repeat(40));
            assert.ok(await error.isHidden());
            await form.locator('#registerSubmit').click();
            assert.equal(await error.textContent(), 'That password is too long. Try a shorter one.');
            await switchTo('ar');
            assert.equal(await error.textContent(), 'كلمة المرور طويلة جدًا. جرّب كلمة أقصر.');
            assert.equal(await password.getAttribute('aria-describedby'), 'registerPasswordHint registerPasswordError');
            await password.fill('A long test password');
            assert.ok(await error.isHidden());
        });
        const [battir, burqin] = await Promise.all(['بتير', 'Burqin'].map(async name => {
            const result = await api('/api/v1/villages/search?name=' + encodeURIComponent(name));
            return result.villages[0];
        }));
        await check('i18n retains directory filters and supports Arabic and English searches', async () => {
            await page.goto(base + '/villages.html?name=' + encodeURIComponent('بتير'));
            await until(async () => (await page.locator('.village-card h3').first().textContent()) === battir.nameAr, 'Arabic search');
            const old = page.url();
            await switchTo('en');
            assert.equal(page.url(), old);
            assert.equal(await page.locator('#name').inputValue(), 'بتير');
            assert.equal(await page.locator('.village-card h3').first().textContent(), battir.nameEn);
            await page.locator('#name').fill('Burqin');
            await until(async () => (await page.locator('.village-card h3').first().textContent()) === burqin.nameEn, 'English search');
            await switchTo('ar');
            assert.equal(await page.locator('.village-card h3').first().textContent(), burqin.nameAr);
        });
        await check('i18n keeps the active map pin and comparison results while labels change', async () => {
            await page.goto(base + '/map.html?village=' + battir.id);
            await until(async () => (await page.locator('#detailName').textContent()) === battir.nameAr, 'Selected map place');
            const mapURL = page.url();
            const tiles = await page.locator('.leaflet-container').first().elementHandle();
            await switchTo('en');
            assert.equal(await page.locator('#detailName').textContent(), battir.nameEn);
            assert.equal(page.url(), mapURL);
            assert.ok(await tiles.evaluate(node => node.isConnected));

            await page.goto(base + '/compare.html?a=' + battir.id + '&b=' + burqin.id);
            await page.locator('#comparison table').waitFor({state:'visible'});
            const table = await page.locator('#comparison table').elementHandle();
            const pairURL = page.url();
            await switchTo('ar');
            assert.ok(await table.evaluate(node => node.isConnected));
            assert.equal(page.url(), pairURL);
            assert.match(await page.locator('#comparison caption').textContent(), /مقارنة/);
            await switchTo('en');
            assert.match(await page.locator('#comparison caption').textContent(), /Comparison/);
        });
        await check('i18n preserves login input, role restrictions and the contribution draft', async () => {
            const visitor = await register(page, 'language-visitor');
            await page.goto(base + '/review.html#accountSection');
            await page.locator('#loginEmail').fill(visitor.email);
            await switchTo('ar');
            assert.equal(await page.locator('#loginEmail').inputValue(), visitor.email);
            await switchTo('en');
            await login(page, visitor.email);
            await page.goto(base + '/admin.html');
            await until(async () => /this page is for administrators/i.test(await page.locator('#adminNotice').textContent()),
                'Visitor remains barred from admin');
            await switchTo('ar');
            assert.match(await page.locator('#adminNotice').textContent(), /مسؤولين فقط/);

            await page.goto(base + '/review.html#editorSection');
            await page.locator('#localityQuery').waitFor({state:'visible'});
            const original = 'معلومة اختبار ثابتة';
            await page.locator('#localityQuery').fill(original);
            await switchTo('en');
            assert.equal(await page.locator('#localityQuery').inputValue(), original);
            assert.equal(await page.locator('[data-wizard-step="1"]').isVisible(), true);
            await switchTo('ar');
            assert.equal(await page.locator('#localityQuery').inputValue(), original);
            await wizardMode(page, 'CREATE');
            await wizardNext(page, 2);
            const draft = page.locator('#wizardFields [name="nameAr"]');
            await draft.fill(original);
            await switchTo('en');
            assert.equal(await draft.inputValue(), original);
            assert.match(await page.locator('#wizardTitle2').textContent(), /proposing to change/i);
            await switchTo('ar');
            assert.equal(await draft.inputValue(), original);
            await page.locator('#wizardPrevious').click();
            await wizardMode(page, 'ADD_FACT');
            await wizardVillage(page, battir);
            await wizardNext(page, 2);
            await wizardCategory(page, 'POPULATION');
            await page.locator('#wizardFields [name="populationCount"]').fill('5');
            await page.locator('#wizardFields [name="referenceYear"]').fill('2000');
            await page.locator('#wizardFields [name="observationType"]').selectOption('CENSUS');
            await wizardNext(page, 3);
            await page.locator('#submission-evidence-title').fill('بحث');
            await page.locator('#submission-evidence-url').fill('https://example.test/i18n-test');
            await page.locator('#submission-evidence-note').fill(original);
            await switchTo('en');
            assert.match(await page.locator('#wizardTitle3').textContent(), /source of this information/i);
            assert.equal(await page.locator('#submission-evidence-note').inputValue(), original);
            await wizardNext(page, 4);
            assert.match(await page.locator('#wizardTitle4').textContent(), /review your contribution/i);
            assert.ok((await page.locator('#wizardSummary [data-i18n-editorial]').allTextContents()).includes('بحث'));
            await switchTo('ar');
            assert.ok((await page.locator('#wizardSummary [data-i18n-editorial]').allTextContents()).includes(original));
            await page.locator('.account-menu > summary').click();
            await page.locator('#headerLogout').click();
            await until(async () => !(await page.locator('#headerLogout').count()), 'Visitor signed out');
            await login(page, adminEmail);
            await page.goto(base + '/admin.html');
            await until(async () => (await page.locator('#adminStats .admin-stat').count()) > 0, 'Administrator has access');
            await switchTo('en');
            assert.ok((await page.locator('[data-tab-list]').textContent()).includes('Users'));
            for (const [tab, label] of [['overview', 'Overview'], ['contributions', 'Contributions'],
                ['quality', 'Data quality'], ['activity', 'Activity log']]) {
                const control = page.locator(`[data-tab-target="${tab}"]`);
                assert.equal(await control.textContent(), label);
                await control.click();
                assert.equal(await control.getAttribute('aria-selected'), 'true');
            }
            await page.locator('[data-tab-target="users"]').click();
            await page.locator('#usersFilter input').first().fill('draft filter');
            await switchTo('ar');
            assert.equal(await page.locator('#usersFilter input').first().inputValue(), 'draft filter');
            assert.equal(await page.locator('[data-tab-target="users"]').getAttribute('aria-selected'), 'true');
        });
    } finally {
        await page.context().close();
    }
}
