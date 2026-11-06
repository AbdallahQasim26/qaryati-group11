import assert from 'node:assert/strict';
import {join} from 'node:path';
import {openSection} from './tab-browser-checks.mjs';

/** Real forms, cookies, CSRF, PostgreSQL and reviewer actions; no request-body overrides. */
export async function communityChecks({base,api,newPage,check,until,results,password,adminEmail,runId}) {
    const member=await api('/api/v1/auth/register','POST',{email:'community-'+runId+'@example.test',displayName:'مساهم اختبار مجتمعي',password});
    const verifier=await api('/api/v1/auth/register','POST',{email:'community-reviewer-'+runId+'@example.test',displayName:'مدقق اختبار مجتمعي',password});
    const admin=await api('/api/v1/auth/login','POST',{email:adminEmail,password});
    await api('/api/v1/admin/users/'+verifier.id+'/role','PATCH',{role:'VERIFIER'},admin.accessToken);
    const memberPage=await newPage(),reviewerPage=await newPage();
    async function login(page,email){await page.goto(base+'/review.html');await page.locator('#loginForm [name=email]').fill(email);await page.locator('#loginForm [name=password]').fill(password);await page.locator('#loginForm button[type=submit]').click();await openSection(page,'edit-request');}
    async function citation(page,mode='URL') {
        await page.locator('#submission-evidenceMode').selectOption(mode);
        if(mode!=='EXISTING')await page.locator('#submission-evidence-title').fill('Synthetic community source '+runId);
        if(mode==='PRINT'){await page.locator('#submission-evidence-publisher').fill('Synthetic fixture publisher');await page.locator('#submission-evidence-publishedYear').fill('2000');}
        if(mode==='URL')await page.locator('#submission-evidence-url').fill('https://example.test/community/'+runId);
        await page.locator('#submission-evidence-note').fill('Synthetic fixture, page 3: claim and exact locality assessed independently.');
    }
    async function submit(){const saved=memberPage.waitForResponse(r=>r.request().method()==='POST'&&r.url().endsWith('/api/v1/edit-requests'));await memberPage.locator('#editForm button[type=submit]').click();const response=await saved;assert.equal(response.status(),201);const result=await response.json();await until(async()=>!(await memberPage.locator('#editForm button[type=submit]').isDisabled()),'Community submission finished');return result.id;}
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
        });
        const facts=[
            ['POPULATION',{populationCount:'777',referenceYear:'2004',observationType:'CENSUS',notes:'Synthetic community observation'},'PRINT'],
            ['HISTORY',{eventYear:'1901',title:'Synthetic community event '+runId,description:'Synthetic community account'},'URL'],
            ['LANDMARK',{name:'Synthetic community landmark '+runId,landmarkCategory:'CULTURAL',description:'Synthetic community landmark account'},'URL'],
            ['ALTERNATIVE_NAME',{name:'Synthetic community alias '+runId,languageCode:'en',nameKind:'ALTERNATIVE'},'URL']
        ];
        let populationId;
        for(const [category,fields,mode] of facts)await check('community '+category+' form reaches independent review and public profile',async()=>{
            await memberPage.locator('#contributionCategory').selectOption(category);
            await memberPage.locator('#editForm [name=villageId]').selectOption('1');
            await until(async()=>!(await memberPage.locator('#loadVillage').isDisabled()),'Selected locality loaded');
            for(const [key,value]of Object.entries(fields)){const input=memberPage.locator('#fact-'+key);if(await input.evaluate(node=>node.tagName==='SELECT'))await input.selectOption(value);else await input.fill(value);}
            await citation(memberPage,mode);
            if(category==='POPULATION'){
                await memberPage.setViewportSize({width:390,height:844});
                assert.ok(await memberPage.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
                await memberPage.screenshot({path:join(results,'community-population-mobile.png'),fullPage:true});
                await memberPage.setViewportSize({width:1280,height:900});
            }
            const id=await submit();const before=await api('/api/v1/villages/1/profile');
            if(category==='POPULATION')assert.ok(!before.population.some(row=>row.populationCount===777&&row.referenceYear===2004));
            await review(id);
            const after=await api('/api/v1/villages/1/profile');
            if(category==='POPULATION'){const row=after.population.find(row=>row.populationCount===777&&row.referenceYear===2004);assert.ok(row);populationId=row.id;assert.ok(row.sourceTitle.includes('Synthetic community source'));}
            else if(category==='HISTORY')assert.ok(after.history.some(row=>row.title===fields.title));
            else if(category==='LANDMARK')assert.ok(after.landmarks.some(row=>row.name===fields.name));
            else assert.ok(after.names.some(row=>row.name===fields.name));
        });
        await check('community correction loads exact published revision and existing-source evidence',async()=>{
            await memberPage.locator('#contributionCategory').selectOption('POPULATION');
            await memberPage.locator('#editForm [name=changeType]').selectOption('CORRECT_FACT');
            await memberPage.locator('#editForm [name=villageId]').selectOption('1');
            await until(async()=>await memberPage.locator('#targetRecordId option[value="'+populationId+'"]').count()===1,'Correction record choices');
            await memberPage.locator('#targetRecordId').selectOption(String(populationId));
            await until(async()=>await memberPage.locator('#fact-populationCount').inputValue()==='777','Published fact loaded');
            await memberPage.locator('#fact-populationCount').fill('778');
            const published=await api('/api/v1/villages/1/facts/POPULATION/'+populationId);
            await citation(memberPage,'EXISTING');await memberPage.locator('#submission-evidence-sourceId').fill(String(published.sourceId));
            const id=await submit();await review(id);
            assert.equal((await api('/api/v1/villages/1/facts/POPULATION/'+populationId)).fact.populationCount,778);
        });
        await check('identity comparison uses published IDs and never auto-selects a homonym',async()=>{
            const published=await api('/api/v1/villages/1');
            await memberPage.locator('#editForm [name=nameAr]').fill(published.nameAr);
            await memberPage.locator('#checkIdentity').click();await memberPage.locator('#identityCandidates a').waitFor();
            assert.ok((await memberPage.locator('#identityCandidates').textContent()).includes('#1'));
            assert.equal(await memberPage.locator('#editForm [name=changeType]').inputValue(),'CREATE');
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
