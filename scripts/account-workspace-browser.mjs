import assert from 'node:assert/strict';
import {join} from 'node:path';

export async function accountWorkspaceChecks({base,newPage,check,register,login,results,audit}) {
    const page=await newPage();
    try {
        const member=await register(page,'workspace');
        await login(page,member.email);
        const overview='/identity.html?tab=overview';
        await check('workspace: real overview, role isolation and logical sidebar placement',async()=>{
            await page.locator('.account-menu > summary').click();
            await page.locator('.account-menu a[href="/identity.html?tab=overview"]').click();
            await page.locator('.account-metrics').waitFor();
            assert.equal(await page.locator('#accountSidebar [aria-current=page]').getAttribute('href'),overview);
            assert.equal(await page.locator('.account-metrics strong').count(),3);
            assert.equal(await page.locator('#accountSidebar a[href^="/admin"]').count(),0);
            assert.equal(await page.locator('#accountSidebar a[href*="review-queue"]').count(),0);
            for (const language of ['ar','en']) {
                await page.evaluate(lang=>QaryatiI18n.setLanguage(lang),language);
                await page.setViewportSize({width:1440,height:900});
                const [sidebar,content]=await Promise.all([page.locator('#accountSidebar').boundingBox(),page.locator('.account-content').boundingBox()]);
                assert.equal(sidebar.x>content.x,language==='ar');
                await page.screenshot({path:join(results,'design','workspace-overview-'+language+'-1440.png')});
                for(const width of [320,390,768]) {
                    await page.setViewportSize({width,height:860});
                    assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);
                    const disclosure=page.locator('#accountSidebar summary');
                    await disclosure.waitFor();
                    if(!await disclosure.evaluate(e=>e.parentElement.open))await disclosure.click();
                    await page.locator('#accountSidebar [aria-current=page]').waitFor();
                    if(width===390)await page.screenshot({path:join(results,'design','workspace-overview-'+language+'-390.png')});
                    await disclosure.click();
                }
            }
            await page.evaluate(()=>QaryatiI18n.setLanguage('ar'));
            await page.setViewportSize({width:1440,height:900});
        });
        await check('workspace: profile validation, public visibility, heritage selection and saved language',async()=>{
            await page.locator('#accountSidebar a[href="/identity.html?tab=identity"]').click();
            const form=page.locator('.profile-editor');
            const username=form.locator('[name=username]');
            await username.fill('invalid username');
            await form.locator('button[type=submit]').click();
            assert.equal(await username.getAttribute('aria-invalid'),'true');
            await username.fill('workspace_test');
            await form.locator('[name=displayName]').fill('Workspace profile');
            await form.locator('[name=publicProfile]').check();
            await form.locator('[name=publicMembership]').check();
            await form.locator('[name=languagePreference]').selectOption('en');
            await form.getByRole('button',{name:'إضافة تجمع مرتبط',exact:true}).click();
            const search=form.locator('.profile-connection input[type=search]').first();
            await search.fill('Battir');
            await form.locator('.profile-connection .community-actions button').first().click();
            await form.locator('button[type=submit]').click();
            await page.locator('.profile-footer a[href*="?profile="]').waitFor();
            assert.equal(await page.locator('html').getAttribute('dir'),'ltr');
            await page.reload();
            await page.locator('.profile-editor').waitFor();
            assert.equal(await form.locator('[name=publicMembership]').isChecked(),true);
            assert.equal(await username.inputValue(),'workspace_test');
            assert.ok(await form.locator('input[name=connection]').inputValue());
            for(const language of ['ar','en']) {
                await page.evaluate(lang=>QaryatiI18n.setLanguage(lang),language);
                const appearance=language==='ar' ? 'المظهر الشخصي' : 'Profile appearance';
                await form.getByRole('heading',{name:appearance,exact:true}).waitFor();
                await form.locator('button[type=submit]').filter({hasText:language==='ar' ? 'حفظ' : 'Save'}).waitFor();
                for(const width of [1440,390]) {
                    await page.setViewportSize({width,height:880});
                    assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);
                    await page.screenshot({path:join(results,'design','workspace-profile-'+language+'-'+width+'.png'),fullPage:true});
                }
            }
            await page.setViewportSize({width:1440,height:900});
            await page.evaluate(()=>QaryatiI18n.setLanguage('ar'));
        });
        await check('workspace: bookmarked settings, messages and contribution links remain available',async()=>{
            await page.goto(base+'/community.html?tab=settings');
            await page.locator('.settings-editor').waitFor();
            const notify=page.locator('.settings-editor [name=notify]');
            await notify.setChecked(!await notify.isChecked());
            const expected=await notify.isChecked();
            const saved = page.waitForResponse(r => r.url().endsWith('/api/v1/community/me') && r.request().method()==='PUT');
            await page.locator('.settings-editor button[type=submit]').click();
            assert.ok((await saved).ok());
            await page.reload();
            await notify.waitFor();
            assert.equal(await notify.isChecked(),expected);
            await page.goto(base+'/community.html?view=messages');
            await page.locator('#accountSidebar [aria-current=page]').waitFor();
            assert.equal(await page.locator('#communityNav button').count(),2);
            await page.goto(base+'/review.html#editorSection');
            await page.locator('#editorSection').waitFor();
            await page.locator('#accountSidebar a[href="/identity.html?tab=overview"]').click();
            await page.locator('.account-metrics').waitFor();
            await page.locator('.account-menu > summary').focus();
            await page.keyboard.press('Enter');
            assert.equal(await page.locator('.account-menu').evaluate(e=>e.open),true);
            await page.keyboard.press('Escape');
            assert.equal(await page.locator('.account-menu').evaluate(e=>e.open),false);
        });
        await check('workspace: accessible overview and profile at supported widths',async()=>{
            for(const [path,name,selector] of [[overview,'workspace-overview-a11y','.account-metrics'],
                ['/identity.html','workspace-profile-a11y','.profile-editor']]) {
                await audit(page,path,name,()=>page.locator(selector).waitFor());
            }
        });
    }finally{await page.context().close();}
}

