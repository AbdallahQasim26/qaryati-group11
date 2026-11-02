(() => {
    'use strict';
    const {el, link, json, governorateLabel} = Qaryati;
    const $ = id => document.getElementById(id);
    let page = 0, searchController, detailController;
    const size = 6;
    async function loadGovernorates() {
        try {
            const data = await json('/api/v1/villages/map');
            $('filterMessage').textContent = '';
            $('governorate').replaceChildren(el('option', 'كل المحافظات')); $('governorate').firstChild.value = '';
            for (const gov of data.governorates) { const option = el('option', governorateLabel(gov)); option.value = gov; $('governorate').append(option); }
        } catch { $('filterMessage').textContent = 'تعذر تحميل خيارات المحافظات. يمكنك البحث بالاسم أو إعادة تحميل الصفحة.'; }
    }
    async function loadVillages() {
        searchController?.abort(); detailController?.abort();
        const controller = new AbortController(); searchController = controller;
        $('previous').disabled = true; $('next').disabled = true; $('retry').hidden = true;
        $('cards').setAttribute('aria-busy', 'true'); $('cards').replaceChildren(); $('details').hidden = true;
        $('message').classList.remove('error'); $('message').textContent = 'جارٍ تحميل القرى…'; $('count').textContent = ''; $('pageInfo').textContent = '';
        const params = new URLSearchParams({name:$('name').value.trim(),governorate:$('governorate').value,sortBy:$('sortBy').value,page:String(page),size:String(size)});
        try {
            const data = await json('/api/v1/villages/search?' + params, {signal:controller.signal});
            if (controller.signal.aborted) return;
            $('count').textContent = data.totalElements + ' قرية';
            $('pageInfo').textContent = 'صفحة ' + (data.page + 1) + ' من ' + Math.max(data.totalPages, 1);
            $('previous').disabled = data.page === 0; $('next').disabled = data.page + 1 >= data.totalPages;
            $('message').textContent = data.villages.length ? '' : 'لا توجد قرى مطابقة للبحث حاليًا.';
            for (const village of data.villages) {
                const card = el('article', '', 'card');
                const english = el('p', village.nameEn, 'muted'); english.dir = 'auto';
                const actions = el('div', '', 'actions');
                const details = el('button', 'عرض التفاصيل'); details.type = 'button'; details.addEventListener('click', () => showVillage(village.id));
                actions.append(details, link('الملف الكامل', '/village.html?id=' + encodeURIComponent(village.id)), link('على الخريطة', '/map.html?village=' + encodeURIComponent(village.id)), link('قارن', '/compare.html?first=' + encodeURIComponent(village.id)));
                actions.append(Qaryati.favorites.button(village.id, village.nameAr));
                card.append(el('h3', village.nameAr), english, el('p', 'المحافظة: ' + governorateLabel(village.governorate)), actions);
                $('cards').append(card);
            }
        } catch (error) {
            if (error.name === 'AbortError') return;
            $('message').textContent = error.message; $('message').classList.add('error'); $('retry').hidden = false;
        } finally { if (searchController === controller) $('cards').setAttribute('aria-busy', 'false'); }
    }
    async function showVillage(id) {
        detailController?.abort(); const controller = new AbortController(); detailController = controller;
        $('details').hidden = false; $('detailName').textContent = 'جارٍ التحميل…'; $('detailInfo').textContent = '';
        try {
            const village = await json('/api/v1/villages/' + encodeURIComponent(id), {signal:controller.signal});
            if (controller.signal.aborted) return;
            $('detailName').textContent = village.nameAr; $('detailInfo').textContent = (village.nameEn || '') + ' — المحافظة: ' + governorateLabel(village.governorate);
            $('details').scrollIntoView({behavior:matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth'});
        } catch (error) { if (error.name !== 'AbortError') $('detailInfo').textContent = error.message; }
    }
    $('searchForm').addEventListener('submit', event => { event.preventDefault(); page = 0; loadVillages(); });
    $('clearFilters').addEventListener('click', () => { $('searchForm').reset(); page = 0; loadVillages(); });
    $('previous').addEventListener('click', () => { if (page > 0) { page--; loadVillages(); } });
    $('next').addEventListener('click', () => { page++; loadVillages(); });
    $('closeDetails').addEventListener('click', () => { detailController?.abort(); $('details').hidden = true; });
    $('retry').addEventListener('click', loadVillages);
    (async () => {
        try {
            const data = await json('/api/v1/statistics/overview');
            for (const [label, value] of [['القرى المسجلة',data.totalVillages],['قرى بإحداثيات كاملة',data.villagesWithCoordinates],['المصادر المسجلة',data.sources]]) {
                const tile = el('div', '', 'tile'); tile.append(el('dt', label),el('dd',Qaryati.formatNumber(value))); $('summaryTiles').append(tile);
            }
            $('summary').hidden = false;
        } catch { /* Discovery remains usable; the statistics page provides retry feedback. */ }
    })();
    loadGovernorates(); loadVillages();
})();
