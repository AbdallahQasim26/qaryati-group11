import assert from 'node:assert/strict';
import { spawn, spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { join, dirname, resolve } from 'node:path';
import { pathToFileURL } from 'node:url';
import { setTimeout as wait } from 'node:timers/promises';

const out=process.env.QARYATI_PHOTO_REVIEW_FOLDER || 'target/photo-phase2';
assert.ok(['target/photo-phase2','target/photo-supplement'].includes(out),'Unknown local review folder');
const read=name=>JSON.parse(readFileSync(join(out,name),'utf8'));
const draft=read('phase2-manifest.json');
const inventory=read('phase2-inventory.json').localities;
const groups=Object.groupBy(draft.staged,row=>row.localityKey);
const sha=bytes=>createHash('sha256').update(bytes).digest('hex');
const noCover=new Set(['HISTORICAL_DETAIL','HISTORICAL_AERIAL','CONFLICT_DOCUMENTATION']);
const captions=new Map(readFileSync('src/main/resources/phase2-photo-editorial.tsv','utf8')
    .split(/\r?\n/).filter(line=>line && !line.startsWith('#')).map(line=>{
        const [asset,,english]=line.split('\t');
        return [asset,english];
    }));

if(process.argv.includes('--fixture')) {
    const full=JSON.parse(readFileSync('data/shared/public.json','utf8'));
    const index=new Map(full.records.map(row=>[row.key,row]));
    const keys=new Set(Object.keys(groups));
    const needed=new Map();
    function include(row) {
        if(needed.has(row.key)) return;
        needed.set(row.key,row);
        for(const value of Object.values(row.values)) if(index.has(value)) include(index.get(value));
    }
    for(const row of full.records) {
        if(keys.has(row.key)||keys.has(row.values.village_id)
            && ['locality_metadata','locality_external_ids','village_photos','village_location_sources'].includes(row.entity)) include(row);
    }
    for(const row of full.records.filter(row=>row.entity==='source_metadata'&&needed.has(row.values.source_id))) include(row);
    const subset={...full,records:[...needed.values()]};
    assert.equal(subset.records.filter(row=>row.entity==='villages').length,keys.size);
    writeFileSync(join(out,'isolated-fixture.json'),JSON.stringify(subset)+'\n');
    process.exit(0);
}

const database=process.env.QARYATI_TEST_DB_URL||'';
const dataDirectory=process.env.QARYATI_TEST_DATA_DIR||'';
const runId=process.env.QARYATI_TEST_RUN_ID||'';
assert.match(database,/^jdbc:postgresql:\/\/127\.0\.0\.1:\d+\/qaryati_test_db$/);
assert.match(runId,/^[a-f0-9]{32}$/);
assert.equal(resolve(dataDirectory),resolve('target','postgres-test-'+runId,'data'));
assert.equal(readFileSync(join(dirname(dataDirectory),'test-run.id'),'ascii').trim(),runId);
const {chromium}=await import(pathToFileURL(resolve('target/browser-qa/node_modules/playwright/index.mjs')).href);
const server=createServer().listen(0,'127.0.0.1');
await new Promise(done=>server.once('listening',done));
const port=server.address().port;
await new Promise(done=>server.close(done));
const base='http://127.0.0.1:'+port;
const app=spawn('java',['-XX:ActiveProcessorCount=3','-jar','target/locality-build/qaryati-0.0.1-SNAPSHOT.jar',
    '--server.address=127.0.0.1','--server.port='+port,'--app.bootstrap.enabled=false','--debug=false',
    '--spring.datasource.url='+database,'--spring.datasource.username=qaryati_test','--spring.datasource.password='],
    {windowsHide:true,stdio:'ignore',env:{...process.env,DB_URL:database,DB_USER:'qaryati_test',DB_PASSWORD:''}});
let browser;
try {
    for(let attempt=0;;attempt++) {
        if(await fetch(base+'/api/v1/auth/session').then(r=>r.ok).catch(()=>false)) break;
        if(attempt>=60||app.exitCode!==null) throw Error('Isolated application unavailable');
        await wait(1000);
    }
    const classpath=resolve('target/locality-build/classes')+';'+readFileSync('target/import-classpath.txt','utf8').trim();
    function cli(...args) {
        const execution=spawnSync('java',['-cp',classpath,'com.group11.qaryati.locality.LocalityImportCli',...args],
            {windowsHide:true,stdio:'inherit',timeout:45000,env:{...process.env,DB_URL:database,DB_USER:'qaryati_test',DB_PASSWORD:''}});
        assert.equal(execution.status,0,'Isolated photo CLI must succeed');
    }
    const fixture=join(out,'isolated-fixture.json');
    cli('--shared','import','--file',fixture,'--report',join(out,'isolated-fixture-report.json'),
        '--apply','--approve-sha256',sha(readFileSync(fixture)));
    cli('--file',join(out,'phase2.review.json'),'--candidate-preview','--report',join(out,'isolated-plan.json'));
    const preview=read('isolated-plan.json');
    assert.equal(preview.applied,false);
    assert.equal(preview.newLocalities,0);
    assert.equal(preview.ambiguousMatches,0);
    assert.equal(preview.matchedLocalities,Object.keys(groups).length);
    assert.equal(preview.datasetSha256,draft.reviewSha256);
    browser=await chromium.launch({channel:'msedge'});
    const page=await browser.newPage({viewport:{width:1280,height:900}});
    await page.route('**/*',route=>new URL(route.request().url()).origin===base?route.continue():route.abort());
    const assets=new Map();
    for(const row of draft.staged) {
        for(const [suffix,hash] of [['',row.fullSha256],['-330',row.thumbnailSha256]]) {
            const name=row.fullSha256+suffix+'.jpg', data=readFileSync(join(out,'assets',name));
            assert.equal(sha(data),hash);
            assets.set(name,data);
        }
    }
    await page.route('**/images/localities/*.jpg',route=>{
        const file=assets.get(new URL(route.request().url()).pathname.split('/').at(-1));
        return file?route.fulfill({contentType:'image/jpeg',body:file}):route.continue();
    });
    const results=[];
    const proposed = new Map();
    for(const entry of inventory.filter(row=>groups[row.id])) {
        const result=await fetch(base+'/api/v1/villages/search?'+new URLSearchParams({name:entry.en})).then(r=>r.json());
        const village=result.villages.find(row=>row.nameEn===entry.en);
        assert.ok(village,entry.en);
        const endpoint=base+'/api/v1/villages/'+village.id+'/photos';
        const existing=await fetch(endpoint).then(r=>r.json());
        const candidates=groups[entry.id].map(record=>{
            const {photo}=record;
            return {villageId:village.id, src:'/images/localities/'+photo.assetKey+'.jpg',
                thumbnail:'/images/localities/'+photo.assetKey+'-330.jpg',alt:photo.altText,caption:photo.caption,
                attribution:photo.author,license:photo.license,licenseUrl:photo.licenseUrl,creditUrl:record.catalog,
                takenWhen:photo.takenWhen,photoKind:photo.photoKind,displayOrder:photo.displayOrder,
                photoContext:record.context,coverEligible:!noCover.has(record.context),captionEn:captions.get(photo.assetKey)};
        });
        const selected = (entry.proposed && candidates.find(photo=>photo.src.endsWith(entry.proposed.fullSha256+'.jpg')))
            || existing.find(photo=>photo.primaryCover) || [...existing,...candidates].find(photo=>photo.coverEligible!==false);
        // The database API never serves drafts. Project the selected cover only in this private browser.
        await page.route(endpoint,route=>route.fulfill({json:[...existing,...candidates]
            .map(photo=>({...photo,primaryCover:photo===selected}))}));
        await page.goto(base+'/village.html?id='+village.id);
        const gallery=page.locator('#localityGallery');
        if(selected && candidates.includes(selected)) proposed.set(village.id,selected);
        if(selected) {
            const image=page.locator('#villagePhoto img');
            await image.waitFor({state:'visible'});
            assert.equal(await image.getAttribute('src'),selected.src);
            assert.ok(await image.evaluate(async node=>{await node.decode();return node.naturalWidth>0;}));
        } else await page.locator('#photoFallback').waitFor({state:'visible'});
        await page.evaluate(()=>{
            const note=document.createElement('p');
            note.textContent='معاينة محلية · صور مقترحة تنتظر قرار المراجع';
            note.style.cssText='position:fixed;z-index:1000;inset-inline-end:1rem;inset-block-end:1rem;background:#283c2d;color:white;padding:0.6rem';
            document.body.append(note);
        });
        await page.screenshot({path:join(out,entry.id+'-cover.png')});
        if(await gallery.isVisible()) {
            await gallery.scrollIntoViewIfNeeded();
            for(const image of await gallery.locator('img').all())
                assert.ok(await image.evaluate(async node=>{node.loading='eager';await node.decode();return node.naturalWidth>0;}));
            if(entry.en==='Gaza City') {
                assert.ok((await gallery.innerText()).includes('صورة جوية تاريخية'));
                await page.evaluate(()=>QaryatiI18n.setLanguage('en'));
                await gallery.getByText('Historical aerial photograph',{exact:true}).first().waitFor();
                assert.match(await page.locator('#villagePhoto img').getAttribute('alt'), /Beach in Gaza City/);
                await page.screenshot({path:join(out,'gaza-gallery-en.png')});
                await page.evaluate(()=>QaryatiI18n.setLanguage('ar'));
            }
        }
        await page.unroute(endpoint);
        assert.deepEqual(await fetch(endpoint).then(r=>r.json()),existing);
        results.push({locality:entry.en,id:entry.id,numericId:village.id,publishedPhotos:existing.length,previewPhotos:candidates.length,
            proposedCover:selected?.src??null,placeholder:!selected});
    }
    const city = results.find(row=>row.locality==='Gaza City');
    const camp = results.find(row=>row.locality==='Al-Shati refugee camp');
    const cityCover = proposed.get(city?.numericId);
    if (city) assert.ok(cityCover && proposed.get(camp?.numericId), 'Expected Gaza City and Al-Shati cover previews');
    await page.route('**/api/v1/villages/photo-covers?*',async route=>{
        const response=await route.fetch();
        const rows=await response.json();
        const ids=new URL(route.request().url()).searchParams.get('ids').split(',').map(Number);
        await route.fulfill({json:[...rows.filter(photo=>!proposed.has(photo.villageId)),
            ...ids.filter(id=>proposed.has(id)).map(id=>proposed.get(id))]});
    });
    const surfaces = city ? [
        ['homepage','/'],
        ['directory','/villages.html?name=Gaza+City'],
        ['map','/map.html?village='+city.numericId],
        ['comparison','/compare.html?a='+city.numericId+'&b='+camp.numericId],
        ['community','/community.html?village='+city.numericId],
    ] : [];
    for(const [surface,path] of surfaces) {
        await page.goto(base+path);
        if(surface==='community') {
            await page.locator('.community-cover-credit').waitFor({state:'visible',timeout:15000});
            assert.ok(await page.evaluate(async (src)=>{
                const credit=document.querySelector('.community-cover-credit');
                const cover=credit.parentElement.style.getPropertyValue('--community-cover');
                if(!cover.includes(src)) return false;
                const image=new Image();
                image.src=src;
                await image.decode();
                return image.naturalWidth>0;
            },cityCover.src));
        } else {
            const expected=surface==='homepage'?[...proposed.values()]:[cityCover];
            const selector=expected.flatMap(photo=>[photo.src,photo.thumbnail]).map(src=>`img[src="${src}"]:visible`).join(',');
            const image=page.locator(selector).first();
            await image.waitFor({state:'visible',timeout:15000});
            assert.ok(await image.evaluate(async node=>{node.loading='eager';await node.decode();return node.naturalWidth>0;}));
            await image.scrollIntoViewIfNeeded();
        }
        await page.screenshot({path:join(out,'gaza-'+surface+'.png')});
    }
    await page.unrouteAll();
    await page.goto(pathToFileURL(resolve(out,'phase2-contact-sheet.html')).href);
    await page.locator('img').evaluateAll(async nodes=>await Promise.all(nodes.map(img=>img.decode())));
    await page.locator('#covers').screenshot({path:join(out,'phase2-contact-sheet.png')});
    await page.locator('#candidates').screenshot({path:join(out,'all-candidates.png')});
    writeFileSync(join(out,'browser-preview.json'),JSON.stringify(results,null,2)+'\n');
    console.log(results.length+' localities and '+surfaces.length+' shared-cover surfaces checked; published API unchanged.');
} finally {
    if(browser) await browser.close();
    if(app.exitCode===null) {
        app.kill();
        await new Promise(done=>app.once('exit',done));
    }
}
