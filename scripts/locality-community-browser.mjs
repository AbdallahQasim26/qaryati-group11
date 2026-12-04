import assert from 'node:assert/strict';
import {join} from 'node:path';

export async function localityCommunityChecks({base,newPage,check,register,login,api,results,adminEmail,password,runId}) {
    const page=await newPage();
    const list=page.locator('#communityPanel');
    const dialog=page.locator('#communityDialog');
    const village=(await api('/api/v1/villages/search?name=Battir')).villages[0];
    const url=base+'/community.html?village='+village.id;
    try {
        await check('community discovery and locality are bilingual and responsive',async()=>{
            await page.goto(base+'/community.html');
            await list.locator('.community-card').first().waitFor();
            assert.equal(await page.locator('#communityNav button').count(),0);
            await list.locator('[name=region]').selectOption('WEST_BANK');
            await page.waitForURL(url=>url.searchParams.get('region')==='WEST_BANK');
            await page.waitForFunction(()=>document.querySelector('#communityPanel').getAttribute('aria-busy')==='false');
            await list.locator('.community-card').first().waitFor();
            await page.locator('#community input, #communityPanel input[type=search]').first().fill('Battir');
            await list.locator('form button[type=submit]').click();
            await list.locator('a[href$="village='+village.id+'"]').click();
            await page.locator('#communityHeader h1').filter({hasText:village.nameAr}).waitFor();
            await page.locator('#communityNav button').nth(3).waitFor();
            assert.equal(await page.locator('#communityNav').getByText('المحادثات الخاصة').count(),0);
            assert.equal(await page.locator('#communityNav button').count(),4);
            await page.mouse.move(0,0);
            const heroAction=page.locator('#communityHeader a[href^="/village.html"]');
            assert.deepEqual(await heroAction.evaluate(a=>[getComputedStyle(a).color,getComputedStyle(a).backgroundColor]),
                ['rgb(40, 60, 45)','rgb(245, 240, 230)']);
            for(const language of ['en','ar']) {
                await page.locator('[data-language="'+language+'"]').click();
                assert.equal(await page.locator('html').getAttribute('dir'),language==='ar'?'rtl':'ltr');
                for(const width of [320,390,768,1440]) {
                    await page.setViewportSize({width,height:900});
                    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
                    if(width===390||width===1440)await page.screenshot({path:join(results,'design','locality-community-'+language+'-'+width+'.png')});
                }
            }
        });
        await check('personal identity edits remain private until opted in and Messages has its own navigation',async()=>{
            const identityPage=await newPage();
            try {
                const member=await register(identityPage,'personal-identity');
                await login(identityPage,member.email);
                await identityPage.goto(base+'/identity.html');
                const identityPanel=identityPage.locator('#communityPanel');
                const display=identityPanel.locator('input[name=displayName]');
                await display.fill('Synthetic profile');
                await identityPanel.locator('input[name=username]').fill('synthetic_identity');
                await identityPanel.locator('button[type=submit]').click();
                await identityPage.locator('#communityHeader h1').filter({hasText:'Synthetic profile'}).waitFor();
                for(const width of [320,390,768,1440]) {
                    await identityPage.setViewportSize({width,height:900});
                    assert.ok(await identityPage.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
                }
                assert.equal(await identityPanel.locator('a[href*="?profile="]').count(),0);
                await identityPanel.locator('input[name=publicProfile]').check();
                await identityPanel.locator('button[type=submit]').click();
                await identityPanel.locator('a[href*="?profile="]').click();
                await identityPage.locator('#communityHeader h1').filter({hasText:'Synthetic profile'}).waitFor();
                await identityPage.locator('[data-unread=messages]').click();
                await identityPage.waitForURL(url=>url.searchParams.get('view')==='messages');
                await identityPage.locator('#communityNav button').nth(1).waitFor();
                assert.equal(await identityPage.locator('#communityNav button').count(),2);
                await identityPage.locator('[data-unread=notifications]').click();
                await identityPage.waitForURL(url=>url.searchParams.get('view')==='notifications');
                await identityPanel.locator('p').first().waitFor();
            } finally { await identityPage.context().close(); }
        });
        await check('community member can post and link their original content to documentation',async()=>{
            const member=await register(page,'locality-community');
            await login(page,member.email);
            await page.goto(url);
            await page.getByRole('button',{name:'انضم إلى المجتمع',exact:true}).click();
            await list.getByRole('button',{name:'مشاركة جديدة',exact:true}).click();
            await dialog.locator('[name=title]').fill('ذاكرة تجريبية');
            await dialog.locator('[name=body]').fill('<img src=x onerror="window.communityUnsafe=true">');
            await dialog.getByRole('button',{name:'حفظ',exact:true}).click();
            const post=list.locator('.community-thread').filter({hasText:'ذاكرة تجريبية'});
            await post.waitFor();
            assert.equal(await post.locator('img').count(),0);
            assert.equal(await page.evaluate(()=>Boolean(window.communityUnsafe)),false);
            const documentation=post.getByRole('link',{name:'اقتراح توثيق المعلومات'});
            assert.match(await documentation.getAttribute('href'),/communityContent=[a-f0-9-]{36}/);
            await documentation.click();
            await page.locator('#wizardSelected strong').filter({hasText:village.nameAr}).waitFor();
        });
        await check('concurrent community acceptance creates one conversation and publication uses independent review',async()=>{
            const token = async role => {
                const email=role+'-'+runId+'@example.test';
                await api('/api/v1/auth/register','POST',{email,displayName:'Synthetic community '+role,password});
                return (await api('/api/v1/auth/login','POST',{email,password})).accessToken;
            };
            const [writer,ambassador]=await Promise.all([token('comm-writer'),token('comm-ambassador')]);
            const admin=(await api('/api/v1/auth/login','POST',{email:adminEmail,password})).accessToken;
            const community=(path,method,body,credential)=>api('/api/v1/community'+path,method,body,credential);
            const locality='/localities/'+village.id;
            await community(locality+'/membership','PUT',undefined,writer);
            await community(locality+'/membership','PUT',undefined,ambassador);
            await community('/me','PUT',{volunteer:true,allowContact:true,notifications:true},ambassador);
            await community(locality+'/ambassador','PUT',{expertise:'Heritage',introduction:'Synthetic volunteer',languages:'Arabic',available:true},ambassador);
            const [listed]=await community(locality+'/ambassadors','GET',undefined);
            const contact=await community('/contacts','POST',{recipient:listed.public_id,villageId:village.id,topic:'History',introduction:'Synthetic opening'},writer);
            const incoming=await community('/unread','GET',undefined,ambassador);
            assert.ok(incoming.messages>0 && incoming.notifications>0);
            const acceptance=()=>community('/contacts/'+contact.id+'?decision=ACCEPTED','PUT',undefined,ambassador);
            await Promise.all([acceptance(),acceptance()]);
            const conversations=await community('/conversations','GET',undefined,writer);
            assert.deepEqual(conversations.map(row=>row.id),[contact.id]);

            const post=await community(locality+'/posts','POST',{kind:'MEMORY',category:'HISTORY',title:'Documentation fixture',body:'Synthetic original'},writer);
            const evidence={title:'Synthetic test source',url:'https://example.test/community-source',note:'Test evidence for an isolated catalog'};
            const proposal={changeType:'ADD_FACT',villageId:village.id,evidence,
                fact:{category:'HISTORY',eventYear:1940,title:'Synthetic community fact '+runId,description:'Test-only fixture'}};
            const request=await community('/documentation/'+post.id,'POST',proposal,writer);
            assert.equal(request.status,'PENDING');
            await api('/api/v1/edit-requests/'+request.id+'/review','POST',{decision:'APPROVED',comment:'Reviewed independently in the disposable catalog'},admin);
            const details=await api('/api/v1/edit-requests/'+request.id,'GET',undefined,writer);
            assert.equal(details.request.status,'APPROVED');
            assert.equal((await community('/identity','GET',undefined,writer)).first_approved,true);
        });
        await check('sample local community response latency',async()=>{
            const timings=[];
            for(let index=0;index<16;index++){
                const start=performance.now();
                await api('/api/v1/community/localities?size=12');
                if(index)timings.push(performance.now()-start);
            }
            timings.sort((a,b)=>a-b);
            console.log('COMMUNITY DISCOVERY LOCAL HTTP p50='+timings[7].toFixed(1)+'ms p95='+timings[14].toFixed(1)+'ms n=15');
        });
    }finally{await page.close();}
}

