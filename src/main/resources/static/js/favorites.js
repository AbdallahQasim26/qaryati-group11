'use strict';
const {element, fetchJson, showState, favorites, favoriteButton, villageCard} = Qaryati;
const $ = id => document.getElementById(id);
let published = null; // Current records, so a renamed village shows its current name.

function removedCard(item) {
    const card = element('article', '', 'card village-card');
    card.append(element('h3', item.nameAr || 'قرية محذوفة'), element('p', 'لم تعد هذه القرية موجودة في المنصة.'));
    const remove = element('button', 'إزالة من المفضلة', 'secondary');
    remove.type = 'button';
    remove.addEventListener('click', () => favorites.remove(item.id));
    card.append(remove);
    return card;
}

function savedCard(item) {
    const card = element('article', '', 'card village-card');
    card.append(element('h3', item.nameAr || 'قرية محفوظة'));
    const actions = element('div', '', 'actions');
    const profile = element('a', 'الملف الكامل', 'btn');
    profile.href = '/village.html?id=' + encodeURIComponent(item.id);
    actions.append(profile, favoriteButton(item));
    card.append(actions);
    return card;
}

function render() {
    const saved = favorites.list();
    $('storageNotice').hidden = favorites.isPersistent();
    $('staleNotice').hidden = published !== null || !saved.length;
    $('state').replaceChildren();
    if (!saved.length) {
        $('cards').replaceChildren();
        const box = element('div', '', 'state');
        const link = element('a', 'استكشف القرى', 'btn');
        link.href = '/villages.html';
        box.append(element('p', 'لم تضف أي قرية إلى المفضلة بعد. اضغط زر «أضف للمفضلة» في بطاقة أي قرية أو ملفها.'), link);
        $('state').append(box);
        return;
    }
    $('cards').replaceChildren(...saved.map(item => {
        if (published === null) return savedCard(item);
        const village = published.get(item.id);
        return village ? villageCard(village) : removedCard(item);
    }));
}

async function load() {
    if (!favorites.list().length) { render(); return; }
    showState($('state'), 'loading', 'جارٍ تحميل القرى المفضلة…');
    try {
        const villages = await fetchJson('/api/v1/villages');
        published = new Map(villages.map(village => [village.id, village]));
    } catch {
        published = null;
    }
    render();
}

document.addEventListener('qaryati:favorites', () => {
    // The cards are rebuilt, so focus inside them would otherwise fall back to the top of the page.
    const hadFocus = document.activeElement?.closest('#cards');
    render();
    if (hadFocus) $('title').focus();
});
$('retry').addEventListener('click', load);
load();
