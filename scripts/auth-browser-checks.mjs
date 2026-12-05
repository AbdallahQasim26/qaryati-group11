// Authentication UX checks run only inside browser-smoke's owned disposable cluster.
import assert from 'node:assert/strict';
import {existsSync,mkdirSync,writeFileSync} from 'node:fs';
import {join} from 'node:path';
import {setTimeout as pause} from 'node:timers/promises';
import {openSection} from './tab-browser-checks.mjs';

const expectedFailures={
    'auth: incorrect credentials are safe and recoverable':[['/api/v1/auth/login',401]],
    'auth: duplicate registration is confirmed by the server':[['/api/v1/auth/register',409]],
    'auth: server validation and server failures stay safe':[['/api/v1/auth/register',400],['/api/v1/auth/login',500]],
    'auth: session loading and failure have an honest retry':[['/api/v1/auth/session',500]],
    'auth: expired session and unauthorized action are handled':[['/api/v1/edit-requests/pending',403],['/api/v1/edit-requests/mine',401]],
    'auth: logout failure preserves the real session':[['/api/v1/auth/logout',500]],
    'auth: all four actual server roles produce appropriate account actions':[['/api/v1/edit-requests/mine',401]],
    'auth: untrusted cached roles never flash during a failed session check':[['/api/v1/auth/session',500]],
};
export const expectedAuthResponse=(phase,path,status)=>(expectedFailures[phase]||[]).some(([wanted,code])=>wanted===path&&code===status);

