'use strict';
const {element, formatNumber, governorateLabel, fetchJson, showState, sourceNode} = Qaryati;
const $ = id => document.getElementById(id);
const SVG = 'http://www.w3.org/2000/svg';
let trendRequest;

function svg(tag, attributes = {}, text) {
    const node = document.createElementNS(SVG, tag);
    for (const [key, value] of Object.entries(attributes)) node.setAttribute(key, value);
    if (text !== undefined) node.textContent = text;
    return node;
}

function table(headers, rows) {
    const node = element('table');
    const head = element('thead');
    const headRow = element('tr');
    for (const header of headers) {
        const cell = element('th', header);
        cell.scope = 'col';
        headRow.append(cell);
    }
    head.append(headRow);
    const body = element('tbody');
    for (const row of rows) {
        const line = element('tr');
        for (const value of row) {
            const cell = element('td');
            cell.append(value);
            line.append(cell);
        }
        body.append(line);
    }
    node.append(head, body);
    return node;
}

function renderTiles(data) {
    const ofTotal = ' من ' + formatNumber(data.totalVillages);
    const tiles = [
        ['القرى المسجلة', data.totalVillages, ''],
        ['قرى بموقع موثق', data.locatedVillages, ofTotal],
        ['قرى لها أحداث تاريخية', data.villagesWithHistory, ofTotal],
        ['قرى لها سجلات سكانية', data.villagesWithPopulation, ofTotal],
        ['الأحداث التاريخية الموثقة', data.historyEvents, ''],
        ['السجلات السكانية', data.populationRecords, ''],
        ['المعالم الموثقة', data.landmarks, ''],
        ['المصادر المسجلة', data.sources, ''],
    ];
    $('tiles').replaceChildren(...tiles.map(([label, value, suffix]) => {
        const tile = element('div', '', 'tile');
        const number = element('dd', formatNumber(value));
        if (suffix) number.append(element('small', suffix));
        tile.append(element('dt', label), number);
        return tile;
    }));
}

function renderGovernorates(data) {
    const largest = Math.max(1, ...data.governorates.map(item => item.villages));
    $('governorateBars').replaceChildren(...data.governorates.map(item => {
        const row = element('li');
        const link = element('a', governorateLabel(item.governorate));
        link.href = '/villages.html?governorate=' + encodeURIComponent(item.governorate);
        const track = element('div', '', 'bar-track');
        const bar = element('div', '', 'bar');
        // The value sits beside the bar, so the bar stops short of the full width.
        bar.style.width = `calc((100% - 3em) * ${item.villages / largest})`;
        bar.title = `${governorateLabel(item.governorate)}: ${formatNumber(item.villages)}`;
        track.append(bar, element('span', formatNumber(item.villages), 'bar-value'));
        row.append(link, track);
        return row;
    }));
    $('governorateTable').replaceChildren(table(['المحافظة', 'عدد القرى', 'منها بموقع موثق'],
        data.governorates.map(item => [governorateLabel(item.governorate), formatNumber(item.villages), formatNumber(item.locatedVillages)])));
}

function renderLocationBar(data) {
    const located = data.locatedVillages;
    const unlocated = data.totalVillages - located;
    const share = value => data.totalVillages ? Math.round(value / data.totalVillages * 100) : 0;
    const parts = [[located, 'located'], [unlocated, 'unlocated']].filter(([value]) => value > 0).map(([value, kind]) => {
        const part = element('div', share(value) >= 15 ? share(value) + '%' : '', 'segment ' + kind);
        part.style.flex = `${value} 1 0`;
        return part;
    });
    $('locationBar').replaceChildren(...parts);
    const description = `بموقع موثق: ${formatNumber(located)} (${share(located)}%). بلا موقع موثق: ${formatNumber(unlocated)} (${share(unlocated)}%).`;
    $('locationBar').setAttribute('aria-label', description);
    $('locatedLegend').textContent = `بموقع موثق: ${formatNumber(located)}`;
    $('unlocatedLegend').textContent = `بلا موقع موثق: ${formatNumber(unlocated)}`;
}

/** Evenly spaced round ticks from zero, so a line never exaggerates a change by cutting the axis. */
function yTicks(maximum) {
    const rough = Math.max(maximum, 1) / 4;
    const power = 10 ** Math.floor(Math.log10(rough));
    const step = [1, 2, 2.5, 5, 10].map(n => n * power).find(n => n >= rough);
    const ticks = [];
    for (let tick = 0; ticks.length < 7; tick += step) {
        ticks.push(tick);
        if (tick >= maximum) break;
    }
    return ticks;
}

