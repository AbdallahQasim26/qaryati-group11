'use strict';
(async () => {
    const {element, formatNumber, fetchJson} = Qaryati;
    try {
        const data = await fetchJson('/api/v1/statistics/overview');
        const tiles = document.getElementById('summaryTiles');
        for (const [label, value] of [['القرى المسجلة', data.totalVillages], ['قرى بموقع موثق', data.locatedVillages], ['المصادر المسجلة', data.sources]]) {
            const tile = element('div', '', 'tile');
            tile.append(element('dt', label), element('dd', formatNumber(value)));
            tiles.append(tile);
        }
        document.getElementById('summary').hidden = false;
    } catch {
        // The numbers are a bonus here. The statistics page explains a failure, with a retry.
    }
})();
