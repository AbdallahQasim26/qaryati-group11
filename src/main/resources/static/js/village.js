'use strict';
const {element, formatNumber, governorateLabel, favoriteButton, sourceNode} = Qaryati;
const LONG_DESCRIPTION = 240;
const NO_HISTORY = 'لا تتوفر أحداث تاريخية موثقة لهذا التجمع حاليًا';

function sourceLink(parent, title, url) {
    if (!title) return;
    const line = sourceNode(title, url);
    line.classList.add('source-line');
    parent.append(line);
}
function optionalText(parent, text) {
    if (text) parent.append(element('p', text));
}
function section(id, title, items, render) {
    const node = element('section'); node.className = 'card profile-section'; node.id = id; node.append(element('h2', title));
    if (!items?.length) { const p = element('p', 'لا تتوفر معلومات موثقة في هذا القسم حاليًا.'); p.className = 'empty'; node.append(p); }
    for (const item of items || []) {
        const article = element('article'); render(article, item); node.append(article);
    }
    document.getElementById('sections').append(node);
}
function renderFacts(data) {
    const latest = [...(data.population ?? [])].sort((a, b) => b.referenceYear - a.referenceYear)[0];
    const located = data.latitude != null && data.longitude != null;
    const facts = document.getElementById('profileFacts');
    const fact = (label, value, note) => {
        const definition = element('dd', value);
        if (note) definition.append(' ', element('small', note));
        const group = element('div');
        group.append(element('dt', label), definition);
        facts.append(group);
    };
    fact('أحدث رقم للسكان', latest ? formatNumber(latest.populationCount) : 'غير متوفر', latest ? 'سنة ' + latest.referenceYear : '');
    fact('نوع التجمع',Qaryati.localityTypeLabel(data.localityType));
    fact('الحالة التاريخية',Qaryati.historicalStatusLabel(data.historicalStatus));
    fact('الموقع', located && Qaryati.locationVerified(data) ? 'موثق على الخريطة' : 'غير موثق بعد');
    if (data.verifiedOn) fact('آخر تحقق من الهوية',data.verifiedOn);
    fact('الأحداث التاريخية', formatNumber(data.history?.length ?? 0));
    fact('المراجع', formatNumber(data.sources?.length ?? 0));
}
function renderSectionNav() {
    const links = [...document.querySelectorAll('#profile .profile-section')].map(node => {
        const row = element('li');
        const anchor = element('a', node.querySelector('h2').textContent);
        anchor.href = '#' + node.id;
        row.append(anchor);
        return row;
    });
    document.getElementById('sectionNav').replaceChildren(...links);
}
function renderPopulation(records) {
    const container = document.getElementById('populationRecords');
    if (!records?.length) { container.replaceChildren(element('p', 'لا تتوفر معلومات موثقة في هذا القسم حاليًا.', 'empty')); return; }
    const list = element('ul', '', 'population-list');
    for (const item of records) {
        const row = element('li', '', 'population-row');
        const body = element('div');
        body.append(element('h3', formatNumber(item.populationCount) + ' نسمة'));
        body.append(element('p',Qaryati.populationTypeLabel(item.observationType)));
        optionalText(body, item.notes);
        sourceLink(body, item.sourceTitle, item.sourceUrl);
        row.append(element('span', String(item.referenceYear), 'population-year'), body);
        list.append(row);
    }
    container.replaceChildren(list);
}
function renderLocation(data) {
    const info = document.getElementById('locationInfo');
    if (data.locationDescription) info.append(element('p', data.locationDescription));
    if (data.latitude != null && data.longitude != null) {
        const point = element('p');
        point.append('الإحداثيات: ', element('span', `${data.latitude}, ${data.longitude}`, 'ltr-value'));
        const onMap = element('a', 'عرض التجمع على الخريطة', 'btn secondary');
        onMap.href = '/map.html?village=' + encodeURIComponent(data.id);
        info.append(point, onMap);
        if (!Qaryati.locationVerified(data)) info.append(element('p','هذه إحداثيات مسجلة تحتاج إلى تحقق من مصدرها قبل عرض علامة على الخريطة.','notice'));
        if (data.locationSource) sourceLink(info, data.locationSource.title, data.locationSource.url);
        info.append(element('p', 'تمثل الإحداثيات نقطة مركز التجمع، لا حدودها.', 'field-hint'));
    } else {
        info.append(element('p', 'لم يتوفر موقع موثق لهذا التجمع على الخريطة بعد، ولا يُقدَّر لها موقع.', 'empty'));
    }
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
    const located = data.latitude != null && data.longitude != null;
    actions.append(favoriteButton(data));
    if (located) actions.append(link('حدّد موقعها على الخريطة', '/map.html?village=' + id, 'btn outline'));
    actions.append(link('قارن مع تجمع أخرى', '/compare.html?a=' + id, 'btn outline'));
    // Anyone logged out may hold an editor account, so the link hides only from those known not to.
    const propose = link('اقترح تعديلًا', `/review.html?village=${id}#editorSection`, 'btn outline');
    const showPropose = () => {
        const role = Qaryati.auth.cached()?.role;
        propose.hidden = Boolean(role) && !['VISITOR', 'EDITOR', 'VERIFIER', 'ADMIN'].includes(role);
    };
    showPropose();
    document.addEventListener('qaryati:auth', showPropose);
    actions.append(propose);
}
function renderBackLink() {
    try {
        const last = sessionStorage.getItem('qaryati.lastSearch');
        if (last?.startsWith('/villages.html')) {
            const back = document.getElementById('backToResults');
            back.href = last;
            back.textContent = last.includes('?') ? 'العودة إلى نتائج البحث' : 'العودة إلى دليل التجمعات';
        }
    } catch { /* The link keeps opening the full directory. */ }
}

