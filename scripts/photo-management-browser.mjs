import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {join} from 'node:path';

export async function managedPhotoChecks({base,newPage,check,register,login,api,results,adminEmail,restartPhotoApplication}) {
    const village=(await api('/api/v1/villages/search?name=Sebastia')).villages.find(row=>row.nameEn==='Sebastia');
    assert.ok(village);
    let id, image;
    const contributor=await newPage(), reviewer=await newPage();
    await check('photo management: contributor uploads privately and sees review status in Arabic', async () => {
        const account=await register(contributor,'photo-visitor');
        await login(contributor,account.email);
        await contributor.goto(base+'/village.html?id='+village.id);
        await contributor.getByRole('link',{name:'أضف صورة للتجمع',exact:true}).click();
        await contributor.locator('input[type=file]').waitFor();
        const synthetic=await contributor.evaluate(() => {
            const canvas=document.createElement('canvas');
            canvas.width=960; canvas.height=540;
            const drawing=canvas.getContext('2d');
            drawing.fillStyle='#283c2d'; drawing.fillRect(0,0,960,540);
            drawing.fillStyle='#f5f0e6'; drawing.font='44px sans-serif';
            drawing.fillText('ISOLATED PHOTO TEST',70,280);
            return canvas.toDataURL('image/png').split(',')[1];
        });
        await contributor.locator('input[type=file]').setInputFiles({name:'synthetic.png',mimeType:'image/png',buffer:Buffer.from(synthetic,'base64')});
        await contributor.locator('.photo-preview').first().waitFor();
        await contributor.locator('.photo-metadata summary').click();
        for (const [field,value] of Object.entries({titleAr:'صورة تجريبية معزولة',titleEn:'Isolated photo fixture',
            captionAr:'مثال اصطناعي لا يمثل التجمع.',captionEn:'Synthetic fixture, not a locality photograph.',
            photographer:'Isolated test',takenFrom:'2022-01-01'}))
            await contributor.locator('[name='+field+']').fill(value);
        for (const [field,value] of Object.entries({context:'MODERN_LOCALITY',rights:'OWN_WORK',license:'CC_BY_4'}))
            await contributor.locator('[name='+field+']').selectOption(value);
        await contributor.setViewportSize({width:390,height:844});
        assert.ok(await contributor.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
        await contributor.locator('.photo-metadata summary').click();
        await contributor.screenshot({path:join(results,'design','photo-contribution-ar-390.png'),fullPage:true});
        const [response]=await Promise.all([
            contributor.waitForResponse(response=>response.url().includes('/api/v1/photo-submissions?villageId=')
                && response.request().method()==='POST'),
            contributor.getByRole('button',{name:'أرسل للمراجعة'}).click(),
        ]);
        assert.equal(response.status(),201);
        ({id}=await response.json());
        await contributor.locator('.photo-results').getByText('قيد المراجعة',{exact:true}).waitFor();
        image='/api/v1/villages/photo-assets/'+id+'/full.jpg';
        assert.equal((await fetch(base+image)).status,404);
    });
    await check('photo management: independent English review and consistent published cover', async () => {
        await login(reviewer,adminEmail);
        await reviewer.goto(base+'/photos.html?manage=1&village='+village.id);
        await reviewer.evaluate(()=>QaryatiI18n.setLanguage('en'));
        const pending=reviewer.locator('.photo-results article').filter({hasText:'Isolated photo fixture'});
        await pending.getByRole('button',{name:'Open review'}).click();
        const dialog=reviewer.locator('#photoDialog');
        assert.ok(await dialog.locator('img').first().evaluate(async image=>{ await image.decode(); return image.naturalWidth>0; }));
        assert.ok(await reviewer.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
        await reviewer.screenshot({path:join(results,'design','photo-review-en-1280.png')});
        await dialog.getByLabel('I verified the location and publication rights').check();
        await dialog.getByLabel('Allow cover selection').check();
        await dialog.getByLabel('Reason for decision').fill('Synthetic browser review in the disposable database.');
        await reviewer.screenshot({path:join(results,'design','photo-review-controls-en-1280.png')});
        const decided=reviewer.waitForResponse(response=>response.url().endsWith(id+'/decision'));
        await dialog.getByRole('button',{name:'Approve photo'}).click();
        assert.equal((await decided).status(),204);
        const published=reviewer.locator('.photo-results article').filter({hasText:'Isolated photo fixture'});
        await published.getByRole('button',{name:'Set as cover'}).click();
        await dialog.getByLabel('Reason for decision').fill('Synthetic manual selection.');
        const selected=reviewer.waitForResponse(response=>response.url().endsWith('/action'));
        await dialog.getByRole('button',{name:'Set as cover'}).click();
        assert.equal((await selected).status(),204);
        await reviewer.goto(base+'/village.html?id='+village.id);
        const hero=reviewer.locator('#villagePhoto img');
        await hero.waitFor();
        assert.equal(await hero.getAttribute('src'),image);
        assert.equal(await hero.getAttribute('alt'),'Isolated photo fixture');
        await reviewer.setViewportSize({width:390,height:844});
        assert.ok(await reviewer.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
        await reviewer.screenshot({path:join(results,'design','photo-published-en-390.png')});
        await reviewer.context().close();
        await contributor.context().close();
    });
    await check('photo management: published bytes and manual cover survive a full application restart', async () => {
        const before=await fetch(base+image);
        assert.equal(before.status,200);
        const digest=bytes=>createHash('sha256').update(Buffer.from(bytes)).digest('hex');
        const expected=digest(await before.arrayBuffer());
        await restartPhotoApplication();
        const after=await fetch(base+image);
        assert.equal(after.status,200);
        assert.equal(digest(await after.arrayBuffer()),expected);
        const covers=await api('/api/v1/villages/photo-covers?ids='+village.id);
        assert.equal(covers[0].photoId,id);
    });
}
