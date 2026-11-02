'use strict';
const element = (tag, text) => { const node = document.createElement(tag); node.textContent = text ?? ''; return node; };
function sourceLink(parent, title, url) {
    if (!title) return;
    const line = element('p', 'المصدر: ' + title);
    try {
        const parsed = new URL(url);
        if (['https:', 'http:'].includes(parsed.protocol)) {
            const link = element('a', title);
            link.dir = 'auto'; link.href = parsed.href; link.target = '_blank'; link.rel = 'noopener noreferrer';
            line.replaceChildren(document.createTextNode('المصدر: '), link);
        }
    } catch { /* An absent or unsafe citation remains plain text. */ }
    parent.append(line);
}
function section(title, items, render) {
    const node = element('section'); node.className = 'card'; node.append(element('h2', title));
    if (!items?.length) { const p = element('p', 'لا تتوفر معلومات موثقة في هذا القسم حاليًا.'); p.className = 'empty'; node.append(p); }
    for (const item of items || []) {
        const article = element('article'); render(article, item); node.append(article);
    }
    document.getElementById('sections').append(node);
}
function timeline(events) {
    const section = element('section'); section.className = 'card timeline-section';
    section.id = 'historyTimeline'; section.append(element('h2', 'الخط الزمني لتاريخ القرية'));
    if (!events?.length) section.append(Object.assign(element('p', 'لا تتوفر أحداث تاريخية موثقة لهذه القرية حاليًا'), {className:'empty'}));
    else {
        section.append(Object.assign(element('p', 'الأحداث المؤرخة مرتبة من الأقدم إلى الأحدث، تليها الأحداث غير المؤرخة. السنة هي أدق تاريخ متوفر في السجل.'), {className:'muted'}));
        const list = element('ol'); list.className = 'timeline';
        const ordered = [...events].sort((a,b) => {
            if (a.eventYear == null) return b.eventYear == null ? a.id - b.id : 1;
            if (b.eventYear == null) return -1;
            return a.eventYear - b.eventYear || a.id - b.id;
        });
        for (const event of ordered) {
            const item = element('li'), year = element('span', event.eventYear == null ? 'التاريخ غير محدد' : event.eventYear < 0 ? `${Math.abs(event.eventYear)} ق.م.` : `سنة ${event.eventYear}`);
            year.className = 'event-year'; item.dataset.eventYear = event.eventYear ?? '';
            item.append(year, element('h3', event.title));
            if (event.description?.length > 280) {
                item.append(element('p', event.description.slice(0, 220) + '…'));
                const details = element('details'); details.append(element('summary', 'قراءة الوصف الكامل'), element('p', event.description)); item.append(details);
            } else item.append(element('p', event.description || 'لا يتوفر وصف موثق لهذا الحدث.'));
            sourceLink(item, event.sourceTitle, event.sourceUrl); list.append(item);
        }
        section.append(list);
    }
    document.getElementById('sections').append(section);
}
async function loadProfile() {
    const message = document.getElementById('message');
    const id = new URLSearchParams(location.search).get('id');
    if (!id || !/^[1-9]\d*$/.test(id)) { message.textContent = 'رقم القرية غير صالح. اختر قرية من الصفحة الرئيسية.'; return; }
    try {
        const response = await fetch('/api/v1/villages/' + encodeURIComponent(id) + '/profile');
        if (!response.ok) throw Error(response.status === 404 ? 'القرية غير موجودة.' : 'تعذر تحميل معلومات القرية. حاول مرة أخرى.');
        const data = await response.json();
        document.title = data.nameAr + ' | قريتي'; document.getElementById('villageName').textContent = data.nameAr;
        document.getElementById('profileActions').append(Qaryati.favorites.button(data.id, data.nameAr), Qaryati.link('قارن هذه القرية', '/compare.html?first=' + encodeURIComponent(data.id), 'button secondary'));
        const summary = document.getElementById('summary');
        for (const [label, value] of [['الاسم الإنجليزي', data.nameEn], ['المحافظة', data.governorate],
            ['وصف الموقع', data.locationDescription], ['أصل التسمية', data.nameOrigin],
            ['خط العرض', data.latitude], ['خط الطول', data.longitude]]) {
            summary.append(element('dt', label), element('dd', value ?? 'غير متوفر'));
        }
        const locationInfo = document.getElementById('locationInfo');
        if (data.latitude != null && data.longitude != null) {
            const onMap = element('a', 'عرض القرية على الخريطة');
            onMap.href = '/map.html?village=' + encodeURIComponent(data.id);
            const line = element('p'); line.append(onMap); locationInfo.append(line);
            if (data.locationSource) sourceLink(locationInfo, data.locationSource.title, data.locationSource.url);
        } else {
            const none = element('p', 'لم يتوفر موقع موثق لهذه القرية على الخريطة بعد.'); none.className = 'empty'; locationInfo.append(none);
        }
        const kinds = {CURRENT:'حالي',FORMER:'سابق',ALTERNATIVE:'بديل',TRANSLITERATION:'كتابة صوتية'};
        section('أسماء القرية', data.names, (node, item) => node.append(element('p', `${item.name} — ${kinds[item.nameKind] || item.nameKind}`)));
        section('السكان', data.population, (node, item) => {
            node.append(element('h3', `${item.referenceYear}: ${item.populationCount.toLocaleString('ar')} نسمة`), element('p', item.notes));
            sourceLink(node, item.sourceTitle, item.sourceUrl);
        });
        timeline(data.history);
        section('المعالم', data.landmarks, (node, item) => {
            node.append(element('h3', item.name), element('p', item.category), element('p', item.description)); sourceLink(node, item.sourceTitle, item.sourceUrl);
        });
        section('الزراعة', data.agriculture, (node, item) => {
            node.append(element('h3', item.itemName), element('p', item.description)); sourceLink(node, item.sourceTitle, item.sourceUrl);
        });
        section('المرافق', data.facilities, (node, item) => {
            node.append(element('h3', item.facilityName), element('p', item.facilityType), element('p', item.description)); sourceLink(node, item.sourceTitle, item.sourceUrl);
        });
        section('المراجع', data.sources, (node, item) => {
            sourceLink(node, item.title, item.url); node.append(element('p', item.publisher), element('p', item.referenceNote));
        });
        message.textContent = ''; document.getElementById('profile').hidden = false;
    } catch (error) { message.textContent = error.message; message.classList.add('error'); }
}
loadProfile();