function drawTrend(records) {
    const sorted = [...records].sort((a, b) => a.referenceYear - b.referenceYear);
    const width = 640, height = 300, left = 62, right = 20, top = 18, bottom = 34;
    const years = sorted.map(item => item.referenceYear);
    const firstYear = Math.min(...years), lastYear = Math.max(...years);
    const ticks = yTicks(Math.max(...sorted.map(item => item.populationCount)));
    const yMax = ticks[ticks.length - 1];
    const x = year => left + (year - firstYear) / (lastYear - firstYear) * (width - left - right);
    const y = value => top + (1 - value / yMax) * (height - top - bottom);
    const chart = svg('svg', {viewBox: `0 0 ${width} ${height}`, class: 'trend-chart', role: 'img',
        'aria-label': `عدد السكان بين ${firstYear} و${lastYear}. الأرقام في الجدول أسفل الرسم.`});
    for (const tick of ticks) {
        chart.append(svg('line', {x1: left, x2: width - right, y1: y(tick), y2: y(tick), class: 'grid-line'}));
        chart.append(svg('text', {x: left - 8, y: y(tick) + 4, 'text-anchor': 'end'}, tick.toLocaleString('en')));
    }
    for (const year of new Set([firstYear, ...years, lastYear])) {
        chart.append(svg('text', {x: x(year), y: height - 10, 'text-anchor': 'middle'}, String(year)));
    }
    chart.append(svg('polyline', {points: sorted.map(item => `${x(item.referenceYear)},${y(item.populationCount)}`).join(' '), class: 'series'}));
    for (const item of sorted) {
        const group = svg('g', {tabindex: '0'});
        group.append(svg('title', {}, `${item.referenceYear}: ${formatNumber(item.populationCount)} نسمة`));
        group.append(svg('circle', {cx: x(item.referenceYear), cy: y(item.populationCount), r: 12, class: 'hit'}));
        group.append(svg('circle', {cx: x(item.referenceYear), cy: y(item.populationCount), r: 4.5, class: 'point'}));
        chart.append(group);
    }
    return chart;
}

async function loadTrend() {
    trendRequest?.abort();
    const request = new AbortController();
    trendRequest = request;
    $('trendStatus').classList.remove('error');
    $('trendStatus').textContent = 'جارٍ تحميل السجلات…';
    $('trendChart').replaceChildren();
    $('trendTable').replaceChildren();
    try {
        const records = await fetchJson(`/api/v1/villages/${encodeURIComponent($('trendVillage').value)}/population`, {signal: request.signal});
        const distinctYears = new Set(records.map(item => item.referenceYear)).size;
        if (distinctYears < 2) {
            $('trendStatus').textContent = 'لم يعد لهذه القرية سجلات من سنتين مختلفتين، لذلك لا يُعرض اتجاه.';
            return;
        }
        $('trendStatus').textContent = '';
        $('trendChart').replaceChildren(drawTrend(records));
        const ordered = [...records].sort((a, b) => a.referenceYear - b.referenceYear);
        $('trendTable').replaceChildren(table(['السنة', 'عدد السكان', 'المصدر'], ordered.map(item => {
            const source = sourceNode(item.sourceTitle, item.sourceUrl, '');
            source.style.margin = '0';
            return [String(item.referenceYear), formatNumber(item.populationCount), source];
        })));
    } catch (error) {
        if (error.name === 'AbortError') return;
        $('trendStatus').classList.add('error');
        $('trendStatus').textContent = error.message;
    }
}

function renderTrendControls(data) {
    const villages = data.populationTrendVillages;
    $('trendEmpty').hidden = villages.length > 0;
    $('trendControls').hidden = villages.length === 0;
    if (!villages.length) return;
    $('trendVillage').replaceChildren(...villages.map(village => {
        const option = element('option', village.nameEn ? `${village.nameAr} — ${village.nameEn}` : village.nameAr);
        option.value = village.id;
        return option;
    }));
    loadTrend();
}

async function load() {
    showState($('state'), 'loading', 'جارٍ تحميل الإحصائيات…');
    $('dashboard').hidden = true;
    try {
        const data = await fetchJson('/api/v1/statistics/overview');
        if (!data.totalVillages) { showState($('state'), 'empty', 'لا توجد قرى مسجلة في المنصة حتى الآن.'); return; }
        $('state').replaceChildren();
        renderTiles(data);
        renderGovernorates(data);
        renderLocationBar(data);
        renderTrendControls(data);
        $('dashboard').hidden = false;
    } catch (error) {
        showState($('state'), 'error', error.message, load);
    }
}
$('trendVillage').addEventListener('change', loadTrend);
load();
