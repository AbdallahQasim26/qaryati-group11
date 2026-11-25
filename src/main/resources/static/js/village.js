'use strict';
const {element, formatNumber, favoriteButton, sourceNode} = Qaryati;
const $ = id => document.getElementById(id);
const LONG_DESCRIPTION = 240;
const NO_HISTORY = 'لا تتوفر أحداث تاريخية موثقة لهذا التجمع حاليًا';
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)').matches;

function sourceLink(parent, title, url) {
    if (!title) return;
    const line = sourceNode(title, url);
    line.classList.add('source-line');
    parent.append(line);
}
function optionalText(parent, text) {
    if (text) parent.append(element('p', text));
}
/** An honest gap: says what is missing and how it can be filled, instead of inventing content. */
function emptyState(title, text) {
    const box = element('div', '', 'empty-state');
    const mark = element('span', '؟', 'empty-mark');
    mark.setAttribute('aria-hidden', 'true');
    const body = element('div');
    body.append(element('strong', title), element('p', text));
    // Kept for existing pages and checks that look for an empty section.
    box.classList.add('empty');
    box.append(mark, body);
    return box;
}
const NOT_DOCUMENTED = 'لا تتوفر معلومات موثقة في هذا القسم حاليًا.';
const INVITE = 'إن كان لديك مصدر يوثّق ذلك، فيمكنك إرساله للمراجعة من زر المساهمة في آخر الصفحة.';

/** Fills one of the page's fixed sections with records, or with an empty state. */
function fill(id, items, render, {cards = false} = {}) {
    const node = $(id);
    if (!items?.length) { node.append(emptyState(NOT_DOCUMENTED, INVITE)); return false; }
    const holder = cards ? element('div', '', 'heritage-grid') : node;
    for (const item of items) {
        const article = element('article', '', cards ? 'heritage-card' : '');
        render(article, item);
        holder.append(article);
    }
    if (cards) node.append(holder);
    return true;
}

/* ---------- Hero ---------- */
function renderBadges(data) {
    const list = $('villageBadges');
    const pill = (text, kind) => { const item = element('li', text, 'pill on-dark ' + (kind || '')); list.append(item); };
    if (data.localityType) pill(Qaryati.localityTypeLabel(data.localityType));
    if (data.historicalStatus && data.historicalStatus !== 'UNKNOWN') pill(Qaryati.historicalStatusLabel(data.historicalStatus));
    const located = data.latitude != null && data.longitude != null;
    if (located && Qaryati.locationVerified(data)) pill('موقع موثّق', 'has-evidence');
    else pill(located ? 'موقع بانتظار التحقق' : 'الموقع غير موثّق');
    if (data.verifiedOn) pill('هوية متحقق منها في ' + data.verifiedOn);
}
function renderCover(data) {
    // The archive holds one licensed village photograph with an identified subject.
    if (data.nameAr !== 'بتير' || data.governorate !== 'Bethlehem') return;
    const photo = $('villagePhoto');
    photo.querySelector('img').src = '/images/battir-terraces.jpg';
    photo.hidden = false;
    photo.previousElementSibling.hidden = true;
}
function renderFacts(data) {
    const latest = [...(data.population ?? [])].sort((a, b) => b.referenceYear - a.referenceYear)[0];
    const located = data.latitude != null && data.longitude != null;
    const facts = $('profileFacts');
    const fact = (label, value, note) => {
        const definition = element('dd', value);
        if (note) definition.append(' ', element('small', note));
        const group = element('div');
        group.append(element('dt', label), definition);
        facts.append(group);
    };
    fact('أحدث رقم للسكان', latest ? formatNumber(latest.populationCount) : 'غير متوفر', latest ? 'سنة ' + latest.referenceYear : '');
    fact('نوع التجمع', Qaryati.localityTypeLabel(data.localityType));
    fact('الحالة التاريخية', Qaryati.historicalStatusLabel(data.historicalStatus));
    fact('الموقع', located && Qaryati.locationVerified(data) ? 'موثق على الخريطة' : 'غير موثق بعد');
    if (data.verifiedOn) fact('آخر تحقق من الهوية', data.verifiedOn);
    fact('الأحداث التاريخية', formatNumber(data.history?.length ?? 0));
    fact('المراجع', formatNumber(data.sources?.length ?? 0));
    if (data.localitySources?.classification) {
        const group = element('div'), definition = element('dd');
        sourceLink(definition, data.localitySources.classification.title, data.localitySources.classification.url);
        group.append(element('dt', 'مصدر التصنيف'), definition);
        facts.append(group);
    }
}
function renderActions(data) {
    const actions = $('actions');
    const link = (text, href, className) => { const a = element('a', text, className); a.href = href; return a; };
    const id = encodeURIComponent(data.id);
    const located = data.latitude != null && data.longitude != null;
    actions.append(favoriteButton(data));
    if (located) actions.append(link('حدّد موقعها على الخريطة', '/map.html?village=' + id, 'btn outline'));
    actions.append(link('قارن مع تجمع آخر', '/compare.html?a=' + id, 'btn outline'));
    // Anyone logged out may hold an editor account, so the link hides only from those known not to.
    const propose = link('اقترح تعديلًا', `/review.html?village=${id}#editorSection`, 'btn outline');
    const showPropose = () => {
        const role = Qaryati.auth.cached()?.role;
        propose.hidden = Boolean(role) && !['VISITOR', 'EDITOR', 'VERIFIER', 'ADMIN'].includes(role);
    };
    showPropose();
    document.addEventListener('qaryati:auth', showPropose);
    actions.append(propose);
    $('contributeLink').href = `/review.html?village=${id}#editorSection`;
    $('ctaName').textContent = data.nameAr;
}