export async function authChecks({base,api,newPage,check,until,results,workspace,password,adminEmail,runId}) {
    const directory=join(results,'auth');mkdirSync(directory,{recursive:true});
    const axePath=join(workspace,'target/browser-qa/node_modules/axe-core/axe.min.js');
    const report={scope:'Real backend in browser-smoke owned disposable PostgreSQL only',widths:[360,390,768,1024,1440],checks:[],screenshots:[],axeInstalled:existsSync(axePath),axe:[]};
    const pages=[];
    async function page() { const value=await newPage();pages.push(value);return value; }
    async function record(name,action) {
        await check('auth: '+name,async()=>{
            try { await action();report.checks.push({name,status:'PASS'}); }
            catch(error) { report.checks.push({name,status:'FAIL'});throw error; }
            finally { writeFileSync(join(directory,'results.json'),JSON.stringify(report,null,2)); }
        });
    }
    async function shot(view,name) {
        // Never screenshot a visible password. Visibility-toggle tests use a
        // separate synthetic value and clear it before any artifact is written.
        assert.equal(await view.locator('input[name=password][type=text]:visible').count(),0,'A screenshot must not expose a password');
        await view.evaluate(()=>document.fonts.ready);
        await view.screenshot({path:join(directory,name+'.png'),fullPage:true});report.screenshots.push(name+'.png');
    }
    async function axe(view,label) {
        if(!existsSync(axePath)) return;
        await view.addScriptTag({path:axePath});
        const violations=await view.evaluate(async()=>{
            const found=await globalThis.axe.run(document,{runOnly:['wcag2a','wcag2aa','wcag21a','wcag21aa','wcag22aa','best-practice']});
            return found.violations.map(item=>({id:item.id,impact:item.impact,targets:item.nodes.map(node=>node.target)}));
        });
        report.axe.push({label,violations});assert.deepEqual(violations,[],'Accessibility violations in '+label);
    }
    const overflow=view=>view.evaluate(()=>document.documentElement.scrollWidth>innerWidth);
    const feedback=view=>view.locator('#authFeedback');
    async function open(view,mode='login') {
        await view.goto(base+'/review.html?mode='+mode+'#accountSection');
        await view.locator(mode==='register'?'#registerForm':'#loginForm').waitFor({state:'visible'});
        await until(()=>view.locator((mode==='register'?'#registerForm':'#loginForm')+' button[type=submit]').isEnabled(),'Verified anonymous form enabled');
    }
    async function fillLogin(view,email,secret=password) {
        await view.locator('#loginEmail').fill(email);await view.locator('#loginPassword').fill(secret);
    }
    async function login(view,email) {
        await open(view);await fillLogin(view,email);
        const response=view.waitForResponse(r=>r.url().endsWith('/api/v1/auth/login')&&r.request().method()==='POST');
        await view.locator('#loginForm button[type=submit]').click();assert.equal((await response).status(),200);
        await view.locator('#authAccount').waitFor({state:'visible'});
    }
    const email='auth-journey-'+runId+'@example.test';let visitor;
    const view=await page();
    try {
        await record('single panels are responsive and accessible at all five widths',async()=>{
            for(const width of report.widths) {
                await view.setViewportSize({width,height:width>=1024?1000:900});
                for(const mode of ['login','register']) {
                    await open(view,mode);
                    assert.equal(await view.locator('#loginForm:visible,#registerForm:visible').count(),1,'One active authentication form');
                    assert.equal(await view.locator('h1').count(),1,'One page heading');
                    assert.equal(await overflow(view),false,'Horizontal overflow at '+width);
                    for(const input of await view.locator((mode==='login'?'#loginForm':'#registerForm')+' input').all()) {
                        const id=await input.getAttribute('id');assert.ok(id);
                        assert.equal(await view.locator('label[for="'+id+'"]').count(),1,'Associated visible field label');
                        assert.ok((await input.boundingBox()).height>=40,'Comfortable field target');
                    }
                    await shot(view,mode+'-'+width);await axe(view,mode+' @'+width);
                }
            }
            assert.equal(await view.locator('#registerForm [name=role]').count(),0,'No registration role selector');
            assert.ok(['username','email'].includes(await view.locator('#loginEmail').getAttribute('autocomplete')));
            assert.equal(await view.locator('#loginPassword').getAttribute('autocomplete'),'current-password');
            assert.equal(await view.locator('#registerPassword').getAttribute('autocomplete'),'new-password');
        });
        await record('keyboard mode switching focus and visibility controls work',async()=>{
            await open(view);await view.locator('#authModeRegister').focus();await view.keyboard.press('Enter');
            await view.locator('#registerForm').waitFor({state:'visible'});assert.equal(await view.locator('#loginForm').isVisible(),false);
            await view.locator('#authModeLogin').focus();await view.keyboard.press('Enter');await view.locator('#loginForm').waitFor({state:'visible'});
            for(let count=0;count<10&&await view.evaluate(()=>document.activeElement.id)!=='loginEmail';count++) await view.keyboard.press('Tab');
            assert.equal(await view.evaluate(()=>document.activeElement.id),'loginEmail');
            const focus=await view.locator('#loginEmail').evaluate(node=>{const style=getComputedStyle(node);return {outline:style.outlineStyle,shadow:style.boxShadow};});
            assert.ok(focus.outline!=='none'||focus.shadow!=='none','Visible keyboard focus');
            const toggle=view.locator('[data-password-toggle="loginPassword"]');
            await view.locator('#loginPassword').fill('Synthetic visibility fixture');
            await toggle.focus();await view.keyboard.press('Enter');
            assert.equal(await view.locator('#loginPassword').getAttribute('type'),'text');assert.equal(await toggle.getAttribute('aria-pressed'),'true');
            await view.keyboard.press('Enter');assert.equal(await view.locator('#loginPassword').getAttribute('type'),'password');
            assert.equal(await toggle.getAttribute('aria-pressed'),'false');await view.locator('#loginPassword').fill('');
            await view.emulateMedia({reducedMotion:'reduce'});assert.ok(await view.evaluate(()=>matchMedia('(prefers-reduced-motion: reduce)').matches));
            assert.equal(await view.locator('.auth-loading-mark').evaluate(node=>getComputedStyle(node).animationName),'none');
            await view.emulateMedia({reducedMotion:'no-preference'});
        });
        await record('required email and password policy errors are associated and focused',async()=>{
            await open(view);await view.locator('#loginForm button[type=submit]').click();
            await until(()=>view.locator('#loginEmail[aria-invalid=true]').isVisible(),'Missing email validation');
            assert.equal(await view.evaluate(()=>document.activeElement.id),'loginEmail');
            assert.ok((await view.locator('#loginEmail').getAttribute('aria-describedby')).includes('loginEmailError'));
            await view.locator('#loginEmail').fill('invalid-email');await view.locator('#loginPassword').fill('fixture');await view.locator('#loginForm button[type=submit]').click();
            assert.equal(await view.locator('#loginEmail').getAttribute('aria-invalid'),'true');
            await shot(view,'validation-desktop');await axe(view,'Login validation errors');
            await open(view,'register');await view.locator('#registerName').fill('مستخدم اختبار');await view.locator('#registerEmail').fill(email);
            for(const weak of ['short','ا'.repeat(37)]) {
                await view.locator('#registerPassword').fill(weak);await view.locator('#registerForm button[type=submit]').click();
                await until(()=>view.locator('#registerPassword[aria-invalid=true]').isVisible(),'Registration password policy');
                assert.equal(await view.evaluate(()=>document.activeElement.id),'registerPassword');
            }
            await view.locator('#registerPassword').fill(password);assert.notEqual(await view.locator('#registerPassword').getAttribute('aria-invalid'),'true');
            await view.setViewportSize({width:390,height:844});await view.locator('#registerEmail').fill('invalid-email');await view.locator('#registerForm button[type=submit]').click();
            await shot(view,'validation-mobile390');await view.setViewportSize({width:1440,height:1000});
        });
        await record('registration uses the real server and defaults to visitor',async()=>{
            await open(view,'register');await view.locator('#registerName').fill('زائر التجربة الآلية');await view.locator('#registerEmail').fill(email);await view.locator('#registerPassword').fill(password);
            const created=view.waitForResponse(r=>r.url().endsWith('/api/v1/auth/register')&&r.request().method()==='POST');
            await view.locator('#registerForm button[type=submit]').click();const response=await created;assert.equal(response.status(),201);visitor=await response.json();assert.equal(visitor.role,'VISITOR');
            const keys=Object.keys(response.request().postDataJSON()).sort();assert.deepEqual(keys,['displayName','email','password']);
            await view.locator('#loginForm').waitFor({state:'visible'});assert.equal(await view.locator('#loginEmail').inputValue(),email);
            assert.equal((await view.context().cookies()).some(cookie=>cookie.name==='qaryati_session'),false,'Registration does not claim automatic login');
            await shot(view,'registration-success-desktop');
        });
        await record('pending registration sends one request and blocks mode changes',async()=>{
            await open(view,'register');await view.locator('#registerName').fill('زائر اختبار الطلب المعلق');
            await view.locator('#registerEmail').fill('auth-pending-'+runId+'@example.test');await view.locator('#registerPassword').fill(password);
            const pattern='**/api/v1/auth/register';let release,requests=0;const gate=new Promise(resolve=>{release=resolve;});
            await view.route(pattern,async route=>{requests++;await gate;await route.continue();});
            const pending=view.waitForRequest(pattern);await view.locator('#registerForm button[type=submit]').click();await pending;
            assert.equal(await view.locator('#registerForm').getAttribute('aria-busy'),'true');assert.ok(await view.locator('#authModeLogin').isDisabled());
            await view.locator('#registerForm').evaluate(form=>{form.requestSubmit();form.requestSubmit();});await pause(150);assert.equal(requests,1);
            assert.equal(await view.locator('.account-box a[aria-disabled=true]').count(),2,'Header links share mutation lock');
            release();await view.locator('#loginForm').waitFor({state:'visible'});await view.unroute(pattern);
            assert.equal((await view.context().cookies()).some(cookie=>cookie.name==='qaryati_session'),false);
        });
        await record('duplicate registration is confirmed by the server',async()=>{
            await open(view,'register');await view.locator('#registerName').fill('اسم اختبار آخر');await view.locator('#registerEmail').fill(email);await view.locator('#registerPassword').fill(password);
            const failed=view.waitForResponse(r=>r.url().endsWith('/api/v1/auth/register')&&r.request().method()==='POST');await view.locator('#registerForm button[type=submit]').click();assert.equal((await failed).status(),409);
            await until(async()=>Boolean((await feedback(view).textContent()).trim()),'Duplicate registration feedback');
            assert.equal(await view.locator('#registerEmail').inputValue(),email);assert.equal(await view.locator('#authAccount').isVisible(),false);
            assert.doesNotMatch(await feedback(view).textContent(),/Exception|SQL|stack|Email already registered/);
        });
        await record('incorrect credentials are safe and recoverable',async()=>{
            await open(view);await fillLogin(view,email,'Incorrect synthetic password');
            const failed=view.waitForResponse(r=>r.url().endsWith('/api/v1/auth/login')&&r.request().method()==='POST');await view.locator('#loginForm button[type=submit]').click();assert.equal((await failed).status(),401);
            await until(async()=>(await feedback(view).textContent()).includes('تعذر تسجيل الدخول'),'Credential feedback');
            assert.equal(await view.locator('#loginEmail').inputValue(),email);assert.equal(await view.locator('#authAccount').isVisible(),false);
            assert.doesNotMatch(await feedback(view).textContent(),/Exception|SQL|Invalid email or password/);
        });
        await record('server validation and server failures stay safe',async()=>{
            await open(view,'register');const registration='**/api/v1/auth/register';
            await view.route(registration,route=>route.fulfill({status:400,json:{message:'password: synthetic backend rejection'}}));
            await view.locator('#registerName').fill('مستخدم اختبار');await view.locator('#registerEmail').fill(email);await view.locator('#registerPassword').fill(password);await view.locator('#registerForm button[type=submit]').click();
            await until(async()=>Boolean((await feedback(view).textContent()).trim()),'Backend validation feedback');await view.unroute(registration);
            await open(view);const loginRoute='**/api/v1/auth/login';await view.route(loginRoute,route=>route.fulfill({status:500,json:{message:'org.postgresql.SecretException: do not show'}}));
            await fillLogin(view,email);await view.locator('#loginForm button[type=submit]').click();
            await until(async()=>Boolean((await feedback(view).textContent()).trim()),'Server failure feedback');
            assert.doesNotMatch(await feedback(view).textContent(),/postgresql|SecretException|do not show/);assert.equal(await view.locator('#loginEmail').inputValue(),email);
            await view.unroute(loginRoute);
        });
        await record('network failures preserve entered values and allow retry',async()=>{
            await open(view);const pattern='**/api/v1/auth/login';await view.route(pattern,route=>route.abort());await fillLogin(view,email);await view.locator('#loginForm button[type=submit]').click();
            await until(async()=>(await feedback(view).textContent()).includes('الاتصال'),'Network failure feedback');assert.equal(await view.locator('#loginEmail').inputValue(),email);
            assert.ok(await view.locator('#loginForm button[type=submit]').isEnabled());await view.unroute(pattern);
        });
        await record('pending login sends one request and announces loading',async()=>{
            await open(view);await fillLogin(view,email);const pattern='**/api/v1/auth/login';let release,requests=0;
            const gate=new Promise(resolve=>{release=resolve;});await view.route(pattern,async route=>{requests++;await gate;await route.continue();});
            const pending=view.waitForRequest(pattern);await view.locator('#loginForm button[type=submit]').click();await pending;
            assert.ok(await view.locator('#loginForm button[type=submit]').isDisabled());
            await view.locator('#loginForm').evaluate(form=>{form.requestSubmit();form.requestSubmit();});await pause(150);assert.equal(requests,1,'Only one login request while pending');
            assert.equal(await view.locator('#loginForm').getAttribute('aria-busy'),'true');
            assert.ok((await view.locator('#loginForm button[type=submit]').textContent()).includes('جارٍ'),'Accessible loading label');
            release();await view.locator('#authAccount').waitFor({state:'visible'});await view.unroute(pattern);
            await shot(view,'account-desktop');await shot(view,'authentication-success-desktop');await axe(view,'Authenticated visitor account');
        });
        await record('cookie persistence navigation and account data remain server confirmed',async()=>{
            const cookie=(await view.context().cookies()).find(value=>value.name==='qaryati_session');assert.ok(cookie);assert.equal(cookie.httpOnly,true);assert.equal(cookie.sameSite,'Strict');assert.equal(cookie.path,'/api');
            assert.equal(await view.evaluate(()=>document.cookie.includes('qaryati_session')),false);
            const storage=await view.evaluate(()=>JSON.stringify({...localStorage,...sessionStorage}));assert.ok(!storage.includes(cookie.value));assert.ok(!view.url().includes(cookie.value));
            assert.ok((await view.locator('#authAccount').textContent()).includes('زائر التجربة الآلية'));
            await view.reload();await view.locator('#authAccount').waitFor({state:'visible'});
            await view.goto(base+'/villages.html');await view.locator('.account-name').waitFor();await view.locator('.account-name').click();
            await view.locator('.account-menu-link[href="/identity.html?tab=identity"]').click();
            await view.locator('#communityPanel input[name=displayName]').waitFor({state:'visible'});
            assert.equal(await view.locator('#communityPanel input[name=displayName]').inputValue(),'زائر التجربة الآلية');
            await view.goto(base+'/review.html#accountSection');await view.locator('#authAccount').waitFor({state:'visible'});
            assert.equal(await view.locator('#loginForm').isVisible(),false);assert.equal(await view.locator('#registerForm').isVisible(),false);
            await view.setViewportSize({width:390,height:844});assert.equal(await overflow(view),false);await shot(view,'account-mobile390');await view.setViewportSize({width:1440,height:1000});
        });
        await record('logout failure preserves the real session',async()=>{
            const pattern='**/api/v1/auth/logout';await view.route(pattern,route=>route.fulfill({status:500,json:{message:'Internal synthetic error'}}));await view.locator('#logout').click();
            await until(async()=>Boolean((await feedback(view).textContent()).trim()),'Logout failure feedback');assert.equal(await view.locator('#authAccount').isVisible(),true);
            assert.ok((await view.context().cookies()).some(cookie=>cookie.name==='qaryati_session'));await view.unroute(pattern);
        });
        await record('real logout updates the account header and subsequent reads',async()=>{
            const finished=view.waitForResponse(r=>r.url().endsWith('/api/v1/auth/logout')&&r.request().method()==='POST');await view.locator('#logout').click();assert.equal((await finished).status(),204);
            await view.locator('#loginForm').waitFor({state:'visible'});assert.equal(await view.locator('#authAccount').isVisible(),false);
            assert.equal((await view.context().cookies()).some(cookie=>cookie.name==='qaryati_session'),false);
            await view.reload();await view.locator('#loginForm').waitFor({state:'visible'});assert.equal(await view.locator('.account-box .account-name').count(),0);
        });
        await record('session loading and failure have an honest retry',async()=>{
            const slow=await page(),pattern='**/api/v1/auth/session';let release;const gate=new Promise(resolve=>{release=resolve;});
            await slow.route(pattern,async route=>{await gate;await route.continue();});await slow.goto(base+'/review.html',{waitUntil:'domcontentloaded'});await pause(150);
            assert.equal(await slow.locator('#authAccount').isVisible(),false);assert.equal(await slow.locator('#authGuest').isVisible(),false,'Forms inaccessible until session confirmed');
            release();await slow.locator('#loginForm').waitFor({state:'visible'});
            await until(()=>slow.locator('#loginForm button[type=submit]').isEnabled(),'Session loading resolved');await slow.unroute(pattern);
            await slow.route(pattern,route=>route.fulfill({status:500,json:{message:'Synthetic session failure'}}));await slow.reload();
            await until(()=>slow.locator('#authRetry').isVisible(),'Session failure retry visible');
            assert.ok((await slow.locator('#authLoadingText').textContent()).includes('تعذر'));
            assert.equal(await slow.locator('#authAccount').isVisible(),false);
            assert.ok(await slow.locator('#headerSessionRetry').isVisible());
            await slow.unroute(pattern);await slow.locator('#authRetry').click();
            await slow.locator('#loginForm').waitFor({state:'visible'});
            await until(()=>slow.locator('#loginForm button[type=submit]').isEnabled(),'Session retry resolves');
        });
        await record('untrusted cached roles never flash during a failed session check',async()=>{
            const forged=await page(),pattern='**/api/v1/auth/session';
            await forged.addInitScript(()=>{
                sessionStorage.setItem('qaryati.account',JSON.stringify({id:999999,displayName:'Untrusted fixture',email:'untrusted@example.invalid',role:'ADMIN'}));
                globalThis.authPrivilegeFlashes=[];
                new MutationObserver(()=>{
                    if(document.querySelector('#siteNav a[href="/admin.html"],#siteNav a[href$="#adminSection"],#siteNav a[href$="#reviewSection"],.account-name')) globalThis.authPrivilegeFlashes.push(true);
                }).observe(document,{subtree:true,childList:true});
            });
            let release;const gate=new Promise(resolve=>{release=resolve;});await forged.route(pattern,async route=>{await gate;await route.fulfill({status:500,json:{message:'Synthetic failure'}});});
            await forged.goto(base+'/review.html',{waitUntil:'domcontentloaded'});await pause(100);assert.equal(await forged.locator('#authAccount').isVisible(),false);
            assert.equal(await forged.locator('#siteNav a[href="/admin.html"],#siteNav a[href$="#adminSection"]').count(),0);release();await forged.locator('#headerSessionRetry').waitFor({state:'visible'});
            assert.deepEqual(await forged.evaluate(()=>globalThis.authPrivilegeFlashes),[]);assert.equal(await forged.evaluate(()=>sessionStorage.getItem('qaryati.account')),null);
            await forged.unroute(pattern);await forged.locator('#headerSessionRetry').click();await forged.locator('#loginForm').waitFor({state:'visible'});
        });
        await record('a delayed session response cannot replace a newer mocked login event',async()=>{
            const race=await page(),pattern='**/api/v1/auth/session';let release;const gate=new Promise(resolve=>{release=resolve;});
            await race.route(pattern,async route=>{await gate;try {await route.fulfill({json:{authenticated:false,user:null}});}catch{/* A newer event aborts this stale fetch. */}});
            const pending=race.waitForRequest(pattern);await race.goto(base+'/about.html',{waitUntil:'domcontentloaded'});await pending;
            // This focused state-machine race uses a synthetic login event; actual
            // server authentication/authorization are tested separately above.
            await race.route('**/api/v1/community/unread',route=>route.fulfill({json:{messages:0,notifications:0}}));
            await race.route('**/api/v1/community/identity',route=>route.fulfill({json:{preferred_language:null}}));
            await race.evaluate(()=>Qaryati.auth.set({id:999999,displayName:'Synthetic race event',email:'synthetic-race@example.invalid',role:'VISITOR'},{reason:'login'}));
            release();await pause(200);assert.equal(await race.evaluate(()=>Qaryati.auth.snapshot().user?.id),999999);
            await race.unroute(pattern);
        });
        await record('expired session and unauthorized action are handled',async()=>{
            await login(view,email);
            const denied=await view.evaluate(async()=> (await fetch('/api/v1/edit-requests/pending')).status);assert.equal(denied,403);
            assert.equal(await view.locator('#reviewSection').isVisible(),false);assert.equal(await view.locator('#adminSection').isVisible(),false);
            await openSection(view,'my-requests');await view.context().clearCookies();await view.locator('#reloadMine').click();await view.locator('#loginForm').waitFor({state:'visible'});
            assert.equal(await view.locator('#mineSection').isVisible(),false);assert.equal(await view.locator('#authAccount').isVisible(),false);
            assert.ok(((await view.locator('#message').textContent())+(await feedback(view).textContent())).includes('الجلسة'));
        });
        await record('all four actual server roles produce appropriate account actions',async()=>{
            const admin=await api('/api/v1/auth/login','POST',{email:adminEmail,password});
            const fixtures=[{role:'VISITOR',email}, {role:'ADMIN',email:adminEmail}];
            for(const role of ['EDITOR','VERIFIER']) {
                const value='auth-role-'+role.toLowerCase()+'-'+runId+'@example.test';
                const user=await api('/api/v1/auth/register','POST',{email:value,displayName:'اختبار صلاحية '+role,password});
                await api('/api/v1/admin/users/'+user.id+'/role','PATCH',{role},admin.accessToken);fixtures.push({role,email:value});
            }
            for(const fixture of fixtures) {
                const account=await page();await login(account,fixture.email);
                const session=await account.evaluate(async()=> (await (await fetch('/api/v1/auth/session')).json()).user);assert.equal(session.role,fixture.role);
                assert.equal(await account.locator('[data-tab-panel]:visible').count(),1);
                assert.equal(await account.locator('[data-tab-target="edit-request"]').isVisible(),true);
                assert.equal(await account.locator('[data-tab-target="review-queue"]').isVisible(),['VERIFIER','ADMIN'].includes(fixture.role));
                assert.equal(await account.locator('[data-tab-target="permissions"]').isVisible(),fixture.role==='ADMIN');
                assert.equal(await account.locator('#accountTabs [data-tab-target="edit-request"]:visible').count(),1);
                assert.equal(await account.locator('#accountSidebar a[href="/admin.html"]').count(),fixture.role==='ADMIN'?1:0);
                await shot(account,'account-role-'+fixture.role.toLowerCase());await axe(account,'Account role '+fixture.role);
                if(fixture.role==='EDITOR') {
                    await account.goto(base+'/review.html#editorSection');await account.locator('#editorSection').waitFor({state:'visible'});await openSection(account,'my-requests');
                    await account.context().clearCookies();await account.locator('#reloadMine').click();
                    await account.locator('#loginForm').waitFor({state:'visible'});
                    assert.equal(await account.evaluate(()=>document.activeElement.id),'authFeedback','Expiry announcement keeps focus on a protected deep link');
                    assert.ok((await account.locator('#accessNotice').textContent()).includes('سجل الدخول'));
                }
            }
        });
        await record('header deep links select login and registration without duplicate account actions',async()=>{
            const anonymous=await page();await anonymous.goto(base);await anonymous.locator('.account-box').getByRole('link',{name:'إنشاء حساب',exact:true}).click();await anonymous.locator('#registerForm').waitFor({state:'visible'});
            await anonymous.locator('.account-box').getByRole('link',{name:'تسجيل الدخول',exact:true}).click();await anonymous.locator('#loginForm').waitFor({state:'visible'});
            assert.equal(await anonymous.locator('#siteNav a[href$="#accountSection"]').count(),0);
            for(const hash of ['registerForm','loginForm','editorSection']) {
                await anonymous.goto(base+'/review.html#'+hash);await anonymous.locator(hash==='registerForm'?'#registerForm':'#loginForm').waitFor({state:'visible'});
                assert.equal(await anonymous.locator('#loginForm:visible,#registerForm:visible').count(),1);
            }
        });
        report.status='PASS';
    } finally {
        writeFileSync(join(directory,'results.json'),JSON.stringify(report,null,2));
        for(const value of pages) await value.context().close();
    }
}
