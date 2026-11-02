(() => {
    'use strict';
    const {el, link, json, favorites, governorateLabel} = Qaryati;
    const $ = id => document.getElementById(id);
    let villages, request = 0;
    async function render() {
        const version = ++request, ids = favorites.ids();
        $('storageNotice').hidden = favorites.isPersistent();
        $('favorites').replaceChildren(); $('count').textContent = ids.length + ' قرية محفوظة'; $('retry').hidden = true; $('message').classList.remove('error');
        if (!ids.length) { $('message').textContent = 'لم تضف قرى إلى المفضلة بعد.'; $('favorites').setAttribute('aria-busy', 'false'); return; }
        $('message').textContent = 'جارٍ تحميل المفضلة…'; $('favorites').setAttribute('aria-busy', 'true');
        try {
            if (!villages) { const data = await json('/api/v1/villages/map'); villages = new Map(data.villages.map(v => [String(v.id), v])); }
            if (version !== request) return;
            let unavailable = 0;
            for (const id of ids) {
                const village = villages.get(id), card = el('article', '', 'card village-card');
                if (!village) {
                    unavailable++; card.append(el('h3', 'قرية غير متاحة'), el('p', 'لم تعد هذه القرية موجودة في المنصة. السجل رقم ' + id + ' غير متاح حاليًا. يمكنك إزالته من قائمتك.'), favorites.button(id, 'قرية غير متاحة'));
                } else {
                    const actions = el('div', '', 'actions'); actions.append(link('الملف الكامل', '/village.html?id=' + encodeURIComponent(id), 'button'), link('قارن', '/compare.html?first=' + encodeURIComponent(id)), favorites.button(id, village.nameAr));
                    if (village.locationAvailable) actions.append(link('على الخريطة', '/map.html?village=' + encodeURIComponent(id)));
                    card.append(el('h3', village.nameAr), el('p', village.nameEn, 'muted'), el('p', governorateLabel(village.governorate)), actions);
                }
                $('favorites').append(card);
            }
            $('message').textContent = unavailable ? 'بعض السجلات المحفوظة غير متاحة حاليًا.' : '';
        } catch (error) { if (version === request) { $('message').textContent = error.message; $('message').classList.add('error'); $('retry').hidden = false; } }
        finally { if (version === request) $('favorites').setAttribute('aria-busy', 'false'); }
    }
    window.addEventListener('qaryati:favorites', () => {
        const hadFocus = document.activeElement?.closest('#favorites'); render();
        if (hadFocus) $('title').focus();
    });
    $('retry').addEventListener('click', () => { villages = undefined; render(); }); render();
})();