/* ---------- Identity ---------- */
function renderIdentity(data) {
    const summary = $('summary');
    for (const [label, value] of [['الاسم العربي', data.nameAr], ['الاسم الإنجليزي', data.nameEn], ['نوع التجمع', Qaryati.localityTypeLabel(data.localityType)],
        ['الحالة التاريخية', Qaryati.historicalStatusLabel(data.historicalStatus)], ['المنطقة', Qaryati.regionLabel(data)], ['أصل التسمية', data.nameOrigin]]) {
        const group = element('div');
        group.append(element('dt', label), element('dd', value ?? 'غير متوفر'));
        summary.append(group);
    }
    const kinds = {CURRENT: 'حالي', FORMER: 'سابق', ALTERNATIVE: 'بديل', TRANSLITERATION: 'كتابة صوتية'};
    return fill('names', data.names, (node, item) => {
        node.append(element('p', `${item.name} — ${kinds[item.nameKind] || item.nameKind}`));
        sourceLink(node, item.sourceTitle, item.sourceUrl);
    });
}

/* ---------- History ---------- */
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
    const container = $('timeline');
    const order = $('timelineOrder');
    if (!events?.length) {
        container.replaceChildren(element('p', NO_HISTORY, 'empty'));
        return false;
    }
    const dated = events.filter(event => event.eventYear != null).sort((a, b) => a.eventYear - b.eventYear || a.id - b.id);
    const overview = $('historyOverview');
    if (dated.length > 1 && dated[0].eventYear !== dated.at(-1).eventYear) {
        const first = dated[0], last = dated.at(-1);
        overview.textContent = `يمتد سجل الأحداث المؤرخة من «${first.title}» (${yearLabel(first.eventYear)}) إلى «${last.title}» (${yearLabel(last.eventYear)}).`;
        overview.hidden = false;
    }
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
    return true;
}

