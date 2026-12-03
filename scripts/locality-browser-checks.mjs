// Runs after the existing milestone suite, against its already verified disposable cluster.
import assert from 'node:assert/strict';
import {readFileSync,writeFileSync} from 'node:fs';
import {join} from 'node:path';
import {createHash} from 'node:crypto';
import {spawnSync} from 'node:child_process';

export async function localityChecks({base,api,newPage,check,until,audit,workspace,results,childEnv}) {
    const file=join(workspace,'data/localities/starter-2026-11-02.json');
    const bytes=readFileSync(file), dataset=JSON.parse(bytes), hash=createHash('sha256').update(bytes).digest('hex');
    const classpath=join(workspace,'target/locality-build/classes')+';'+readFileSync(join(workspace,'target/import-classpath.txt'),'utf8').trim();
    const cli=(name,apply=false,input=file, candidate=false)=>{
        const report=join(results,'localities-'+name+'.json');
        const approval=input===file?hash:createHash('sha256').update(readFileSync(input)).digest('hex');
        const result=spawnSync('java',['-cp',classpath,'com.group11.qaryati.locality.LocalityImportCli','--file',input,'--report',report,
            ...(candidate?['--candidate-preview']:[]),...(apply?['--apply','--approve-sha256',approval]:[])],{cwd:workspace,env:childEnv,windowsHide:true,encoding:'utf8',timeout:60000});
        assert.equal(result.status,0,'Disposable CLI '+name+' failed; inspect report');
        return JSON.parse(readFileSync(report,'utf8'));
    };
    const before=await api('/api/v1/statistics/overview');
    await api('/api/v1/villages');
    await api('/api/v1/villages/map');
    await check('localities CLI preview has no writes and applies the reviewed batch',async()=>{
        const preview=cli('preview');assert.equal(preview.applied,false);assert.equal(preview.newLocalities,33);assert.equal(preview.matchedLocalities,5);
        assert.deepEqual(await api('/api/v1/statistics/overview'),before);
        const result=cli('applied',true);assert.equal(result.applied,true);assert.equal(result.populationRecords,1);assert.equal(result.geographicRecords,28);
        const again=cli('repeat',true);assert.equal(again.newLocalities,0);assert.equal(again.updatedRecords,0);assert.equal(again.skippedRecords,38);
        await until(async () => {
            const [stats, list, map] = await Promise.all([
                api('/api/v1/statistics/overview'), api('/api/v1/villages'), api('/api/v1/villages/map')
            ]);
            return stats.totalVillages === before.totalVillages + 33
                && list.some(row => row.nameEn === 'Iqrit') && map.villages.some(row => row.nameEn === 'Iqrit');
        }, 'Cached public statistics, list, and default map refresh after the external CLI commits');
    });
    await check('real Gaza and 1948 candidates validate without changing the public catalog', async () => {
        const folder=join(workspace,'data/localities/review-2026-11-28');
        const control=await api('/api/v1/villages/coverage');
        for (const [name,total,matched] of [['gaza-candidates',31,0],['palestine-1948-candidates',23,0],['lifta-correction',1,1]]) {
            const preview=cli(name,false,join(folder,name+'.json'),true);
            assert.equal(preview.applied,false);
            assert.equal(preview.processed,total);
            assert.equal(preview.newLocalities,total-matched);
            assert.equal(preview.matchedLocalities,matched);
        }
        assert.deepEqual(await api('/api/v1/villages/coverage'),control);
    });
    const all=(await api('/api/v1/villages/map')).villages;
    const byEnglish=name=>all.find(r=>r.nameEn===name);
    const city=byEnglish('Ramallah'),town=byEnglish('Birzeit'),historic=byEnglish('Lifta');
    assert.ok(city&&town&&historic);
    const page=await newPage();
    await check('directory and map use the same geographic coverage and district options', async () => {
        const iqrit = byEnglish('Iqrit');
        assert.ok(iqrit, 'Curated Iqrit identity');
        const coverage = await api('/api/v1/villages/coverage?geographicRegion=PALESTINE_1948');
        assert.equal(coverage.total, 1);
        assert.deepEqual(coverage.historicalDistricts, ['Acre']);
        await page.goto(base + '/villages.html?geographicRegion=PALESTINE_1948');
        await until(async () => await page.locator('#historicalDistrict option[value="Acre"]').count() === 1
            && await page.locator('.village-card').count() === 1, 'Region and district in the directory');
        assert.equal(await page.locator('.village-card a[href="/village.html?id=' + iqrit.id + '"]').count(), 1);
        await page.locator('#geographicRegion').selectOption('GAZA_STRIP');
        await until(async () => (await page.locator('#count').textContent()).includes('لا توجد نتائج')
            && await page.locator('.village-card').count() === 0, 'No approved Gaza rows in the starter');
        await page.goto(base + '/map.html?geographicRegion=PALESTINE_1948');
        await until(async () => await page.locator('#villageList .village-item').count() === 1
            && await page.locator('#historicalDistrict option[value="Acre"]').count() === 1, 'Region and district on the map');
        await page.locator('.leaflet-marker-icon[title="إقرث"]').click();
        await page.locator('#details').waitFor({state:'visible'});
        assert.equal(await page.locator('#details a[href="/village.html?id=' + iqrit.id + '"]').count(),1);
        assert.equal(await page.locator('#boundarySource').isVisible(),false);
        await page.setViewportSize({width: 360, height: 780});
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth === innerWidth));
        for (const id of ['search', 'geographicRegion', 'governorate', 'mapLegend']) {
            const box = await page.locator('#' + id).boundingBox();
            assert.ok(box && box.x >= 0 && box.x + box.width <= 360, id + ' fits at phone width');
        }
        await page.screenshot({path: join(results, 'geographic-region-map-mobile.png')});
        await page.setViewportSize({width: 1280, height: 800});
    });
    await check('localities directory city and town filters search and pagination',async()=>{
        await page.goto(base+'/villages.html?localityType=CITY');
        await until(async()=>await page.locator('.village-card').count()===6,'City first page');
        assert.ok((await page.locator('#count').textContent()).includes('18'));
        assert.ok((await page.locator('.locality-classification').allTextContents()).every(t=>t.includes('مدينة')));
        await page.locator('#next').click();await until(async()=>(await page.locator('#pageInfo').textContent()).includes('2'),'City second page');
        await page.locator('#localityType').selectOption('TOWN');await page.locator('#name').fill('Birzeit');
        await until(async()=>await page.locator('.village-card').count()===1 && (await page.locator('.village-card').textContent()).includes('بيرزيت'),'Town search');
        await page.locator('#governorate').selectOption('Ramallah and Al-Bireh');
        await until(async()=>(await page.locator('#activeFilters').textContent()).includes('المحافظة'),'Governorate chip');
        assert.ok((await page.locator('.locality-classification').textContent()).includes('بلدة'));
    });
    await check('localities historical district filter and cited historical profile',async()=>{
        await page.goto(base+'/villages.html?historicalStatus=DEPOPULATED&historicalDistrict=Jerusalem');
        await until(async()=>await page.locator('.village-card').count()===1,'Historical district');
        assert.ok((await page.locator('.village-card').textContent()).includes('لفتا'));
        await page.locator('.village-card').getByRole('link',{name:'الملف الكامل',exact:false}).click();
        await page.locator('#profile').waitFor({state:'visible'});
        assert.ok((await page.locator('#summary').textContent()).includes('مهجّر'));
        assert.ok((await page.locator('#villageGovernorate').textContent()).includes('قضاء تاريخي'));
        assert.ok((await page.locator('#timeline').textContent()).includes('1948'));
        assert.equal(await page.locator('#timeline a[href="https://www.palquest.org/en/place/17085/lifta"]').count(),1);
        assert.ok(await page.locator('#references a[href*="wikidata.org"]').count()>0);
    });
    await check('localities city profile and population source year and method',async()=>{
        await page.goto(base+'/village.html?id='+city.id);await page.locator('#profile').waitFor({state:'visible'});
        assert.ok((await page.locator('#summary').textContent()).includes('مدينة'));
        assert.equal((await page.locator('#summary').textContent()).includes('نوع التجمعقرية'),false);
        const furik=byEnglish('Beit Furik');await page.goto(base+'/village.html?id='+furik.id);await page.locator('#profile').waitFor({state:'visible'});
        assert.ok((await page.locator('#populationRecords').textContent()).includes('2017'));
        assert.ok((await page.locator('#populationRecords').textContent()).includes('تعداد'));
        assert.ok(await page.locator('#populationRecords a[href*="wikidata.org"]').count()>0);
    });
    await check('localities map clusters keyboard genuine coordinates and filters',async()=>{
        await page.goto(base+'/map.html?village='+city.id);await page.locator('#details').waitFor({state:'visible'});
        const row=dataset.localities.find(r=>r.nameEn==='Ramallah');
        const point=all.find(r=>r.id===city.id);assert.equal(point.latitude,row.coordinates.latitude);assert.equal(point.longitude,row.coordinates.longitude);
        await page.locator('#mapAdvancedFilters summary').click();
        await page.locator('#localityType').selectOption('CITY');
        await until(async()=>await page.locator('#villageList .village-item').count()===18,'Map city filter');
        await page.locator('#resetView').click();
        // Clusters represent actual source-backed points, including hidden child markers.
        await until(async()=>await page.locator('.leaflet-marker-icon [data-locality-count]').evaluateAll(nodes=>nodes.reduce((sum,node)=>sum+Number(node.dataset.localityCount),0))===17,'Seventeen represented city coordinates');
        const clusters=page.locator('.locality-cluster-icon');
        assert.ok(await clusters.count()>0,'Nearby city markers are clustered');
        const zoom=await page.evaluate(()=>map.getZoom());
        await clusters.first().focus();await clusters.first().press('Enter');
        await until(async()=>await page.evaluate(()=>map.getZoom())>zoom,'Keyboard opens a cluster');
        await page.locator('#localityType').selectOption('');await page.locator('#historicalStatus').selectOption('DEPOPULATED');
        await until(async()=>await page.locator('#villageList .village-item').count()===2,'Historical map filter');
        assert.equal(await page.locator('.locality-marker-icon svg').count(),1);
    });
    await check('localities real statistics classify each identity once',async()=>{
        const after=await api('/api/v1/statistics/overview');
        assert.equal(after.totalVillages,before.totalVillages+33);assert.equal(after.verifiedCoordinates,33);
        const types=Object.fromEntries(after.localityTypes.map(t=>[t.value,t.count]));
        assert.equal(types.CITY,18);assert.equal(types.TOWN,8);assert.equal(types.VILLAGE,9);
        assert.equal(after.localityTypes.reduce((n,t)=>n+t.count,0),after.totalVillages);
        assert.ok(after.populationBySource.some(record=>record.year===2017));
        await page.goto(base);await page.locator('#summary').waitFor({state:'visible'});
        assert.deepEqual((await page.locator('#summaryTiles dd').allTextContents()).slice(0,2),[String(after.totalVillages),String(after.verifiedCoordinates)]);
        writeFileSync(join(results,'localities-statistics.json'),JSON.stringify(after,null,2));
    });
    await check('localities favorites keep legacy IDs and include a city',async()=>{
        await page.evaluate(()=>localStorage.setItem('qaryati.favorites.v1','[{"id":1,"nameAr":"محفوظ سابق"}]'));
        await page.goto(base+'/village.html?id='+city.id);await page.locator('#profile').waitFor({state:'visible'});
        await page.locator('#actions .favorite-button').click();
        await page.goto(base+'/favorites.html');await until(async()=>await page.locator('#favorites .card').count()===2,'Legacy plus city favorites');
        assert.ok((await page.locator('#favorites').textContent()).includes('رام الله'));
    });
    await check('localities comparison accepts a city and a town',async()=>{
        await page.goto(base+'/compare.html?a='+city.id+'&b='+town.id);
        await page.locator('#comparison table').waitFor({state:'visible'});
        const text=await page.locator('#comparison').textContent();
        for(const value of ['رام الله','بيرزيت','مدينة','بلدة','مصدر']) assert.ok(text.includes(value));
    });
    await check('localities responsive RTL and accessibility with imported records',async()=>{
        await audit(page,'/villages.html?localityType=CITY','localities-directory',()=>page.locator('.village-card').first().waitFor());
        await audit(page,'/village.html?id='+historic.id,'localities-historical',()=>page.locator('#profile').waitFor({state:'visible'}));
        await audit(page,'/','localities-home',()=>page.locator('#summary').waitFor({state:'visible'}));
        await audit(page,'/map.html?village='+historic.id,'localities-map',()=>page.locator('#details').waitFor({state:'visible'}));
        assert.equal(await page.locator('html').getAttribute('dir'),'rtl');
    });
    await check('isolated initial seed appears in Gaza and 1948 search, map, profiles and comparison', async () => {
        const seedFile=join(workspace,'data/localities/initial-seed-2026-11-28.review.json');
        const preview=cli('initial-seed-review',false,seedFile,true);
        assert.equal(preview.newLocalities,111);
        assert.equal(preview.matchedLocalities,1);
        const seed=JSON.parse(readFileSync(seedFile,'utf8'));
        for (const row of seed.localities) {
            // The owning browser runner has checked the disposable database before any CLI starts.
            row.verifiedOn='2026-11-28';
            if (row.coordinates) row.coordinates.verified=true;
        }
        const release=join(results,'initial-seed-rehearsal.json');
        writeFileSync(release,JSON.stringify(seed));
        assert.equal(cli('initial-seed-apply',true,release).newLocalities,111);
        assert.equal(cli('initial-seed-repeat',true,release).skippedRecords,112);
        await until(async () => (await api('/api/v1/statistics/overview')).totalVillages >= 149, 'Initial seed statistics refresh');
        const gaza=(await api('/api/v1/villages/search?geographicRegion=GAZA_STRIP&name=Gaza%20City')).villages[0];
        const haifa=(await api('/api/v1/villages/search?geographicRegion=PALESTINE_1948&name=Haifa')).villages[0];
        assert.equal((await api('/api/v1/villages/coverage?geographicRegion=GAZA_STRIP')).total,31);
        assert.equal((await api('/api/v1/villages/coverage?geographicRegion=PALESTINE_1948')).total,67);
        assert.ok(gaza && haifa);
        await page.goto(base+'/villages.html?geographicRegion=GAZA_STRIP&governorate=Gaza&name='+encodeURIComponent('مدينة غزة'));
        await page.locator('.village-card a[href="/village.html?id='+gaza.id+'"]').waitFor();
        await page.goto(base+'/map.html?geographicRegion=GAZA_STRIP&village='+gaza.id);
        await page.locator('#details').waitFor({state:'visible'});
        assert.equal(await page.locator('#detailProfile').getAttribute('href'),'/village.html?id='+gaza.id);
        await page.locator('#detailProfile').click();
        await page.locator('#profile').waitFor({state:'visible'});
        await page.locator('#actions .favorite-button').click();
        await page.goto(base+'/favorites.html');
        await page.locator('#favorites a[href="/village.html?id='+gaza.id+'"]').first().waitFor();
        await page.goto(base+'/compare.html?a='+gaza.id+'&b='+haifa.id);
        await page.locator('#comparison table').waitFor();
        await page.locator('#resetCompare').click();
        const first = page.locator('#firstVillage');
        await first.press('ArrowDown');
        await page.locator('#firstOptions [role=option]').first().waitFor();
        for (let pageNumber = 1; pageNumber <= 5; pageNumber++) {
            await page.locator('[data-picker="first"] [data-more]').click();
            await until(async () => await page.locator('#firstOptions [role=option]').count() === (pageNumber + 1) * 12,
                'Server page ' + pageNumber + ' appended');
        }
        const late = (await api('/api/v1/villages/search?size=12&page=5')).villages[0];
        await page.locator('#firstOptions-' + late.id).click();
        assert.ok((await page.locator('[data-picker="first"] [data-selected]').textContent()).includes(late.nameAr));
        const second = page.locator('#secondVillage');
        await second.fill('النصيرات');
        const similarlyNamed = page.locator('#secondOptions [role=option]', {hasText:'النصيرات'});
        await until(async () => await similarlyNamed.count() >= 2, 'Similarly named camp and locality');
        const labels = await similarlyNamed.allTextContents();
        assert.ok(labels.some(label => label.includes('مخيم') && label.includes('قطاع غزة')));
        assert.ok(labels.some(label => !label.includes('مخيم') && label.includes('قطاع غزة')));
        await second.fill('Gaza City');
        await page.locator('#secondOptions-' + gaza.id).waitFor();
        await page.goto(base+'/villages.html?geographicRegion=PALESTINE_1948&historicalDistrict=Tiberias&historicalStatus=DEPOPULATED');
        await until(async () => await page.locator('.village-card').count()===2, 'Tiberias historical district results');
    });
    await check('major cities and Haris review rehearses safely in the disposable catalog', async () => {
        const review = join(workspace, 'data/localities/major-cities-haris-2026-11-28.review.json');
        const previous = await api('/api/v1/statistics/overview');
        const previous1948 = await api('/api/v1/villages/coverage?geographicRegion=PALESTINE_1948');
        const draft = JSON.parse(readFileSync(review, 'utf8'));
        const preview = cli('major-cities-review', false, review, true);
        assert.deepEqual([preview.newLocalities, preview.updatedRecords, preview.ambiguousMatches, preview.validationErrors],
            [7, 56, 0, 0]);
        assert.deepEqual(await api('/api/v1/statistics/overview'), previous);
        for (const row of draft.localities) {
            // Test fixture values apply exclusively to the owned disposable database.
            row.verifiedOn = '2026-11-28';
            row.coordinates.verified = true;
        }
        const rehearsal = join(results, 'major-cities-rehearsal.json');
        writeFileSync(rehearsal, JSON.stringify(draft));
        const applied = cli('major-cities-applied', true, rehearsal);
        assert.deepEqual([applied.newLocalities, applied.geographicRecords, applied.populationRecords], [7, 63, 1]);
        assert.equal(cli('major-cities-repeat', true, rehearsal).skippedRecords, 63);
        await until(async () => {
            const totals = await api('/api/v1/statistics/overview');
            return totals.totalVillages === previous.totalVillages + 7
                && totals.verifiedCoordinates === previous.verifiedCoordinates + 63;
        }, 'Major-cities import refreshes cached totals');

        const filters = {geographicRegion: 'WEST_BANK', governorate: 'Salfit', localityType: 'VILLAGE'};
        const searches = await Promise.all(['حارس', 'Haris'].map(name =>
            api('/api/v1/villages/search?' + new URLSearchParams({...filters, name}))));
        const haris = searches[0].villages.find(row => row.nameAr === 'حارس');
        assert.ok(haris);
        assert.ok(searches[1].villages.some(row => row.id === haris.id));
        const boundaryQuery = await api('/api/v1/villages/map?' + new URLSearchParams({...filters, name: 'حارس'}));
        const point = boundaryQuery.villages.find(row => row.id === haris.id);
        assert.equal(point.locationSource.verified, true);
        assert.equal(point.governorate, 'Salfit');
        const firstPage = await api('/api/v1/villages/map?geographicRegion=PALESTINE_1948&limit=20');
        const secondPage = await api('/api/v1/villages/map?geographicRegion=PALESTINE_1948&limit=20&offset=20');
        assert.equal(firstPage.total, previous1948.total + 5);
        assert.ok(secondPage.villages.every(row => !firstPage.villages.some(first => first.id === row.id)));
        const historical = await api('/api/v1/villages/map?geographicRegion=PALESTINE_1948&name=Lifta');
        assert.equal(historical.villages[0].locationSource.kind, 'HISTORICAL');
        const nablus = (await api('/api/v1/villages/map?geographicRegion=WEST_BANK&name=Nablus')).villages[0];
        assert.equal(nablus.locationSource.verified, true);

        await page.goto(base + '/map.html?geographicRegion=WEST_BANK');
        await page.locator('#search').fill('Haris');
        const pin = page.locator('.leaflet-marker-icon[title="حارس"]');
        await pin.waitFor();
        await pin.click();
        const profile = '/village.html?id=' + haris.id;
        await page.locator('#details a[href="' + profile + '"]').waitFor({state: 'visible'});
        const license = 'https://creativecommons.org/licenses/by-sa/4.0/';
        assert.equal(await page.locator('#detailCover [data-photo-license]').getAttribute('href'), license);
        await page.setViewportSize({width: 390, height: 844});
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.locator('#detailProfile').click();
        await page.locator('#profile').waitFor({state: 'visible'});
        assert.equal(await page.locator('#villagePhoto [data-photo-license]').getAttribute('href'), license);
        await page.locator('#populationRecords a[href*="book2383.pdf"]').waitFor();
        await page.locator('#actions .favorite-button').click();
        await page.goto(base + '/compare.html?a=' + haris.id + '&b=' + nablus.id);
        await page.locator('#comparison table').waitFor();
        await page.setViewportSize({width: 1280, height: 800});
    });
    await check('approved photograph assets and the accessible locality gallery', async () => {
        const photoFile = join(workspace, 'data/localities/profile-photos-approved.json');
        const preview = cli('profile-photos-preview', false, photoFile);
        assert.equal(preview.updatedRecords, 34);
        assert.equal(preview.ambiguousMatches, 0);
        assert.equal(cli('profile-photos-applied', true, photoFile).updatedRecords, 34);
        assert.equal(cli('profile-photos-repeat', true, photoFile).skippedRecords, 34);
        const nablus = (await api('/api/v1/villages/search?geographicRegion=WEST_BANK&name=Nablus')).villages
            .find(village => village.nameEn === 'Nablus');
        assert.ok(nablus);
        const photos = await api('/api/v1/villages/' + nablus.id + '/photos');
        assert.deepEqual(photos.map(photo => photo.displayOrder), [0, 1]);
        const coverIndex = photos.findIndex(photo=>photo.primaryCover);
        assert.equal(photos[coverIndex].takenWhen,'2017-04-05','The newer suitable Nablus photo is preferred');
        assert.equal((await api('/api/v1/villages/photo-covers?ids='+nablus.id))[0].src,photos[coverIndex].src);
        const url = base + '/village.html?id=' + nablus.id;
        await page.goto(url);
        const cover = page.locator('#villagePhoto img');
        await until(async () => await cover.evaluate(img => img.naturalWidth > 0), 'The approved profile photograph decodes');
        await page.locator('#openCoverPhoto').click();
        await page.locator('#localityPhotoDialog').waitFor({state: 'visible'});
        await page.locator('#photoNext').click();
        assert.equal(await page.locator('#localityPhotoDialog img').getAttribute('src'), photos[(coverIndex+1)%photos.length].src);
        await page.keyboard.press('Escape');
        await page.locator('#localityPhotoDialog').waitFor({state: 'hidden'});
        await page.locator('#localityGallery img').first().waitFor();
        await page.route('**' + photos[coverIndex].src, route => route.abort());
        await page.goto(url);
        await page.locator('#photoFallback').waitFor({state: 'visible'});
        await page.unroute('**' + photos[coverIndex].src);
        assert.equal(await page.locator('#timeline .profile-gap a').count(), 1);
        assert.match(await page.locator('#timeline .profile-gap a').getAttribute('href'), /[?&]category=HISTORY/);
    });
    await check('Gaza conflict photographs open in the bilingual archive without becoming covers', async () => {
        const data = await api('/api/v1/villages/search?geographicRegion=GAZA_STRIP&name=Gaza%20City');
        const gaza = data.villages.find(row => row.nameEn === 'Gaza City');
        assert.ok(gaza);
        const photos = await api('/api/v1/villages/' + gaza.id + '/photos');
        const archive = photos.find(row => row.photoContext === 'CONFLICT_DOCUMENTATION');
        assert.ok(archive);
        assert.equal(archive.coverEligible, false);
        assert.deepEqual(await api('/api/v1/villages/photo-covers?ids=' + gaza.id), []);
        await page.goto(base + '/village.html?id=' + gaza.id);
        await page.locator('#photoFallback').waitFor({state: 'visible'});
        await page.locator('#localityGallery img').first().waitFor();
        await page.locator('#localityGallery img').first().scrollIntoViewIfNeeded();
        await until(async () => await page.locator('#localityGallery img').first().evaluate(image => image.naturalWidth > 0),
            'The archived photograph decodes');
        assert.match(await page.locator('#localityGallery').innerText(), /توثيق آثار الحرب/);
        await page.evaluate(() => QaryatiI18n.setLanguage('en'));
        await until(async () => /conflict|war damage/i.test(await page.locator('#localityGallery').innerText()), 'English archive label');
        assert.match(await page.locator('#localityGallery').innerText(), new RegExp(archive.takenWhen));
        await page.setViewportSize({width: 390, height: 844});
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.locator('#localityGallery').scrollIntoViewIfNeeded();
        await page.screenshot({path: join(results, 'gaza-photo-archive-mobile.png')});
        await page.evaluate(() => QaryatiI18n.setLanguage('ar'));
        await page.setViewportSize({width: 1280, height: 800});
    });
    if(process.env.QARYATI_BROWSER_PORT==='8081') await check('localhost 8081 existing application read-only smoke',async()=>{
        const response=await fetch('http://localhost:8081/api/v1/statistics/overview');assert.equal(response.status,200);
        const smoke=spawnSync('node',[join(workspace,'scripts/verify-local.mjs')],{cwd:workspace,env:childEnv,windowsHide:true,encoding:'utf8',timeout:120000});
        writeFileSync(join(results,'localhost-8081-checks.log'),smoke.stdout+'\n'+smoke.stderr);
        assert.equal(smoke.status,0,'See localhost-8081-checks.log');
        console.log(smoke.stdout.trim());
    });
    console.log('LOCALITIES IMPORT VERIFIED: prepared=38; new=33; matched=5; cities=18; towns=8; villages=9; unknown types=3; depopulated=2; new coordinates=28; new population observations=1. Disposable PostgreSQL only.');
    await page.context().close();
}
