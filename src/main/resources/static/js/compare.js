'use strict';
const {element, MISSING, formatNumber, governorateLabel, fetchJson, showState, sourceNode} = Qaryati;
const $ = id => document.getElementById(id);
const isId = value => /^[1-9]\d*$/.test(value ?? '');
let compareRequest;

function fillSelectors(villages) {
    for (const select of [$('first'), $('second')]) {
        for (const village of villages) {
            const option = element('option', village.nameEn ? `${village.nameAr} — ${village.nameEn}` : village.nameAr);
            option.value = village.id;
            select.append(option);
        }
    }
}

/** A village cannot be picked against itself, so the other list disables it. */
function syncSelectors() {
    for (const [select, other] of [[$('first'), $('second')], [$('second'), $('first')]]) {
        for (const option of select.options) option.disabled = option.value !== '' && option.value === other.value && option.value !== select.value;
    }
}

function rememberPair() {
    const params = new URLSearchParams();
    if ($('first').value) params.set('a', $('first').value);
    if ($('second').value) params.set('b', $('second').value);
    const query = params.toString();
    history.replaceState(null, '', '/compare.html' + (query ? '?' + query : ''));
}

function list(items) {
    const node = element('ul');
    for (const item of items) {
        const row = element('li');
        row.append(...(Array.isArray(item) ? item : [item]));
        node.append(row);
    }
    return node;
}

function withSource(title, sourceTitle, sourceUrl) {
    const parts = [element('span', title)];
    if (sourceTitle) parts.push(sourceNode(sourceTitle, sourceUrl));
    return parts;
}

const latestPopulation = village => [...village.population].sort((a, b) => b.referenceYear - a.referenceYear)[0] ?? null;

// Each row returns its cell content, or null for a documented absence.
const ROWS = [
    ['الاسم العربي', village => village.nameAr],
    ['الاسم الإنجليزي', village => {
        if (!village.nameEn) return null;
        const name = element('span', village.nameEn);
        name.dir = 'ltr';
        return name;
    }],
    ['المحافظة', village => governorateLabel(village.governorate)],
    ['الأسماء البديلة', village => {
        const others = village.names.filter(item => item.name !== village.nameAr && item.name !== village.nameEn);
        return others.length ? list(others.map(item => item.name)) : null;
    }],
    ['معلومات الموقع', village => {
        const parts = [];
        if (village.locationDescription) parts.push(element('p', village.locationDescription));
        if (village.latitude != null && village.longitude != null) {
            const point = element('p');
            point.append('الإحداثيات: ', element('span', `${village.latitude}, ${village.longitude}`, 'ltr-value'));
            parts.push(point);
            if (village.locationSource) parts.push(sourceNode(village.locationSource.title, village.locationSource.url));
        }
        return parts.length ? parts : null;
    }],
    ['أحدث سجل سكاني', village => {
        const latest = latestPopulation(village);
        if (!latest) return null;
        return [element('p', formatNumber(latest.populationCount) + ' نسمة'), ...(latest.sourceTitle ? [sourceNode(latest.sourceTitle, latest.sourceUrl)] : [])];
    }],
    ['سنة السجل السكاني', village => {
        const latest = latestPopulation(village);
        return latest ? element('span', String(latest.referenceYear)) : null;
    }],
    ['الأحداث التاريخية', village => village.history.length
        ? list(village.history.map(item => withSource((item.eventYear == null ? 'تاريخ غير محدد: ' : item.eventYear + ': ') + item.title, item.sourceTitle, item.sourceUrl)))
        : null],
    ['المعالم', village => village.landmarks.length ? list(village.landmarks.map(item => withSource(`${item.name} (${item.category})`, item.sourceTitle, item.sourceUrl))) : null],
    ['الزراعة', village => village.agriculture.length ? list(village.agriculture.map(item => withSource(item.itemName, item.sourceTitle, item.sourceUrl))) : null],
    ['المرافق', village => village.facilities.length ? list(village.facilities.map(item => withSource(`${item.facilityName} (${item.facilityType})`, item.sourceTitle, item.sourceUrl))) : null],
    ['المصادر', village => village.sources.length ? list(village.sources.map(item => [sourceNode(item.title, item.url, '')])) : null],
];

