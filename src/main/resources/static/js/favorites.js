(() => {
    'use strict';
    const {el, json, favorites, formatNumber, villageCard} = Qaryati;
    const $ = id => document.getElementById(id);
    let villages, truncated=false, request = 0;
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
        $('count').textContent = ids.length === 1 ? 'تجمع واحد محفوظ' : formatNumber(ids.length) + ' تجمعات محفوظة';
        if (!ids.length) { setState('لم تضف تجمعات إلى المفضلة بعد. اضغط «أضف للمفضلة» في بطاقة أي تجمع أو ملفها.', {isEmpty:true}); $('favorites').setAttribute('aria-busy', 'false'); return; }
        setState('جارٍ تحميل المفضلة…'); $('favorites').setAttribute('aria-busy', 'true');
        try {
            if (!villages) { const data = await json('/api/v1/villages/map'); truncated=data.truncated; villages = new Map(data.villages.map(v => [String(v.id), v])); }
            if (truncated) {
                const missing=ids.filter(id=>!villages.has(id));
                for (let start=0;start<missing.length;start+=5) await Promise.all(missing.slice(start,start+5).map(async id=>{
                    const response=await fetch('/api/v1/villages/'+encodeURIComponent(id));
                    if (response.status===404) { villages.set(id,null); return; }
                    if (!response.ok) throw Error('تعذر تحميل بعض السجلات المحفوظة. حاول مرة أخرى.');
                    villages.set(id,await response.json());
                }));
            }
            if (version !== request) return;
            let unavailable = 0;
            const cards = ids.map(id => {
                const village = villages.get(id);
                if (village) return villageCard(village);
                unavailable++;
                const card = el('article', '', 'card village-card');
                card.append(el('h3', 'تجمع غير متاح'), el('p', 'لم يعد هذا التجمع موجودًا في المنصة. السجل رقم ' + id + ' غير متاح حاليًا. يمكنك إزالته من قائمتك.'), favorites.button(id, 'تجمع غير متاح'));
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