async function loadProfile() {
    const message = document.getElementById('message');
    const fail = text => { const box = element('p', text, 'state error'); message.replaceChildren(box); };
    const id = new URLSearchParams(location.search).get('id');
    if (!id || !/^[1-9]\d*$/.test(id)) { fail('رقم التجمع غير صالح. اختر تجمع من دليل التجمعات.'); return; }
    try {
        const response = await fetch('/api/v1/villages/' + encodeURIComponent(id) + '/profile');
        if (!response.ok) throw Error(response.status === 404 ? 'التجمع غير موجود.' : 'تعذر تحميل معلومات التجمع. حاول مرة أخرى.');
        const data = await response.json();
        document.title = data.nameAr + ' | قريتي'; document.getElementById('villageName').textContent = data.nameAr;
        document.getElementById('villageGovernorate').textContent = Qaryati.regionLabel(data);
        if (data.nameEn) { const english = document.getElementById('villageEnglish'); english.textContent = data.nameEn; english.hidden = false; }
        Qaryati.recent.add(data);
        renderFacts(data);
        if (data.localitySources?.classification) {
            const group=element('div'), definition=element('dd');
            sourceLink(definition,data.localitySources.classification.title,data.localitySources.classification.url);
            group.append(element('dt','مصدر التصنيف'),definition); document.getElementById('profileFacts').append(group);
        }
        renderActions(data);
        document.getElementById('heroDetails').hidden = false;
        const summary = document.getElementById('summary');
        for (const [label, value] of [['الاسم العربي', data.nameAr], ['الاسم الإنجليزي', data.nameEn], ['نوع التجمع',Qaryati.localityTypeLabel(data.localityType)], ['الحالة التاريخية',Qaryati.historicalStatusLabel(data.historicalStatus)], ['المنطقة', Qaryati.regionLabel(data)], ['أصل التسمية', data.nameOrigin]]) {
            summary.append(element('dt', label), element('dd', value ?? 'غير متوفر'));
        }
        renderLocation(data);
        renderTimeline(data.history);
        renderPopulation(data.population);
        const kinds = {CURRENT:'حالي',FORMER:'سابق',ALTERNATIVE:'بديل',TRANSLITERATION:'كتابة صوتية'};
        section('names', 'أسماء التجمع', data.names, (node, item) => { node.append(element('p', `${item.name} — ${kinds[item.nameKind] || item.nameKind}`)); sourceLink(node,item.sourceTitle,item.sourceUrl); });
        section('landmarks', 'المعالم', data.landmarks, (node, item) => {
            node.append(element('h3', item.name), element('span', item.category, 'category')); optionalText(node, item.description); sourceLink(node, item.sourceTitle, item.sourceUrl);
        });
        section('agriculture', 'الزراعة', data.agriculture, (node, item) => {
            node.append(element('h3', item.itemName)); optionalText(node, item.description); sourceLink(node, item.sourceTitle, item.sourceUrl);
        });
        section('facilities', 'المرافق والخدمات', data.facilities, (node, item) => {
            node.append(element('h3', item.facilityName), element('span', item.facilityType, 'category')); optionalText(node, item.description); sourceLink(node, item.sourceTitle, item.sourceUrl);
        });
        section('references', 'المصادر والمراجع', data.sources, (node, item) => {
            sourceLink(node, item.title, item.url); optionalText(node, item.publisher); optionalText(node, item.referenceNote);
        });
        renderSectionNav();
        message.replaceChildren(); document.getElementById('profile').hidden = false;
    } catch (error) { fail(error.message); }
}
renderBackLink();
loadProfile();