function headerCell(village) {
    const cell = element('th', '');
    cell.scope = 'col';
    cell.setAttribute('role', 'columnheader');
    const links = element('span', '', 'cell-links');
    const profile = element('a', 'الملف الكامل');
    profile.href = '/village.html?id=' + encodeURIComponent(village.id);
    links.append(profile);
    if (village.latitude != null && village.longitude != null) {
        const onMap = element('a', 'على الخريطة');
        onMap.href = '/map.html?village=' + encodeURIComponent(village.id);
        links.append(onMap);
    } else {
        links.append(element('span', 'لا يوجد موقع موثق', 'muted'));
    }
    cell.append(element('span', village.nameAr, 'column-title'), links);
    return cell;
}

function buildTable(first, second) {
    const table = element('table', '', 'compare-table');
    table.setAttribute('role', 'table'); // CSS grid on small screens would otherwise drop the table semantics.
    const head = element('thead');
    head.setAttribute('role', 'rowgroup');
    const headRow = element('tr');
    headRow.setAttribute('role', 'row');
    const corner = element('th', 'المعلومة');
    corner.scope = 'col';
    corner.setAttribute('role', 'columnheader');
    headRow.append(corner, headerCell(first), headerCell(second));
    head.append(headRow);
    const body = element('tbody');
    body.setAttribute('role', 'rowgroup');
    for (const [label, read] of ROWS) {
        const row = element('tr');
        row.setAttribute('role', 'row');
        const name = element('th', label);
        name.scope = 'row';
        name.setAttribute('role', 'rowheader');
        row.append(name);
        for (const village of [first, second]) {
            const cell = element('td');
            cell.setAttribute('role', 'cell');
            const content = read(village);
            if (content === null) { cell.textContent = MISSING; cell.className = 'missing'; }
            else cell.append(...(Array.isArray(content) ? content : [content]));
            row.append(cell);
        }
        body.append(row);
    }
    table.append(head, body);
    return table;
}

function renderYearNote(first, second) {
    const a = latestPopulation(first);
    const b = latestPopulation(second);
    const note = $('yearNote');
    note.hidden = !(a && b && a.referenceYear !== b.referenceYear);
    if (!note.hidden) note.textContent = `انتبه عند مقارنة السكان: سجل ${first.nameAr} من سنة ${a.referenceYear} وسجل ${second.nameAr} من سنة ${b.referenceYear}، فالرقمان ليسا من السنة نفسها ولا تصح مقارنتهما مباشرة.`;
}

function hideResults() {
    compareRequest?.abort();
    $('results').hidden = true;
    $('comparison').replaceChildren();
}

async function compare({moveFocus = true} = {}) {
    const a = $('first').value;
    const b = $('second').value;
    hideResults();
    rememberPair();
    if (!a || !b) { showState($('state'), 'error', 'اختر قريتين للمقارنة.'); return; }
    if (a === b) { showState($('state'), 'error', 'لا يمكن مقارنة القرية بنفسها. اختر قريتين مختلفتين.'); return; }
    const request = new AbortController();
    compareRequest = request;
    showState($('state'), 'loading', 'جارٍ تحميل معلومات القريتين…');
    try {
        const [first, second] = await Promise.all([a, b].map(id => fetchJson(`/api/v1/villages/${encodeURIComponent(id)}/profile`, {signal: request.signal})));
        $('state').replaceChildren();
        renderYearNote(first, second);
        $('comparison').replaceChildren(buildTable(first, second));
        $('results').hidden = false;
        if (moveFocus) $('resultsHeading').focus();
    } catch (error) {
        if (error.name !== 'AbortError') showState($('state'), 'error', error.message, () => compare());
    }
}

$('compareForm').addEventListener('submit', event => { event.preventDefault(); compare(); });
for (const select of [$('first'), $('second')]) {
    select.addEventListener('change', () => { syncSelectors(); $('state').replaceChildren(); });
}
$('resetPair').addEventListener('click', () => {
    $('compareForm').reset();
    syncSelectors();
    hideResults();
    $('state').replaceChildren();
    rememberPair();
    $('first').focus();
});

async function start() {
    showState($('state'), 'loading', 'جارٍ تحميل قائمة القرى…');
    $('compare').disabled = true;
    try {
        const villages = await fetchJson('/api/v1/villages');
        villages.sort((a, b) => a.nameAr.localeCompare(b.nameAr, 'ar'));
        fillSelectors(villages);
        $('compare').disabled = false;
        $('state').replaceChildren();
        const url = new URLSearchParams(location.search);
        const known = id => isId(id) && villages.some(village => String(village.id) === id);
        if (known(url.get('a'))) $('first').value = url.get('a');
        if (known(url.get('b'))) $('second').value = url.get('b');
        syncSelectors();
        if (url.has('a') && url.has('b')) compare({moveFocus: false});
    } catch (error) {
        showState($('state'), 'error', error.message, start);
    }
}
start();
