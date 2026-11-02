(() => {
    'use strict';
    const {el, link, json, sourceLink, missing, governorateLabel} = Qaryati;
    const $ = id => document.getElementById(id);
    let controller, choicesLoaded = false;
    const text = value => value === null || value === undefined || value === '' ? missing : String(value);
    function resetResult() {
        controller?.abort(); $('comparison').hidden = true; $('comparison').replaceChildren(); $('comparison').setAttribute('aria-busy', 'false');
        $('compareNow').disabled = !choicesLoaded; $('message').classList.remove('error');
    }
    async function loadChoices() {
        choicesLoaded = false; $('compareNow').disabled = true; $('retry').hidden = true;
        $('firstVillage').disabled = true; $('secondVillage').disabled = true;
        $('message').textContent = 'جارٍ تحميل خيارات القرى…'; $('message').classList.remove('error');
        try {
            const data = await json('/api/v1/villages/map');
            for (const id of ['firstVillage', 'secondVillage']) {
                $(id).replaceChildren(el('option', id === 'firstVillage' ? 'اختر القرية الأولى' : 'اختر القرية الثانية')); $(id).firstChild.value = '';
                for (const village of [...data.villages].sort((a,b) => a.nameAr.localeCompare(b.nameAr, 'ar'))) {
                    const option = el('option', `${village.nameAr} — ${governorateLabel(village.governorate)}${village.nameEn ? ' — ' + village.nameEn : ''}`);
                    option.value = String(village.id); $(id).append(option);
                }
                $(id).disabled = false;
            }
            choicesLoaded = data.villages.length > 0; $('compareNow').disabled = !choicesLoaded;
            const params = new URLSearchParams(location.search);
            for (const [key, id] of [['first','firstVillage'],['second','secondVillage']]) {
                const value = params.get(key); if (value && [...$(id).options].some(o => o.value === value)) $(id).value = value;
            }
            $('message').textContent = data.villages.length ? 'اختر قريتين مختلفتين لبدء المقارنة.' : 'لا توجد قرى مسجلة للمقارنة حاليًا.';
            if ($('firstVillage').value && $('secondVillage').value) compare();
        } catch (error) { $('message').textContent = error.message; $('message').classList.add('error'); $('retry').hidden = false; }
    }
    function records(cell, items, render) {
        if (!items?.length) { cell.append(el('p', missing, 'empty')); return; }
        for (const item of items) { const article = el('article'); render(article, item); cell.append(article); }
    }
    function description(parent, value) {
        if (!value) { parent.append(el('p', missing, 'empty')); return; }
        if (value.length > 260) { const details = el('details'); details.append(el('summary', 'عرض الوصف الكامل'), el('p', value, 'description')); parent.append(details); }
        else parent.append(el('p', value, 'description'));
    }
    function renderComparison(profiles) {
        const table = el('table'); table.append(el('caption', 'مقارنة المعلومات المسجلة للقرى المختارة'));
        const head = el('thead'), row = el('tr'), field = el('th', 'المعلومات'); field.scope = 'col'; row.append(field);
        for (const village of profiles) {
            const th = el('th'); th.scope = 'col'; const actions = el('div', '', 'actions');
            actions.append(link('الملف الكامل', '/village.html?id=' + encodeURIComponent(village.id), 'button'));
            if (village.latitude != null && village.longitude != null) actions.append(link('على الخريطة', '/map.html?village=' + encodeURIComponent(village.id), 'button secondary'));
            th.append(el('h2', village.nameAr), actions); row.append(th);
        }
        head.append(row); table.append(head); const body = el('tbody');
        const fields = [
            ['الاسم العربي', (cell, v) => cell.append(el('p', text(v.nameAr)))],
            ['الاسم الإنجليزي', (cell, v) => { const p = el('p', text(v.nameEn)); p.dir = 'auto'; cell.append(p); }],
            ['المحافظة', (cell, v) => cell.append(el('p', governorateLabel(v.governorate)))],
            ['الأسماء البديلة', (cell, v) => records(cell, v.names?.filter(n => n.nameKind !== 'CURRENT'), (node, n) => node.append(el('p', n.name)))],
            ['الموقع الجغرافي', (cell, v) => {
                cell.append(el('p', text(v.locationDescription)));
                if (v.latitude != null && v.longitude != null) {
                    const p = el('p', `${v.latitude}, ${v.longitude}`); p.dir = 'ltr'; cell.append(p);
                    if (v.locationSource) sourceLink(cell, v.locationSource.title, v.locationSource.url);
                    else cell.append(el('p', 'لا يوجد مصدر مسجل للإحداثيات.', 'muted'));
                } else cell.append(el('p', missing, 'empty'));
            }],
            ['السكان حسب السنة', (cell, v) => records(cell, v.population, (node, item) => {
                node.append(el('h3', `سنة ${item.referenceYear}: ${Number(item.populationCount).toLocaleString('ar')} نسمة`));
                if (item.notes) node.append(el('p', item.notes)); sourceLink(node, item.sourceTitle, item.sourceUrl);
            })],
            ['المعلومات التاريخية', (cell, v) => records(cell, [...(v.history || [])].sort((a,b) => (a.eventYear ?? Infinity) - (b.eventYear ?? Infinity)), (node, item) => {
                node.append(el('h3', `${item.eventYear ?? 'غير مؤرخ'} — ${item.title}`)); description(node, item.description); sourceLink(node, item.sourceTitle, item.sourceUrl);
            })],
            ['المعالم', (cell, v) => records(cell, v.landmarks, (node, item) => { node.append(el('h3', item.name), el('p', item.category)); description(node, item.description); sourceLink(node, item.sourceTitle, item.sourceUrl); })],
            ['الزراعة', (cell, v) => records(cell, v.agriculture, (node, item) => { node.append(el('h3', item.itemName)); description(node, item.description); sourceLink(node, item.sourceTitle, item.sourceUrl); })],
            ['المرافق والخدمات', (cell, v) => records(cell, v.facilities, (node, item) => { node.append(el('h3', item.facilityName), el('p', item.facilityType)); description(node, item.description); sourceLink(node, item.sourceTitle, item.sourceUrl); })],
            ['المصادر والمراجع', (cell, v) => records(cell, v.sources, (node, item) => { sourceLink(node, item.title, item.url); if (item.publisher) node.append(el('p', item.publisher)); if (item.referenceNote) node.append(el('p', item.referenceNote)); })]
        ];
        for (const [label, render] of fields) {
            const tr = el('tr'), th = el('th', label); th.scope = 'row'; tr.append(th);
            for (const profile of profiles) { const cell = el('td'); render(cell, profile); tr.append(cell); }
            body.append(tr);
        }
        table.append(body); $('comparison').replaceChildren(table); $('comparison').hidden = false;
    }
    async function compare() {
        resetResult();
        const first = $('firstVillage').value, second = $('secondVillage').value;
        if (!first || !second) { $('message').textContent = 'اختر القرية الأولى والقرية الثانية.'; return; }
        if (first === second) { $('message').textContent = 'لا يمكن مقارنة القرية بنفسها. اختر قريتين مختلفتين.'; $('message').classList.add('error'); return; }
        const request = new AbortController(); controller = request;
        $('compareNow').disabled = true; $('comparison').setAttribute('aria-busy', 'true'); $('message').textContent = 'جارٍ تحميل المقارنة…';
        try {
            const profiles = await Promise.all([first, second].map(id => json('/api/v1/villages/' + encodeURIComponent(id) + '/profile', {signal:request.signal})));
            if (request.signal.aborted) return;
            renderComparison(profiles); $('message').textContent = 'اكتملت المقارنة. تظهر سنوات السكان بجانب كل سجل.';
            history.replaceState(null, '', '/compare.html?' + new URLSearchParams({first,second}));
        } catch (error) {
            if (error.name !== 'AbortError') { $('message').textContent = error.message; $('message').classList.add('error'); }
        } finally { if (controller === request) { $('compareNow').disabled = false; $('comparison').setAttribute('aria-busy', 'false'); } }
    }
    $('compareForm').addEventListener('submit', event => { event.preventDefault(); compare(); });
    for (const id of ['firstVillage', 'secondVillage']) $(id).addEventListener('change', () => { resetResult(); $('message').textContent = 'اضغط قارن الآن لعرض الاختيار الجديد.'; });
    $('resetCompare').addEventListener('click', () => { resetResult(); $('firstVillage').value = ''; $('secondVillage').value = ''; $('message').textContent = 'اختر قريتين مختلفتين لبدء المقارنة.'; history.replaceState(null, '', '/compare.html'); });
    $('retry').addEventListener('click', loadChoices); loadChoices();
})();