/* ---------- Population ---------- */
function renderPopulation(records) {
    const container = $('populationRecords');
    if (!records?.length) { container.replaceChildren(emptyState(NOT_DOCUMENTED, INVITE)); return false; }
    const list = element('ul', '', 'population-list');
    for (const item of records) {
        const row = element('li', '', 'population-row');
        const body = element('div');
        body.append(element('h3', formatNumber(item.populationCount) + ' نسمة'));
        body.append(element('p', Qaryati.populationTypeLabel(item.observationType)));
        optionalText(body, item.notes);
        sourceLink(body, item.sourceTitle, item.sourceUrl);
        row.append(element('span', String(item.referenceYear), 'population-year'), body);
        list.append(row);
    }
    container.replaceChildren(list);
    renderPopulationChart(records);
    return true;
}

const SVG = 'http://www.w3.org/2000/svg';
function svg(tag, attributes = {}, text) {
    const node = document.createElementNS(SVG, tag);
    for (const [key, value] of Object.entries(attributes)) node.setAttribute(key, value);
    if (text !== undefined) node.textContent = text;
    return node;
}
/**
 * One column per published record, in year order, on an axis from zero. A chart appears only
 * when records come from at least two different years; the list beside it stays the full record.
 */
function renderPopulationChart(records) {
    const holder = $('populationChart');
    const sorted = [...records].sort((a, b) => a.referenceYear - b.referenceYear || a.id - b.id);
    if (new Set(sorted.map(item => item.referenceYear)).size < 2) { holder.hidden = true; return; }
    const width = 560, height = 260, left = 58, right = 12, top = 16, bottom = 34;
    const max = Math.max(1, ...sorted.map(item => item.populationCount));
    const rough = max / 4, power = 10 ** Math.floor(Math.log10(rough));
    const step = [1, 2, 2.5, 5, 10].map(n => n * power).find(n => n >= rough);
    const ticks = [];
    for (let tick = 0; ticks.length < 7; tick += step) { ticks.push(tick); if (tick >= max) break; }
    const yMax = ticks[ticks.length - 1];
    const y = value => top + (1 - value / yMax) * (height - top - bottom);
    const slot = (width - left - right) / sorted.length;
    const barWidth = Math.min(46, slot * .62);
    const chart = svg('svg', {viewBox: `0 0 ${width} ${height}`, class: 'pop-chart', role: 'img',
        'aria-label': `السجلات السكانية من ${sorted[0].referenceYear} إلى ${sorted[sorted.length - 1].referenceYear}. الأرقام كاملة في القائمة المجاورة.`});
    for (const tick of ticks) {
        chart.append(svg('line', {x1: left, x2: width - right, y1: y(tick), y2: y(tick), class: 'grid-line'}));
        chart.append(svg('text', {x: left - 8, y: y(tick) + 4, 'text-anchor': 'end'}, tick.toLocaleString('en')));
    }
    sorted.forEach((item, index) => {
        const x = left + slot * index + (slot - barWidth) / 2;
        const group = svg('g', {tabindex: '0'});
        group.append(svg('title', {}, `${item.referenceYear}: ${formatNumber(item.populationCount)} نسمة (${Qaryati.populationTypeLabel(item.observationType)})`));
        const estimated = item.observationType && item.observationType !== 'CENSUS';
        group.append(svg('rect', {x, y: y(item.populationCount), width: barWidth, height: Math.max(1, y(0) - y(item.populationCount)), rx: 3,
            class: 'bar' + (estimated ? ' estimate' : '')}));
        group.append(svg('text', {x: x + barWidth / 2, y: height - 12, 'text-anchor': 'middle'}, String(item.referenceYear)));
        chart.append(group);
    });
    const legend = element('ul', '', 'pop-legend');
    for (const [label, color] of [['تعداد', 'var(--chart)'], ['طرق أخرى أو غير مصنّفة', 'var(--chart-2)']]) {
        const row = element('li'), swatch = element('i');
        swatch.style.background = color;
        row.append(swatch, label);
        legend.append(row);
    }
    holder.replaceChildren(element('h3', 'السجلات السكانية حسب السنة'), chart, legend,
        element('p', 'كل عمود سجلٌّ منشور واحد. قد تختلف طرق العدّ بين السنوات.', 'chart-caption'));
    holder.hidden = false;
}

