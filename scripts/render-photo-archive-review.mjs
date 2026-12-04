import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const out = process.argv[2] || 'target/photo-phase2';
const manifest = JSON.parse(readFileSync(join(out,'phase2-manifest.json'),'utf8'));
const inventory = JSON.parse(readFileSync('target/photo-archive/inventory.json','utf8'));
const screening = JSON.parse(readFileSync('docs/photography/phase2-screening.json','utf8'));
const batch = new Map(Object.entries(Object.groupBy(manifest.staged, photo => photo.localityKey)));
const digest = data => createHash('sha256').update(data).digest('hex');
if (manifest.reviewSha256 !== digest(readFileSync(join(out,'phase2.review.json')))) throw Error('Review package hash changed');
const archiveOnly = new Set(['HISTORICAL_DETAIL','HISTORICAL_AERIAL','CONFLICT_DOCUMENTATION']);
const checked = new Set(screening.batches.filter(row=>!row.status).flatMap(row=>row.localityKeys));
const escape = string => String(string ?? '').replace(/[&<>"']/g, char =>
    ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[char]));
const image = (data,alt) => '<img alt="'+escape(alt)+'" src="data:image/jpeg;base64,'+data.toString('base64')+'">';
const link = (url,label) => '<a href="'+escape(url)+'">'+escape(label)+'</a>';
const card = (visual,title,detail) => '<figure>'+visual+'<figcaption><strong>'+escape(title)+'</strong><br>'+detail+'</figcaption></figure>';

function stagedImage(row) {
    const data = readFileSync(join(out,'assets',row.fullSha256+'-330.jpg'));
    if (digest(data)!==row.thumbnailSha256) throw Error('Changed derivative: '+row.fullSha256);
    return image(data,row.photo.altText);
}
function candidateCard(row, index) {
    const photo=row.photo;
    const id=(out.endsWith('photo-supplement')?'B':'A')+String(index+1).padStart(2,'0');
    return card('<a href="assets/'+row.fullSha256+'.jpg">'+stagedImage(row)+'</a>',id+' · '+row.arabic,escape(photo.caption)+'<br><bdi>'
        +link(row.catalog,photo.title)+'<br>'+escape(photo.takenWhen)+' · '+escape(photo.author)
        +'<br>'+link(photo.licenseUrl,photo.license)+'</bdi><p>'+escape(row.evidence)+'</p>'
        +'<bdi><small>'+escape(row.fullSha256)+'</small></bdi><br>'
        +(archiveOnly.has(row.context)?'<small>للمعرض فقط</small>':''));
}
const updated=inventory.localities.map(row=>{
    const candidates=batch.get(row.id)??[];
    const historicalReplacement=row.historicalStatus==='DEPOPULATED' && row.selectedCover?.context==='SURVIVING_SITE'
        ? candidates.find(item=>item.context==='HISTORICAL_PHOTOGRAPH'
            && Number(item.photo.takenWhen?.match(/\d{4}/)?.[0])<1948) : null;
    const proposed=historicalReplacement ?? (row.selectedCover?null:candidates.find(item=>!archiveOnly.has(item.context))) ?? null;
    return {...row,phase2Indexed:checked.has(row.id),phase2Candidates:candidates,proposed};
});
const affected=updated.filter(row=>batch.has(row.id));
const profiles=affected.map(row=>{
    if(row.proposed) {
        const visible=card(stagedImage(row.proposed),row.ar,'غلاف مقترح · '+escape(row.proposed.photo.takenWhen));
        const old=row.selectedCover;
        return old ? visible+card(image(readFileSync(join('src/main/resources/static/images',old.image)),old.captionOriginal??row.ar),
            row.ar,'الصورة الحالية تبقى في المعرض · '+escape(old.date??'التاريخ غير معروف')) : visible;
    }
    if(row.selectedCover) {
        const old=row.selectedCover;
        return card(image(readFileSync(join('src/main/resources/static/images',old.image)),old.captionOriginal??row.ar),
            row.ar,'الغلاف الحالي محفوظ · '+escape(old.date??'التاريخ غير معروف'));
    }
    return card('<div class="missing">لم تتوفر صورة غلاف موثّقة بعد</div>',row.ar,'المعرض فقط');
});
const summary='معاينة للمراجعة المستقلة · '+manifest.staged.length+' صورة لـ'+affected.length+' تجمعات';
const html='<!doctype html><html lang="ar" dir="rtl"><meta charset="utf-8"><meta name="viewport" content="width=device-width">'
    +'<title>قريتي · المرحلة الثانية</title><style>'
    +'body{margin:0;background:#f5f0e6;color:#283c2d;font:16px system-ui}main{padding:24px;max-width:1440px;margin:auto}'
    +'.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,250px),1fr));gap:14px}'
    +'figure{margin:0;background:#fffaf0;border:1px solid #ddcfb3;border-radius:10px;overflow:hidden}'
    +'img,.missing{display:block;width:100%;aspect-ratio:4/3;object-fit:contain;background:#e8e2d1}.missing{display:grid;place-items:center}'
    +'figcaption{padding:12px;overflow-wrap:anywhere}a{color:#283c2d}section{margin-block:1rem 2rem}</style>'
    +'<main><h1>قريتي · صور التجمعات</h1><p>'+escape(summary)
    +'</p><p>الصور الجديدة مسوّدة تنتظر قرار المراجع.</p><section id="covers"><h2>الأغلفة في التجمعات المتأثرة</h2><div class="grid">'
    +profiles.join('')+'</div></section><section id="candidates"><h2>الصور المرشحة وأدلة الإسناد</h2><div class="grid">'
    +manifest.staged.map(candidateCard).join('')+'</div></section></main></html>';
writeFileSync(join(out,'phase2-contact-sheet.html'),html);
writeFileSync(join(out,'phase2-inventory.json'),JSON.stringify({
    baseline:inventory.baseline,scanned:updated.length,phase2Indexed:checked.size,affected:affected.length,
    proposedCovers:updated.filter(row=>row.proposed).length,
    newlyCovered:updated.filter(row=>row.proposed && !row.selectedCover).length,localities:updated
},null,2)+'\n');
console.log(summary,manifest.reviewSha256);
