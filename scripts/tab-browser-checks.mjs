import assert from 'node:assert/strict';
import {join} from 'node:path';

/** Navigate through the actual UI, including in legacy workflow regression checks. */
export async function openSection(page,key) {
    await page.locator(`[data-tab-target="${key}"]`).click();
    await page.locator(`[data-tab-panel="${key}"]`).waitFor({state:'visible'});
}

export async function tabChecks({base,api,newPage,check,until,audit,password,adminEmail,results,runId}) {
    const page=await newPage();
    async function only(key) {
        await until(async()=>await page.locator(`[data-tab-panel="${key}"]`).isVisible(),'Selected section '+key);
        assert.equal(await page.locator('[data-tab-panel]:visible').count(),1);
        assert.equal(await page.locator('[role=tab][aria-selected=true]:visible').count(),1);
        assert.equal(await page.locator('[role=tab][tabindex="0"]:visible').count(),1);
        assert.equal(await page.locator(`[data-tab-target="${key}"]`).getAttribute('aria-selected'),'true');
    }
    async function login() {
        await page.locator('#loginForm [name=email]').fill(adminEmail);await page.locator('#loginForm [name=password]').fill(password);
        await page.locator('#loginForm button[type=submit]').click();await page.locator('.account-name').waitFor();
    }
    try {
        await check('tabs: account defaults and legacy protected links survive login',async()=>{
            await page.goto(base+'/review.html#reviewSection');await page.locator('#loginForm').waitFor();await only('account');
            assert.ok((await page.locator('#accessNotice').textContent()).includes('سجل الدخول'));
            assert.equal(await page.locator('[data-tab-target="review-queue"]').isVisible(),false);
            await login();await only('review-queue');
            await page.goto(base+'/review.html');await only('account');
            await page.locator('[data-tab-target="permissions"]').waitFor({state:'visible'});
            assert.equal(await page.locator('[data-tab-target]:visible').count(),5);
        });
        await check('tabs: account shortcuts preserve drafts and history without reload',async()=>{
            await page.evaluate(()=>globalThis.tabPageMarker='account-stays-loaded');
            await openSection(page,'edit-request');await only('edit-request');
            await page.locator('#wizardModes input[value=CREATE]').check();
            await page.locator('#wizardNext').click();
            await page.locator('#editForm [name=nameAr]').fill('مسودة محفوظة أثناء التنقل');
            await openSection(page,'my-requests');await only('my-requests');assert.equal(new URL(page.url()).hash,'#my-requests');
            await page.goBack();await only('edit-request');assert.equal(await page.locator('#editForm [name=nameAr]').inputValue(),'مسودة محفوظة أثناء التنقل');
            await page.goForward();await only('my-requests');
            await openSection(page,'account');await page.locator('#accountContributionLink').click();await only('edit-request');
            assert.equal(new URL(page.url()).hash,'#edit-request');
            assert.equal(await page.evaluate(()=>globalThis.tabPageMarker),'account-stays-loaded');
        });
        await check('tabs: all account hashes and legacy aliases select exactly one panel',async()=>{
            for(const [hash,key] of [['account','account'],['edit-request','edit-request'],['my-requests','my-requests'],['review-queue','review-queue'],['permissions','permissions'],['editorSection','edit-request'],['mineSection','my-requests'],['adminSection','permissions']]){
                await page.goto(base+'/review.html#'+hash);await only(key);
            }
            await page.goto(base+'/review.html#unknown-section');await only('account');assert.equal(new URL(page.url()).hash,'#account');
        });
        await check('tabs: admin defaults, deep links and keyboard follow RTL',async()=>{
            await page.goto(base+'/admin.html');await only('overview');
            await page.locator('[data-tab-target="overview"]').focus();await page.keyboard.press('ArrowLeft');await only('users');
            assert.equal(await page.locator('[data-tab-target="users"]').evaluate(el=>el===document.activeElement),true);
            await page.keyboard.press('ArrowRight');await only('overview');
            await page.keyboard.press('End');await only('activity');await page.keyboard.press('Home');await only('overview');
            await page.keyboard.press('Tab');assert.equal(await page.evaluate(()=>document.activeElement.id),'overview');
            for(const [hash,key] of [['overview','overview'],['users','users'],['contributions','contributions'],['quality','quality'],['activity','activity'],['audit','activity']]){
                await page.goto(base+'/admin.html#'+hash);await only(key);
            }
            await page.goto(base+'/admin.html#%invalid');await only('overview');
        });
        await check('tabs: admin filters persist and navigation has no mutation requests',async()=>{
            const mutations=[];page.on('request',request=>{if(['POST','PATCH','PUT','DELETE'].includes(request.method()))mutations.push(request.method());});
            await page.evaluate(()=>globalThis.tabPageMarker='admin-stays-loaded');
            await openSection(page,'users');await page.locator('#userQuery').fill('حقل محفوظ');
            await openSection(page,'quality');await openSection(page,'activity');await page.goBack();await only('quality');await page.goBack();await only('users');
            assert.equal(await page.locator('#userQuery').inputValue(),'حقل محفوظ');assert.equal(await page.evaluate(()=>globalThis.tabPageMarker),'admin-stays-loaded');assert.deepEqual(mutations,[]);
        });
        await check('tabs: a registered visitor cannot activate privileged hash targets',async()=>{
            const email='tabs-visitor-'+runId+'@example.test';
            await api('/api/v1/auth/register','POST',{email,displayName:'مساهم اختبار التبويبات',password});
            const visitor=await newPage();try{
                await visitor.goto(base+'/review.html#permissions');await visitor.locator('#loginForm').waitFor();
                await visitor.locator('#loginEmail').fill(email);await visitor.locator('#loginPassword').fill(password);await visitor.locator('#loginSubmit').click();
                await visitor.locator('.account-name').waitFor();
                assert.equal(await visitor.locator('[data-tab-panel="account"]').isVisible(),true);
                assert.equal(await visitor.locator('[data-tab-panel]:visible').count(),1);
                assert.equal(await visitor.locator('[data-tab-target="permissions"]').isVisible(),false);
                assert.equal(await visitor.locator('[data-tab-target="review-queue"]').isVisible(),false);
                assert.ok((await visitor.locator('#accessNotice').textContent()).includes('للمسؤول فقط'));
                await visitor.goto(base+'/review.html#review-queue');await visitor.locator('.account-name').waitFor();
                assert.equal(await visitor.locator('#reviewSection').isVisible(),false);assert.equal(await visitor.locator('#accountSection').isVisible(),true);
            }finally{await visitor.context().close();}
        });
        await check('tabs: mobile, desktop, accessibility and reduced motion',async()=>{
            for(const [path,key,name]of [['/admin.html#users','users','tabs-admin-users'],['/review.html#permissions','permissions','tabs-account-permissions'],['/review.html#edit-request','edit-request','tabs-account-edit']]){
                await audit(page,path,name,()=>page.locator(`[data-tab-panel="${key}"]`).waitFor({state:'visible'}));
            }
            await page.emulateMedia({reducedMotion:'reduce'});await openSection(page,'account');
            assert.equal(await page.locator('[data-tab-panel="account"]').evaluate(el=>getComputedStyle(el).animationName),'none');
            await page.setViewportSize({width:1440,height:900});await page.screenshot({path:join(results,'tabs-account-overview.png'),fullPage:true});
            await page.emulateMedia({reducedMotion:'no-preference'});
        });
    }finally{await page.context().close();}
}