/* ---------- Heritage and economy ---------- */
function renderHeritage(data) {
    return fill('landmarks', data.landmarks, (node, item) => {
        node.append(element('h3', item.name), element('span', item.category, 'category'));
        optionalText(node, item.description);
        sourceLink(node, item.sourceTitle, item.sourceUrl);
    }, {cards: true});
}
function renderEconomy(data) {
    const farming = fill('agriculture', data.agriculture, (node, item) => {
        node.append(element('h3', item.itemName)); optionalText(node, item.description); sourceLink(node, item.sourceTitle, item.sourceUrl);
    });
    const services = fill('facilities', data.facilities, (node, item) => {
        node.append(element('h3', item.facilityName), element('span', item.facilityType, 'category')); optionalText(node, item.description); sourceLink(node, item.sourceTitle, item.sourceUrl);
    });
    return farming || services;
}

/* ---------- Geography ---------- */
function renderLocation(data) {
    const info = $('locationInfo');
    if (data.locationDescription) info.append(element('p', data.locationDescription));
    if (data.latitude != null && data.longitude != null) {
        const point = element('p');
        point.append('الإحداثيات: ', element('span', `${data.latitude}, ${data.longitude}`, 'ltr-value'));
        const onMap = element('a', 'عرض التجمع على الخريطة', 'btn secondary');
        onMap.href = '/map.html?village=' + encodeURIComponent(data.id);
        info.append(point, onMap);
        if (!Qaryati.locationVerified(data)) info.append(element('p', 'هذه إحداثيات مسجلة تحتاج إلى تحقق من مصدرها قبل عرض علامة على الخريطة.', 'notice'));
        if (data.locationSource) sourceLink(info, data.locationSource.title, data.locationSource.url);
        info.append(element('p', 'تمثل الإحداثيات نقطة مركز التجمع، لا حدودها.', 'field-hint'));
        if (Qaryati.locationVerified(data)) prepareMiniMap(data);
        return true;
    }
    info.append(element('p', 'لم يتوفر موقع موثق لهذا التجمع على الخريطة بعد، ولا يُقدَّر لها موقع.', 'empty'));
    return Boolean(data.locationDescription);
}

/** The base map is heavy, so its libraries load only when the reader reaches this chapter. */
function prepareMiniMap(data) {
    const frame = $('miniMapFrame');
    frame.hidden = false;
    const start = () => loadMiniMap(data).catch(() => {
        $('miniMapNote').textContent = 'تعذر تشغيل الخريطة هنا. يمكنك فتح الموقع في صفحة الخريطة.';
    });
    if (!('IntersectionObserver' in window)) { start(); return; }
    const watcher = new IntersectionObserver(entries => {
        if (!entries.some(entry => entry.isIntersecting)) return;
        watcher.disconnect();
        start();
    }, {rootMargin: '300px'});
    watcher.observe(frame);
}
function loadAsset(tag, attributes) {
    return new Promise((resolve, reject) => {
        const node = document.createElement(tag);
        Object.assign(node, attributes);
        node.onload = resolve;
        node.onerror = reject;
        document.head.append(node);
    });
}
let miniMapLoading;
async function loadMiniMap(data) {
    miniMapLoading ??= (async () => {
        for (const href of ['/css/vendor/leaflet/leaflet.css', '/css/vendor/maplibre/maplibre-gl.css'])
            loadAsset('link', {rel: 'stylesheet', href});
        // Order matters: each library extends the one before it.
        for (const src of ['/js/vendor/leaflet/leaflet.js', '/js/vendor/maplibre/maplibre-gl.js', '/js/vendor/maplibre/leaflet-maplibre-gl.js', '/js/map-hidden-places.js', '/js/basemap.js'])
            await loadAsset('script', {src, async: false});
    })();
    await miniMapLoading;
    const note = $('miniMapNote');
    const position = [Number(data.latitude), Number(data.longitude)];
    const map = L.map('miniMap', {scrollWheelZoom: false, zoomControl: true}).setView(position, 12);
    const marker = L.circleMarker(position, {radius: 9, color: '#fffdf7', weight: 3, fillColor: '#9c482c', fillOpacity: 1}).addTo(map);
    marker.bindTooltip(data.nameAr, {permanent: true, direction: 'top', offset: [0, -10]});
    note.textContent = 'النقطة مركز التجمع كما سجّله المصدر. لاستكشاف ما حولها افتح صفحة الخريطة.';
    try {
        await QaryatiBasemap.add(map, {onTileError: () => { note.textContent = 'تعذر تحميل صور الخريطة الأساسية، وما زال موقع التجمع ظاهرًا.'; }});
    } catch {
        note.textContent = 'تعذر تحميل صور الخريطة الأساسية، وما زال موقع التجمع ظاهرًا.';
    }
}

