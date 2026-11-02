/* Only public village IDs are saved. No account, token, or profile data. */
(() => {
    'use strict';
    const key = 'qaryati.favorites.v1';
    const validId = id => /^[1-9]\d{0,18}$/.test(String(id));
    function notice(text) {
        let node = document.getElementById('favoriteStorageStatus');
        if (!node) { node = Qaryati.el('p', '', 'notice'); node.id = 'favoriteStorageStatus'; node.setAttribute('role', 'status'); document.querySelector('main')?.prepend(node); }
        node.textContent = text;
    }
    function ids() {
        try {
            const raw = localStorage.getItem(key); if (!raw) return [];
            const value = JSON.parse(raw);
            if (!Array.isArray(value)) throw Error('invalid favorites');
            return [...new Set(value.filter(validId).map(String))];
        } catch { notice('تعذر قراءة المفضلة المحفوظة في هذا المتصفح. قد يكون التخزين معطّلًا أو السجل غير صالح.'); return []; }
    }
    function updateButtons() {
        const selected = new Set(ids());
        for (const button of document.querySelectorAll('.favorite-button[data-village-id]')) {
            const active = selected.has(button.dataset.villageId);
            const text = active ? 'إزالة من المفضلة' : 'أضف إلى المفضلة';
            button.textContent = (active ? '★ ' : '☆ ') + text; button.setAttribute('aria-pressed', String(active));
            button.setAttribute('aria-label', text + ': ' + button.dataset.villageName);
        }
    }
    function toggle(id) {
        if (!validId(id)) return;
        const selected = new Set(ids()); selected.has(String(id)) ? selected.delete(String(id)) : selected.add(String(id));
        try { localStorage.setItem(key, JSON.stringify([...selected])); }
        catch { notice('تعذر حفظ التغيير. فعّل التخزين المحلي لحفظ المفضلة بعد تحديث الصفحة.'); return; }
        notice('تم تحديث المفضلة في هذا المتصفح فقط. لا تتزامن مع الحساب.');
        updateButtons(); window.dispatchEvent(new Event('qaryati:favorites'));
    }
    function button(id, name) {
        const button = Qaryati.el('button', '', 'favorite-button secondary'); button.type = 'button';
        button.dataset.villageId = String(id); button.dataset.villageName = name || 'قرية غير متاحة';
        const active = ids().includes(String(id)); button.setAttribute('aria-pressed', String(active));
        const text = active ? 'إزالة من المفضلة' : 'أضف إلى المفضلة'; button.textContent = (active ? '★ ' : '☆ ') + text;
        button.setAttribute('aria-label', text + ': ' + button.dataset.villageName);
        button.addEventListener('click', () => toggle(id)); return button;
    }
    window.addEventListener('storage', event => { if (event.key === key || event.key === null) { updateButtons(); window.dispatchEvent(new Event('qaryati:favorites')); } });
    Qaryati.favorites = {ids, button};
})();
