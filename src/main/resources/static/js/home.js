(() => {
    'use strict';
    const {element, formatNumber, fetchJson, showState, villageCard, renderRecent, attachSuggestions} = Qaryati;
    const $ = id => document.getElementById(id);
    const PREVIEW_SIZE = 6;

    async function loadVillages() {
        showState($('state'), 'loading', 'جارٍ تحميل التجمعات…');
        $('cards').setAttribute('aria-busy', 'true');
        try {
            const data = await fetchJson('/api/v1/villages/search?size=' + PREVIEW_SIZE);
            $('state').replaceChildren();
            $('cards').replaceChildren(...data.villages.map(villageCard));
            $('count').textContent = data.totalElements === 1 ? 'تجمع واحد مسجلة' : formatNumber(data.totalElements) + ' تجمعات مسجلة';
            if (!data.totalElements) showState($('state'), 'empty', 'لا توجد تجمعات مسجلة في المنصة حتى الآن.');
        } catch (error) {
            showState($('state'), 'error', error.message, loadVillages);
        } finally {
            $('cards').setAttribute('aria-busy', 'false');
        }
    }

    async function loadSummary() {
        try {
            const data = await fetchJson('/api/v1/statistics/overview');
            const types=Object.fromEntries((data.localityTypes || []).map(t=>[t.value,t.count]));
            const historical=(data.historicalStatuses || []).filter(t=>['HISTORICAL','DEPOPULATED','DESTROYED'].includes(t.value)).reduce((n,t)=>n+t.count,0);
            $('summaryTiles').replaceChildren(...[['التجمعات المسجلة', data.totalVillages], ['المدن', types.CITY || 0], ['البلدات', types.TOWN || 0], ['القرى', types.VILLAGE || 0], ['التجمعات التاريخية',historical], ['المحافظات الممثلة', data.governorates.filter(g=>g.governorate).length], ['المصادر المسجلة', data.sources]].map(([label, value]) => {
                const tile = element('div', '', 'tile');
                tile.append(element('dt', label), element('dd', formatNumber(value)));
                return tile;
            }));
            $('summary').hidden = false;
        } catch { /* The numbers are a bonus here. The statistics page explains a failure, with a retry. */ }
    }

    attachSuggestions($('heroSearch'));
    renderRecent($('recent'));
    loadVillages();
    loadSummary();
})();