/* ---------- Sources and verification ---------- */
function renderProvenance(data) {
    const list = $('provenance');
    const item = (label, value, link) => {
        const group = element('div'), definition = element('dd', value);
        if (link) sourceLink(definition, link.title, link.url);
        group.append(element('dt', label), definition);
        list.append(group);
    };
    item('التحقق من الهوية', data.verifiedOn ? 'تحقق في ' + data.verifiedOn : 'لم يُسجَّل تحقق بعد', data.localitySources?.identity);
    const located = data.latitude != null && data.longitude != null;
    item('الموقع', located ? (Qaryati.locationVerified(data) ? 'متحقق من مصدره' : 'بانتظار التحقق') : 'لا موقع موثقًا', data.locationSource);
    item('عدد المراجع', formatNumber(data.sources?.length ?? 0));
    for (const external of data.externalIds || []) {
        const group = element('div'), definition = element('dd');
        definition.append(element('span', external.value, 'ltr-value'));
        sourceLink(definition, external.sourceTitle, external.sourceUrl);
        group.append(element('dt', 'معرّف ' + external.provider), definition);
        list.append(group);
    }
    return fill('references', data.sources, (node, source) => {
        sourceLink(node, source.title, source.url); optionalText(node, source.publisher); optionalText(node, source.referenceNote);
    });
}

/* ---------- Route navigation ---------- */
function renderJourney(filled) {
    const chapters = [...document.querySelectorAll('[data-chapter]')];
    const links = chapters.map((chapter, index) => {
        const anchor = element('a');
        anchor.href = '#' + chapter.id;
        const step = element('span', String(index + 1), 'step');
        step.setAttribute('aria-hidden', 'true');
        anchor.append(step, element('span', chapter.querySelector('.chapter-head h2').textContent));
        if (!filled[chapter.id]) {
            anchor.classList.add('is-empty');
            anchor.setAttribute('title', 'لا تتوفر معلومات موثقة بعد');
        }
        const row = element('li');
        row.append(anchor);
        return row;
    });
    const strip = $('sectionNav');
    strip.replaceChildren(...links);
    let current, pendingFrame = 0;
    function update() {
        pendingFrame = 0;
        const position = Math.max(112, Math.min(220, innerHeight * .28));
        const index = chapters.findLastIndex(chapter => chapter.getBoundingClientRect().top <= position);
        const active = links[Math.max(0, index)].firstElementChild;
        if (current === active) return;
        current?.removeAttribute('aria-current');
        active.setAttribute('aria-current', 'true');
        current = active;
        if (strip.scrollWidth > strip.clientWidth && !strip.contains(document.activeElement)) {
            const item = active.getBoundingClientRect(), area = strip.getBoundingClientRect();
            strip.scrollBy({left: (item.left + item.right - area.left - area.right) / 2, behavior: reducedMotion ? 'auto' : 'smooth'});
        }
    }
    function scheduleUpdate() {
        if (!pendingFrame) pendingFrame = requestAnimationFrame(update);
    }
    addEventListener('scroll', scheduleUpdate, {passive: true});
    addEventListener('resize', scheduleUpdate);
    update();
}

