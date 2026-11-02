/* Shared, framework-free navigation and safe rendering helpers. */
(() => {
    'use strict';
    const el = (tag, text, className) => {
        const node = document.createElement(tag); node.textContent = text ?? '';
        if (className) node.className = className;
        return node;
    };
    const missing = 'لا تتوفر معلومات موثقة';
    const governorates = {Nablus:'نابلس',Jenin:'جنين',Bethlehem:'بيت لحم',Salfit:'سلفيت',Hebron:'الخليل',Jerusalem:'القدس',Ramallah:'رام الله والبيرة',Tulkarm:'طولكرم',Qalqilya:'قلقيلية',Tubas:'طوباس',Jericho:'أريحا',Gaza:'غزة'};
    const governorateLabel = name => governorates[name] || name || missing;
    const link = (text, href, className) => { const a = el('a', text, className); a.href = href; return a; };
    const sourceLink = (parent, title, url) => {
        if (!title) return;
        const line = el('p', 'المصدر: ' + title, 'muted');
        try {
            const parsed = new URL(url);
            if (['https:', 'http:'].includes(parsed.protocol)) {
                const a = link(title, parsed.href); a.target = '_blank'; a.rel = 'noopener noreferrer'; a.dir = 'auto';
                line.replaceChildren(document.createTextNode('المصدر: '), a);
            }
        } catch { /* Missing/unsafe URLs remain text. */ }
        parent.append(line);
    };
    const json = async (path, options = {}) => {
        let response;
        try { response = await fetch(path, options); }
        catch (error) {
            if (error.name === 'AbortError') throw error;
            throw Error('تعذر الاتصال بالخادم. حاول مرة أخرى.');
        }
        if (!response.ok) {
            const error = Error(response.status === 404 ? 'القرية غير موجودة.' : 'تعذر تحميل البيانات. حاول مرة أخرى.');
            error.status = response.status; throw error;
        }
        return response.json();
    };
    const nav = el('nav', '', 'site-nav'); nav.setAttribute('aria-label', 'التنقل الرئيسي'); nav.dataset.open = 'false';
    const toggle = el('button', 'القائمة', 'nav-toggle'); toggle.type = 'button'; toggle.setAttribute('aria-expanded', 'false'); toggle.setAttribute('aria-controls', 'navLinks');
    const links = el('div', '', 'nav-links'); links.id = 'navLinks';
    const items = [
        ['الرئيسية','/','home'],['استكشف القرى','/#discover','discover'],['خريطة القرى','/map.html','map'],
        ['مقارنة القرى','/compare.html','compare'],['المفضلة','/favorites.html','favorites'],['الإحصائيات','/statistics.html','statistics'],
        ['حسابي','/review.html#accountSection','account'],['اقتراح تعديل','/review.html#editorSection','editor'],
        ['مراجعة الطلبات','/review.html#reviewSection','review',['VERIFIER','ADMIN']],['الإدارة','/review.html#adminSection','admin',['ADMIN']]
    ];
    for (const [label, href, page, roles] of items) {
        const a = link(label, href); a.dataset.navPage = page;
        if (roles) { a.dataset.roles = roles.join(','); a.hidden = true; }
        if (document.body.dataset.page === page) a.setAttribute('aria-current', 'page');
        links.append(a);
    }
    toggle.addEventListener('click', () => {
        const open = nav.dataset.open !== 'true'; nav.dataset.open = String(open); toggle.setAttribute('aria-expanded', String(open));
    });
    links.addEventListener('click', () => { nav.dataset.open = 'false'; toggle.setAttribute('aria-expanded', 'false'); });
    nav.addEventListener('keydown', event => { if (event.key === 'Escape') { nav.dataset.open = 'false'; toggle.setAttribute('aria-expanded', 'false'); toggle.focus(); } });
    nav.append(toggle, links);
    const header = document.querySelector('header');
    header?.querySelectorAll('nav').forEach(n => n.remove()); header?.append(nav);
    const main = document.querySelector('main');
    if (main) { main.id ||= 'mainContent'; main.tabIndex = -1; document.body.prepend(link('تجاوز إلى المحتوى', '#' + main.id, 'skip-link')); }
    const setUser = user => {
        for (const a of links.querySelectorAll('[data-roles]')) a.hidden = !a.dataset.roles.split(',').includes(user?.role);
    };
    window.Qaryati = {el, link, sourceLink, missing, json, governorateLabel, setUser};
})();
