import assert from 'node:assert/strict';
import {join} from 'node:path';
import {openSection} from './tab-browser-checks.mjs';
import {wizardMode,wizardCategory,wizardVillage,wizardNext,wizardSubmit,wizardRestart} from './contribution-wizard-controls.mjs';

/** Real forms, cookies, CSRF, PostgreSQL and reviewer actions; no request-body overrides. */
export async function communityChecks({base,api,newPage,check,until,results,password,adminEmail,runId}) {
    const member=await api('/api/v1/auth/register','POST',{email:'community-'+runId+'@example.test',displayName:'مساهم اختبار مجتمعي',password});
    const verifier=await api('/api/v1/auth/register','POST',{email:'community-reviewer-'+runId+'@example.test',displayName:'مدقق اختبار مجتمعي',password});
    const admin=await api('/api/v1/auth/login','POST',{email:adminEmail,password});
    await api('/api/v1/admin/users/'+verifier.id+'/role','PATCH',{role:'VERIFIER'},admin.accessToken);
    const memberPage=await newPage(),reviewerPage=await newPage();
    const village=await api('/api/v1/villages/1');
    async function login(page,email){await page.goto(base+'/review.html');await page.locator('#loginForm [name=email]').fill(email);await page.locator('#loginForm [name=password]').fill(password);await page.locator('#loginForm button[type=submit]').click();await openSection(page,'edit-request');}
    async function citation(page,mode='URL') {
        await page.locator(`[name=wizardEvidenceMode][value="${mode}"]`).check();
        if(mode!=='EXISTING')await page.locator('#submission-evidence-title').fill('Synthetic community source '+runId);
        if(mode==='PRINT'){await page.locator('#submission-evidence-publisher').fill('Synthetic fixture publisher');await page.locator('#submission-evidence-publishedYear').fill('2000');}
        if(mode==='URL')await page.locator('#submission-evidence-url').fill('https://example.test/community/'+runId);
        await page.locator('#submission-evidence-note').fill('Synthetic fixture, page 3: claim and exact locality assessed independently.');
    }
    async function review(id,decision='APPROVED'){
        await openSection(reviewerPage,'review-queue');
        await reviewerPage.locator('#reloadPending').click();
        const item=reviewerPage.locator('#pendingList .item').filter({hasText:'#'+id+' —'});
        await item.getByRole('button',{name:'عرض التفاصيل والمقارنة'}).click();await item.locator('table').waitFor();
        assert.ok((await item.textContent()).includes('Synthetic fixture, page 3'));
        await item.locator('#review-comment-'+id).fill('Synthetic independent source and locality verification');
        const saved=reviewerPage.waitForResponse(r=>r.url().endsWith('/edit-requests/'+id+'/review'));
        await item.getByRole('button',{name:decision==='APPROVED'?'موافقة ونشر':'رفض مع السبب'}).click();await reviewerPage.locator('.confirm-accept').click();assert.equal((await saved).status(),200);
    }
    try {
        await check('community account can submit with evidence but has no review or admin controls',async()=>{
            await login(memberPage,'community-'+runId+'@example.test');await login(reviewerPage,'community-reviewer-'+runId+'@example.test');
            assert.equal(await memberPage.locator('#reviewSection').isVisible(),false);assert.equal(await memberPage.locator('#adminSection').isVisible(),false);
            assert.equal((await memberPage.evaluate(async()=>await(await fetch('/api/v1/auth/session')).json())).user.role,'VISITOR');
            await memberPage.setViewportSize({width:1440,height:900});
            await memberPage.locator('#editorSection').screenshot({path:join(results,'contribution-desktop.png')});
        });
        const facts=[
            ['POPULATION',{populationCount:'777',referenceYear:'2004',observationType:'CENSUS',notes:'Synthetic community observation'},'PRINT'],
            ['HISTORY',{eventYear:'1901',title:'Synthetic community event '+runId,description:'Synthetic community account'},'URL'],
            ['LANDMARK',{name:'Synthetic community landmark '+runId,landmarkCategory:'CULTURAL',description:'Synthetic community landmark account'},'URL'],
            ['ALTERNATIVE_NAME',{name:'Synthetic community alias '+runId,languageCode:'en',nameKind:'ALTERNATIVE'},'URL'],
            ['AGRICULTURE',{itemName:'Synthetic crop '+runId,description:'Synthetic agricultural evidence'},'URL'],
            ['FACILITY',{facilityName:'Synthetic clinic '+runId,facilityType:'HEALTH',description:'Synthetic facility evidence'},'URL']
        ];
        const collections = {
            HISTORY:['history','title'], LANDMARK:['landmarks','name'], ALTERNATIVE_NAME:['names','name'],
            AGRICULTURE:['agriculture','itemName'], FACILITY:['facilities','facilityName']
        };
        const publishedRecords = new Map();
        let populationId;
        for(const [category,fields,mode] of facts)await check('community '+category+' form reaches independent review and public profile',async()=>{
            await wizardRestart(memberPage);
            await wizardMode(memberPage,'ADD_FACT');
            await wizardVillage(memberPage,village,{keyboard:category==='POPULATION'});
            await wizardNext(memberPage,2);
            await wizardCategory(memberPage,category);
            for(const [key,value]of Object.entries(fields)){const input=memberPage.locator('#fact-'+key);if(await input.evaluate(node=>node.tagName==='SELECT'))await input.selectOption(value);else await input.fill(value);}
            await wizardNext(memberPage,3);
            await citation(memberPage,mode);
            assert.equal(await memberPage.locator('#submission-evidence-url').isVisible(), mode==='URL');
            assert.equal(await memberPage.locator('#submission-evidence-sourceId').isVisible(), false);
            await wizardNext(memberPage,4);
            if(category==='POPULATION'){
                await memberPage.setViewportSize({width:390,height:844});
                assert.ok(await memberPage.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
                await memberPage.screenshot({path:join(results,'community-population-mobile.png'),fullPage:true});
                await memberPage.setViewportSize({width:1280,height:900});
            }
            const id=await wizardSubmit(memberPage);const before=await api('/api/v1/villages/1/profile');
            if(category==='POPULATION')assert.ok(!before.population.some(row=>row.populationCount===777&&row.referenceYear===2004));
            await review(id);
            const after=await api('/api/v1/villages/1/profile');
            if(category==='POPULATION'){const row=after.population.find(row=>row.populationCount===777&&row.referenceYear===2004);assert.ok(row);populationId=row.id;assert.ok(row.sourceTitle.includes('Synthetic community source'));}
            else {
                const [collection, key] = collections[category];
                const published = after[collection].find(row=>row[key]===fields[key]);
                assert.ok(published);
                publishedRecords.set(category,published);
            }
        });
        await check('community correction loads exact published revision and existing-source evidence',async()=>{
            await wizardRestart(memberPage);
            await wizardMode(memberPage,'CORRECT');
            await wizardVillage(memberPage,village);
            await wizardNext(memberPage,2);
            await wizardCategory(memberPage,'POPULATION');
            await until(async()=>await memberPage.locator('#targetRecordId option[value="'+populationId+'"]').count()===1,'Correction record choices');
            await memberPage.locator('#targetRecordId').selectOption(String(populationId));
            await until(async()=>await memberPage.locator('#fact-populationCount').inputValue()==='777','Published fact loaded');
            await memberPage.locator('#wizardNext').click();
            assert.match(await memberPage.locator('#wizardError').textContent(), /غيّر قيمة/);
            await memberPage.locator('#fact-populationCount').fill('778');
            const published=await api('/api/v1/villages/1/facts/POPULATION/'+populationId);
            await wizardNext(memberPage,3);
            await citation(memberPage,'EXISTING');
            await memberPage.locator('#submission-sourceChoice').selectOption(String(published.sourceId));
            assert.equal(await memberPage.locator('#submission-evidence-sourceId').inputValue(),String(published.sourceId));
            await wizardNext(memberPage,4);
            assert.match(await memberPage.locator('#wizardSummary .contribution-summary-before').textContent(),/777/);
            assert.match(await memberPage.locator('#wizardSummary .contribution-summary-after').textContent(),/778/);
            await memberPage.getByRole('button',{name:'تعديل المعلومة'}).click();
            assert.equal(await memberPage.locator('#fact-populationCount').inputValue(),'778');
            await wizardNext(memberPage,3);
            assert.equal(await memberPage.locator('#submission-evidence-sourceId').inputValue(),String(published.sourceId));
            await wizardNext(memberPage,4);
            const id=await wizardSubmit(memberPage);await review(id);
            assert.equal((await api('/api/v1/villages/1/facts/POPULATION/'+populationId)).fact.populationCount,778);
        });
        for (const [category,published] of publishedRecords) await check('community correction of '+category+' preserves the published baseline',async()=>{
            const [,key] = collections[category];
            await wizardRestart(memberPage);
            await wizardMode(memberPage,'CORRECT');
            await wizardVillage(memberPage,village);
            await wizardNext(memberPage,2);
            await wizardCategory(memberPage,category);
            await memberPage.locator('#targetRecordId').selectOption(String(published.id));
            await memberPage.locator(`#wizardFieldPicker input[value="${key}"]`).check();
            const field = memberPage.locator('#fact-'+key);
            await field.waitFor();
            assert.equal(await field.inputValue(),published[key]);
            const corrected = published[key] + ' revised';
            await field.fill(corrected);
            await wizardNext(memberPage,3);
            await citation(memberPage);
            await wizardNext(memberPage,4);
            assert.equal(await memberPage.locator('#wizardSummary .contribution-summary-row').count(),1);
            const id=await wizardSubmit(memberPage);await review(id);
            assert.equal((await api('/api/v1/villages/1/facts/'+category+'/'+published.id)).fact[key],corrected);
        });
        await check('wizard handles lost connection and duplicate contribution',async()=>{
            async function prepare() {
                await wizardRestart(memberPage);
                await wizardMode(memberPage,'ADD_FACT');
                await wizardVillage(memberPage,village);
                await wizardNext(memberPage,2);
                await wizardCategory(memberPage,'ALTERNATIVE_NAME');
                await memberPage.locator('#fact-name').fill('Duplicate test alias '+runId);
                await memberPage.locator('#fact-languageCode').selectOption('en');
                await wizardNext(memberPage,3);
                await citation(memberPage);
                await wizardNext(memberPage,4);
            }
            await prepare();
            const path = '**/api/v1/edit-requests';
            let count = 0;
            let release;
            const gate = new Promise(resolve => { release = resolve; });
            await memberPage.route(path, async route => {
                if (route.request().method() !== 'POST') return route.continue();
                count++;
                await gate;
                await route.abort();
            });
            try {
                await memberPage.locator('#wizardSubmit').click();
                await until(() => memberPage.locator('#wizardSubmit').isDisabled(),'Submission pending state');
                await memberPage.locator('#editForm').evaluate(form => form.requestSubmit());
                await until(() => count === 1,'Only one submission reached the browser network');
            } finally { release(); }
            await until(async () => (await memberPage.locator('#wizardError').textContent()).includes('تعذر الاتصال'), 'Recoverable connection problem');
            assert.equal(count,1);
            assert.match(await memberPage.locator('#wizardSummary').textContent(),/Duplicate test alias/);
            await memberPage.unroute(path);
            await wizardSubmit(memberPage);
            await prepare();
            const conflict = memberPage.waitForResponse(response => response.url().endsWith('/api/v1/edit-requests') && response.status() === 409);
            await memberPage.locator('#wizardSubmit').click();
            await conflict;
            await until(async () => (await memberPage.locator('#wizardError').textContent()).includes('مطابقة قيد المراجعة'), 'Duplicate contribution conflict');
            assert.match(await memberPage.locator('#wizardSummary').textContent(),/Duplicate test alias/);
            await memberPage.getByRole('button',{name:'تعديل المصدر'}).click();
            assert.match(await memberPage.locator('#submission-evidence-note').inputValue(),/Synthetic fixture/);
            memberPage.once('dialog', dialog => dialog.accept());
            await memberPage.reload();
        });
        await check('identity comparison links to the candidates without selecting a homonym',async()=>{
            const published=await api('/api/v1/villages/1');
            await wizardRestart(memberPage);
            await wizardMode(memberPage,'CREATE');
            await wizardNext(memberPage,2);
            await memberPage.locator('#editForm [name=nameAr]').fill(published.nameAr);
            await memberPage.locator('#checkIdentity').click();await memberPage.locator('#identityCandidates a').waitFor();
            assert.equal(await memberPage.locator('#identityCandidates a[href="/village.html?id=1"]').count(),1);
            assert.equal(await memberPage.locator('#wizardModes input:checked').inputValue(),'CREATE');
        });
        await check('wizard submits a historical locality without inventing a current governorate',async()=>{
            const name = 'تجمع تاريخي اصطناعي ' + runId;
            await memberPage.locator('#identity-nameAr').fill(name);
            await memberPage.locator('.contribution-creation-extras summary').click();
            await memberPage.locator('#identity-historicalStatus').selectOption('DEPOPULATED');
            await memberPage.locator('#identity-historicalDistrict').fill('Synthetic historical district');
            await memberPage.locator('#identity-localityType').selectOption('VILLAGE');
            assert.equal(await memberPage.locator('#identity-governorate').evaluate(input => input.required),false);
            await wizardNext(memberPage,3);
            await citation(memberPage);
            await wizardNext(memberPage,4);
            const id = await wizardSubmit(memberPage);
            await review(id);
            const result = await api('/api/v1/villages/search?'+new URLSearchParams({name, match:'EXACT'}));
            assert.equal(result.villages[0].governorate,null);
            assert.equal(result.villages[0].historicalStatus,'DEPOPULATED');
        });
        await check('legacy uncited request receives all required evidence through reviewer form',async()=>{
            const created=await api('/api/v1/edit-requests','POST',{changeType:'CREATE',draft:{nameAr:'Synthetic legacy identity '+runId,governorate:'Synthetic'}},admin.accessToken);
            await reviewerPage.locator('#reloadPending').click();
            const item=reviewerPage.locator('#pendingList .item').filter({hasText:'#'+created.id+' —'});
            await item.getByRole('button',{name:'عرض التفاصيل والمقارنة'}).click();
            await item.locator('#review-'+created.id+'-evidence-title').fill('Synthetic legacy verification source');
            await item.locator('#review-'+created.id+'-evidence-url').fill('https://example.test/legacy/'+runId);
            await item.locator('#review-'+created.id+'-evidence-note').fill('Synthetic independent identity evidence, page 4');
            await item.locator('#review-comment-'+created.id).fill('Synthetic source and identity independently checked');
            const saved=reviewerPage.waitForResponse(r=>r.url().endsWith('/edit-requests/'+created.id+'/review'));
            await item.getByRole('button',{name:'موافقة ونشر'}).click();await reviewerPage.locator('.confirm-accept').click();
            const response=await saved;assert.equal(response.status(),200);const request=await response.json();
            assert.equal((await api('/api/v1/villages/'+request.villageId)).nameAr,'Synthetic legacy identity '+runId);
        });
    } finally {await memberPage.context().close();await reviewerPage.context().close();}
}