/* ---------- Related villages ---------- */
async function renderRelated(data) {
    const section = $('related');
    let items = [], note = '';
    try {
        if (Qaryati.locationVerified(data)) {
            const nearby = await Qaryati.fetchJson(`/api/v1/villages/${encodeURIComponent(data.id)}/nearby?radiusKm=20`);
            items = nearby.villages.slice(0, 6).map(village => ({...village, hint: formatNumber(village.distanceKm) + ' كم (خط مستقيم)'}));
            note = 'تجمعات ذات موقع موثّق ضمن 20 كم من هذا الموقع.';
        }
        if (!items.length && data.governorate) {
            const page = await Qaryati.fetchJson('/api/v1/villages/search?size=7&governorate=' + encodeURIComponent(data.governorate));
            items = page.villages.filter(village => village.id !== data.id).slice(0, 6).map(village => ({...village, hint: Qaryati.localityTypeLabel(village.localityType)}));
            note = 'تجمعات أخرى مسجلة في ' + Qaryati.regionLabel(data) + '.';
        }
    } catch { return; /* A convenience only: the profile is complete without it. */ }
    if (!items.length) return;
    $('relatedNote').textContent = note;
    $('relatedList').replaceChildren(...items.map(village => {
        const link = element('a');
        link.href = '/village.html?id=' + encodeURIComponent(village.id);
        link.append(element('strong', village.nameAr));
        if (village.nameEn) { const english = element('span', village.nameEn); english.dir = 'ltr'; english.style.textAlign = 'right'; link.append(english); }
        link.append(element('span', village.hint));
        const row = element('li');
        row.append(link);
        return row;
    }));
    section.hidden = false;
}

function renderBackLink() {
    try {
        const last = sessionStorage.getItem('qaryati.lastSearch');
        if (last?.startsWith('/villages.html')) {
            const back = $('backToResults');
            back.href = last;
            back.textContent = last.includes('?') ? 'العودة إلى نتائج البحث' : 'العودة إلى دليل التجمعات';
        }
    } catch { /* The link keeps opening the full directory. */ }
}

async function loadProfile() {
    const message = $('message');
    const fail = text => { const box = element('p', text, 'state error'); message.replaceChildren(box); };
    const id = new URLSearchParams(location.search).get('id');
    if (!id || !/^[1-9]\d*$/.test(id)) { fail('رقم التجمع غير صالح. اختر تجمع من دليل التجمعات.'); return; }
    try {
        const response = await fetch('/api/v1/villages/' + encodeURIComponent(id) + '/profile');
        if (!response.ok) throw Error(response.status === 404 ? 'التجمع غير موجود.' : 'تعذر تحميل معلومات التجمع. حاول مرة أخرى.');
        const data = await response.json();
        document.title = data.nameAr + ' | درب القرية | قريتي';
        $('villageName').textContent = data.nameAr;
        $('crumbName').textContent = data.nameAr;
        $('villageGovernorate').textContent = Qaryati.regionLabel(data);
        if (data.nameEn) { const english = $('villageEnglish'); english.firstElementChild.textContent = data.nameEn; english.hidden = false; }
        Qaryati.recent.add(data);
        renderCover(data);
        renderBadges(data);
        renderFacts(data);
        renderActions(data);
        $('heroDetails').hidden = false;
        const filled = {
            'chapter-identity': renderIdentity(data) || true,
            'chapter-history': renderTimeline(data.history),
            'chapter-population': renderPopulation(data.population),
            'chapter-heritage': renderHeritage(data),
            'chapter-economy': renderEconomy(data),
            'chapter-geography': renderLocation(data),
            'chapter-sources': renderProvenance(data),
        };
        message.replaceChildren();
        $('profile').hidden = false;
        $('startJourney').hidden = false;
        renderJourney(filled);
        const chapterId = location.hash.slice(1);
        if (chapterId) document.getElementById(chapterId)?.scrollIntoView();
        renderRelated(data);
    } catch (error) { fail(error.message); }
}
renderBackLink();
loadProfile();
