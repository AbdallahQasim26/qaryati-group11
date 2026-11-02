'use strict';
const {element, formatNumber, governorateLabel, favoriteButton, sourceNode} = Qaryati;
const LONG_DESCRIPTION = 240;
const NO_HISTORY = 'لا تتوفر أحداث تاريخية موثقة لهذه القرية حاليًا';

function sourceLink(parent, title, url) {
    if (title) parent.append(sourceNode(title, url));
}
function section(title, items, render) {
    const node = element('section'); node.className = 'card'; node.append(element('h2', title));
    if (!items?.length) { const p = element('p', 'لا تتوفر معلومات موثقة في هذا القسم حاليًا.'); p.className = 'empty'; node.append(p); }
    for (const item of items || []) {
        const article = element('article'); render(article, item); node.append(article);
    }
    document.getElementById('sections').append(node);
}

/** Only the year is stored, so that is all a timeline entry may claim. */
const yearLabel = year => year < 0 ? `${Math.abs(year)} ق.م` : String(year);

function timelineEntry(event, index) {
    const undated = event.eventYear == null;
    const entry = element('li', '', undated ? 'undated' : '');
    entry.dataset.eventYear = event.eventYear ?? '';
    entry.append(element('span', undated ? 'تاريخ غير محدد' : yearLabel(event.eventYear), 'timeline-year'), element('h3', event.title));
    if (event.description) {
        const text = element('p', event.description);
        entry.append(text);
        if (event.description.length > LONG_DESCRIPTION) {
            text.id = 'timeline-text-' + index;
            text.classList.add('clamped');
            const more = element('button', 'عرض المزيد', 'more');
            more.type = 'button';
            more.setAttribute('aria-expanded', 'false');
            more.setAttribute('aria-controls', text.id);
            more.addEventListener('click', () => {
                const open = text.classList.toggle('clamped') === false;
                more.setAttribute('aria-expanded', String(open));
                more.textContent = open ? 'عرض أقل' : 'عرض المزيد';
            });
            entry.append(more);
        }
    }
    if (event.sourceTitle) {
        const source = sourceNode(event.sourceTitle, event.sourceUrl);
        source.className = 'timeline-source';
        entry.append(source);
    }
    return entry;
}

function renderTimeline(events) {
    const container = document.getElementById('timeline');
    const order = document.getElementById('timelineOrder');
    if (!events?.length) {
        container.replaceChildren(element('p', NO_HISTORY, 'empty'));
        return;
    }
    const dated = events.filter(event => event.eventYear != null).sort((a, b) => a.eventYear - b.eventYear || a.id - b.id);
    // Undated events stay apart at the end, because their position would imply a date.
    const undated = events.filter(event => event.eventYear == null).sort((a, b) => a.id - b.id);
    let newestFirst = false;
    const draw = () => {
        const list = element('ol', '', 'timeline');
        const ordered = newestFirst ? [...dated].reverse() : dated;
        list.append(...[...ordered, ...undated].map(timelineEntry));
        container.replaceChildren(list);
        order.textContent = newestFirst ? 'عرض الأقدم أولًا' : 'عرض الأحدث أولًا';
    };
    order.hidden = dated.length < 2;
    order.addEventListener('click', () => { newestFirst = !newestFirst; draw(); });
    draw();
}

function renderActions(data) {
    const actions = document.getElementById('actions');
    const link = (text, href, className) => { const a = element('a', text, className); a.href = href; return a; };
    const id = encodeURIComponent(data.id);
    actions.append(favoriteButton(data), link('قارن مع قرية أخرى', '/compare.html?a=' + id, 'btn outline'),
        link('اقترح تعديلًا', `/review.html?village=${id}#editorSection`, 'btn outline'),
        link('العودة إلى دليل القرى', '/villages.html'));
}

async function loadProfile() {
    const message = document.getElementById('message');
    const fail = text => { const box = element('p', text, 'state error'); message.replaceChildren(box); };
    const id = new URLSearchParams(location.search).get('id');
    if (!id || !/^[1-9]\d*$/.test(id)) { fail('رقم القرية غير صالح. اختر قرية من دليل القرى.'); return; }
    try {
        const response = await fetch('/api/v1/villages/' + encodeURIComponent(id) + '/profile');
        if (!response.ok) throw Error(response.status === 404 ? 'القرية غير موجودة.' : 'تعذر تحميل معلومات القرية. حاول مرة أخرى.');
        const data = await response.json();
        document.title = data.nameAr + ' | قريتي'; document.getElementById('villageName').textContent = data.nameAr;
        renderActions(data);
        const summary = document.getElementById('summary');
        for (const [label, value] of [['الاسم الإنجليزي', data.nameEn], ['المحافظة', governorateLabel(data.governorate)],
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
        renderTimeline(data.history);
        const kinds = {CURRENT:'حالي',FORMER:'سابق',ALTERNATIVE:'بديل',TRANSLITERATION:'كتابة صوتية'};
        section('أسماء القرية', data.names, (node, item) => node.append(element('p', `${item.name} — ${kinds[item.nameKind] || item.nameKind}`)));
        section('السكان', data.population, (node, item) => {
            node.append(element('h3', `${item.referenceYear}: ${formatNumber(item.populationCount)} نسمة`), element('p', item.notes));
            sourceLink(node, item.sourceTitle, item.sourceUrl);
        });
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
        message.replaceChildren(); document.getElementById('profile').hidden = false;
    } catch (error) { fail(error.message); }
}
loadProfile();
