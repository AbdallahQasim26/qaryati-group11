(() => {
    'use strict';
    const {el, json, favorites, formatNumber, villageCard} = Qaryati;
    const $ = id => document.getElementById(id);
    let villages, request = 0;
    function setState(text, {isError = false, isEmpty = false} = {}) {
        $('message').textContent = text;
        $('message').classList.toggle('error', isError);
        $('stateBox').className = text ? 'state' + (isError ? ' error' : '') : '';
        $('emptyAction').hidden = !isEmpty;
    }
    async function render() {
        const version = ++request, ids = favorites.ids();
        $('storageNotice').hidden = favorites.isPersistent();
        $('favorites').replaceChildren(); $('retry').hidden = true;
        $('count').textContent = ids.length === 1 ? 'قرية واحدة محفوظة' : formatNumber(ids.length) + ' قرى محفوظة';
        if (!ids.length) { setState('لم تضف قرى إلى المفضلة بعد. اضغط «أضف للمفضلة» في بطاقة أي قرية أو ملفها.', {isEmpty:true}); $('favorites').setAttribute('aria-busy', 'false'); return; }
        setState('جارٍ تحميل المفضلة…'); $('favorites').setAttribute('aria-busy', 'true');
        try {
            if (!villages) { const data = await json('/api/v1/villages/map'); villages = new Map(data.villages.map(v => [String(v.id), v])); }
            if (version !== request) return;
            let unavailable = 0;
            const cards = ids.map(id => {
                const village = villages.get(id);
                if (village) return villageCard(village);
                unavailable++;
                const card = el('article', '', 'card village-card');
                card.append(el('h3', 'قرية غير متاحة'), el('p', 'لم تعد هذه القرية موجودة في المنصة. السجل رقم ' + id + ' غير متاح حاليًا. يمكنك إزالته من قائمتك.'), favorites.button(id, 'قرية غير متاحة'));
                return card;
            });
            $('favorites').replaceChildren(...cards);
            setState(unavailable ? 'بعض السجلات المحفوظة غير متاحة حاليًا.' : '');
        } catch (error) { if (version === request) { setState(error.message, {isError:true}); $('retry').hidden = false; } }
        finally { if (version === request) $('favorites').setAttribute('aria-busy', 'false'); }
    }
    window.addEventListener('qaryati:favorites', () => {
        const hadFocus = document.activeElement?.closest('#favorites'); render();
        if (hadFocus) $('title').focus();
    });
    $('retry').addEventListener('click', () => { villages = undefined; render(); }); render();
})();
