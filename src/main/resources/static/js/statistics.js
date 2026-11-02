(() => {
    'use strict';
    const {el, json, governorateLabel} = Qaryati;
    const $ = id => document.getElementById(id);
    const number = n => Number(n).toLocaleString('ar');
    function bars(id, items, denominator) {
        const chart = $(id); chart.replaceChildren();
        if (!items.length) { chart.append(el('p', 'لا توجد سجلات متاحة حاليًا.', 'empty')); return; }
        const max = denominator ?? Math.max(...items.map(item => item.value), 1);
        for (const item of items) {
            const row = el('div'), label = el('div', '', 'chart-label');
            label.append(el('span', item.label), el('strong', number(item.value)));
            const track = el('div', '', 'bar-track'), fill = el('div', '', 'bar-fill');
            fill.style.width = (max ? Math.max(0, Math.min(100, item.value / max * 100)) : 0) + '%'; track.setAttribute('aria-hidden', 'true'); track.append(fill);
            row.append(label, track); if (item.note) row.append(el('p', item.note, 'chart-caption')); chart.append(row);
        }
    }
    async function load() {
        $('refresh').disabled = true; $('dashboard').hidden = true; $('dashboard').setAttribute('aria-busy', 'true');
        $('message').classList.remove('error'); $('message').textContent = 'جارٍ تحميل الإحصائيات…';
        try {
            const data = await json('/api/v1/statistics/overview', {cache:'no-store'});
            $('metrics').replaceChildren();
            for (const [field, label] of [['totalVillages','قرية مسجلة'],['villagesWithCoordinates','قرية بإحداثيات كاملة'],['villagesWithPopulationRecords','قرية لها سجلات سكان'],['populationRecords','سجل سكان'],['historicalEvents','حدث تاريخي'],['landmarks','معلم مسجل'],['sources','مصدر في فهرس المصادر'],['villageSourceReferences','رابط مرجعي بين قرية ومصدر']]) {
                const metric = el('div', '', 'metric'); metric.dataset.metric = field; metric.append(el('strong', number(data[field])), el('span', label)); $('metrics').append(metric);
            }
            bars('governorateChart', data.villagesByGovernorate.map(item => ({label:governorateLabel(item.governorate),value:item.villages})));
            const covered = data.villagesWithCoordinates, total = data.totalVillages;
            bars('coverageChart', [{label:'بإحداثيات كاملة',value:covered,note:total ? number(Math.round(covered / total * 100)) + '٪ من القرى المسجلة' : 'لا توجد قرى مسجلة.'},{label:'دون إحداثيات كاملة',value:total-covered}], total);
            bars('populationChart', data.populationByYear.map(item => ({label:'سنة ' + item.year,value:item.records,note:number(item.villages) + ' قرية فريدة'})));
            $('updated').textContent = 'آخر جلب للبيانات: ' + new Date().toLocaleString('ar');
            $('message').textContent = ''; $('dashboard').hidden = false;
        } catch (error) { $('message').textContent = error.message + ' استخدم زر التحديث للمحاولة مجددًا.'; $('message').classList.add('error'); }
        finally { $('refresh').disabled = false; $('dashboard').setAttribute('aria-busy', 'false'); }
    }
    $('refresh').addEventListener('click', load); load();
})();
