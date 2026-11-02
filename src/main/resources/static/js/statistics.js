(() => {
    'use strict';
    const {el, json, governorateLabel, element, formatNumber, fetchJson, sourceNode} = Qaryati;
    const SVG = 'http://www.w3.org/2000/svg';
    let trendRequest;
    const $ = id => document.getElementById(id);
    const number = formatNumber;
    function bars(id, items, denominator) {
        const chart = $(id); chart.replaceChildren();
        if (!items.length) { chart.append(el('p', 'لا توجد سجلات متاحة حاليًا.', 'empty')); return; }
        const max = denominator ?? Math.max(...items.map(item => item.value), 1);
        for (const item of items) {
            const row = el('div'), label = el('div', '', 'chart-label');
            label.append(item.href ? Qaryati.link(item.label, item.href) : el('span', item.label), el('strong', number(item.value)));
            const track = el('div', '', 'bar-track'), fill = el('div', '', 'bar-fill');
            fill.style.width = (max ? Math.max(0, Math.min(100, item.value / max * 100)) : 0) + '%'; track.setAttribute('aria-hidden', 'true'); track.append(fill);
            row.append(label, track); if (item.note) row.append(el('p', item.note, 'chart-caption')); chart.append(row);
        }
    }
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
    const ticks = yTicks(Math.max(1, ...sorted.map(item => item.populationCount)));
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
            $('trendStatus').textContent = 'لم يعد لهذا التجمع سجلات من سنتين مختلفتين، لذلك لا يُعرض اتجاه.';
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
    $('trendChart').replaceChildren(); $('trendTable').replaceChildren(); $('trendStatus').textContent = '';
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


    async function load() {
        trendRequest?.abort();
        $('refresh').disabled = true; $('dashboard').hidden = true; $('dashboard').setAttribute('aria-busy', 'true');
        $('message').classList.remove('error'); $('message').textContent = 'جارٍ تحميل الإحصائيات…';
        try {
            const data = await json('/api/v1/statistics/overview', {cache:'no-store'});
            $('metrics').replaceChildren();
            for (const [field, label] of [['totalVillages','تجمع مسجلة'],['villagesWithCoordinates','تجمع بإحداثيات كاملة'],['villagesWithHistory','تجمع لها أحداث تاريخية'],['villagesWithPopulationRecords','تجمع لها سجلات سكان'],['populationRecords','سجل سكان'],['historicalEvents','حدث تاريخي'],['landmarks','معلم مسجل'],['sources','مصدر في فهرس المصادر'],['villageSourceReferences','رابط مرجعي بين تجمع ومصدر']]) {
                const metric = el('div', '', 'metric'); metric.dataset.metric = field; if (field === 'totalVillages') metric.classList.add('is-primary'); metric.append(el('strong', number(data[field])), el('span', label)); $('metrics').append(metric);
            }
            bars('typeChart',(data.localityTypes || []).map(item=>({label:Qaryati.localityTypeLabel(item.value),value:item.count,href:item.value==='UNKNOWN'?undefined:'/villages.html?localityType='+item.value})));
            bars('statusChart',(data.historicalStatuses || []).map(item=>({label:Qaryati.historicalStatusLabel(item.value),value:item.count,href:'/villages.html?historicalStatus='+item.value})));
            $('verifiedCoordinates').textContent=data.verifiedCoordinates==null?'مؤشر التحقق من الإحداثيات غير متاح حاليًا.':'تجمعات بإحداثيات مرتبطة بمصدر تحقق: '+formatNumber(data.verifiedCoordinates);
            bars('historicalDistrictChart',(data.historicalDistricts || []).map(item=>({label:'قضاء تاريخي: '+governorateLabel(item.governorate),value:item.villages,href:'/villages.html?historicalDistrict='+encodeURIComponent(item.governorate)})));
            $('populationSourceTable').replaceChildren(table(['السنة','طريقة العد','المصدر','السجلات','التجمعات الفريدة'],(data.populationBySource || []).map(item=>[String(item.year),Qaryati.populationTypeLabel(item.observationType),Qaryati.sourceNode(item.sourceTitle,item.sourceUrl),formatNumber(item.records),formatNumber(item.localities)])));
            bars('governorateChart', data.villagesByGovernorate.filter(item=>item.governorate).map(item => ({label:governorateLabel(item.governorate),value:item.villages,href:'/villages.html?governorate=' + encodeURIComponent(item.governorate)})));
            $('governorateTable').replaceChildren(table(['المحافظة','عدد التجمعات','منها بإحداثيات كاملة'],data.governorates.map(item => [governorateLabel(item.governorate),formatNumber(item.villages),formatNumber(item.locatedVillages)])));
            renderLocationBar(data);
            bars('populationChart', data.populationByYear.map(item => ({label:'سنة ' + item.year,value:item.records,note:number(item.villages) + ' تجمع فريدة'})));
            $('updated').textContent = 'آخر جلب للبيانات: ' + new Date().toLocaleString('ar');
            renderTrendControls(data);
            $('message').textContent = ''; $('dashboard').hidden = false;
        } catch (error) { $('message').textContent = error.message + ' استخدم زر التحديث للمحاولة مجددًا.'; $('message').classList.add('error'); }
        finally { $('refresh').disabled = false; $('dashboard').setAttribute('aria-busy', 'false'); }
    }
    $('refresh').addEventListener('click', load); load();
})();
