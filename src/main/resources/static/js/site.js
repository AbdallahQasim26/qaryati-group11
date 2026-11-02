'use strict';
// Shared by every page. Loaded at the start of <body> so the header appears before the content.
window.Qaryati = (() => {
    const element = (tag, text, className) => {
        const node = document.createElement(tag);
        node.textContent = text ?? '';
        if (className) node.className = className;
        return node;
    };
    const MISSING = 'لا تتوفر معلومات موثقة';
    const GOVERNORATES = {Nablus:'نابلس',Jenin:'جنين',Bethlehem:'بيت لحم',Salfit:'سلفيت',Hebron:'الخليل',Jerusalem:'القدس',Ramallah:'رام الله والبيرة','Ramallah and Al-Bireh':'رام الله والبيرة',Tulkarm:'طولكرم',Qalqilya:'قلقيلية',Tubas:'طوباس',Jericho:'أريحا',Gaza:'غزة',Acre:'عكا'};
    const governorateLabel = name => GOVERNORATES[name] || name || 'غير محددة';
    const localityTypeLabel = type => ({CITY:'مدينة',TOWN:'بلدة',VILLAGE:'قرية',HAMLET:'تجمع صغير',OTHER:'نوع آخر'}[type] || 'النوع غير موثق');
    const historicalStatusLabel = status => ({CURRENT:'تجمع معاصر',HISTORICAL:'تاريخي',DEPOPULATED:'مهجّر',DESTROYED:'مدمّر',UNKNOWN:'الحالة غير موثقة'}[status] || 'الحالة غير موثقة');
    const regionLabel = locality => locality.governorate ? 'محافظة ' + governorateLabel(locality.governorate)
        : locality.historicalDistrict ? 'قضاء تاريخي: ' + governorateLabel(locality.historicalDistrict) : 'المنطقة غير موثقة';
    const populationTypeLabel = type => ({CENSUS:'تعداد',ESTIMATE:'تقدير',PROJECTION:'إسقاط سكاني'}[type] || 'طريقة العد غير مصنفة');
    // V8 APIs had no verified flag. Only V7's five documented OSM citations get this
    // compatibility treatment; an explicit false from V9 always remains unverified.
    const legacyLocationUrls=new Set(['432172454','431635457','332778921','332784993','333122688'].map(id=>'https://www.openstreetmap.org/node/'+id));
    const locationVerified=locality=>Boolean(locality?.latitude!=null && locality?.longitude!=null && locality.locationSource &&
        (locality.locationSource.verified===true || (locality.locationSource.verified===undefined && legacyLocationUrls.has(locality.locationSource.url))));
    // Western digits, matching the coordinates and the map.
    const numberFormat = new Intl.NumberFormat('ar-u-nu-latn', {maximumFractionDigits: 1});
    const formatNumber = value => numberFormat.format(value);

    function safeHttpUrl(url) {
        try {
            const parsed = new URL(url);
            return ['https:', 'http:'].includes(parsed.protocol) ? parsed.href : null;
        } catch {
            return null;
        }
    }

    /** A citation as a link when its URL is safe, otherwise as plain text. */
    function sourceNode(title, url, prefix = 'المصدر: ') {
        const line = element('p', prefix);
        const safe = safeHttpUrl(url);
        if (safe) {
            const link = element('a', title);
            link.dir = 'auto';
            link.href = safe;
            link.target = '_blank';
            link.rel = 'noopener noreferrer';
            line.append(link);
        } else {
            line.append(title);
        }
        return line;
    }

    async function fetchJson(url, options) {
        let response;
        try {
            response = await fetch(url, options);
        } catch (error) {
            if (error.name === 'AbortError') throw error;
            throw Error('تعذر الاتصال بالخادم. تحقق من اتصالك ثم حاول مرة أخرى.');
        }
        if (response.status === 404) { const missing = Error('السجل المطلوب غير موجود.'); missing.status = 404; throw missing; }
        if (!response.ok) throw Error('حدث خطأ في الخادم أثناء جلب البيانات. حاول مرة أخرى.');
        return response.json();
    }

    /** Fills a container with a loading, empty or error block. */
    function showState(container, kind, text, retry) {
        const box = element('div', '', 'state' + (kind === 'error' ? ' error' : ''));
        const message = element('p', text, kind === 'loading' ? 'loading' : '');
        box.append(message);
        if (retry) {
            const button = element('button', 'إعادة المحاولة');
            button.type = 'button';
            button.addEventListener('click', retry);
            box.append(button);
        }
        container.replaceChildren(box);
    }

    let toastTimer;
    function toast(text) {
        let node = document.getElementById('siteToast');
        if (!node) {
            node = element('div', '', 'toast');
            node.id = 'siteToast';
            node.setAttribute('role', 'status');
            document.body.append(node);
        }
        node.textContent = text;
        node.hidden = false;
        clearTimeout(toastTimer);
        toastTimer = setTimeout(() => { node.hidden = true; }, 3500);
    }

    /* ---------- Favorites: this browser only ---------- */
    const FAVORITES_KEY = 'qaryati.favorites.v1';
    const MAX_FAVORITES = 500;

    function validFavorites(value) {
        if (!Array.isArray(value)) return [];
        const seen = new Set();
        const valid = [];
        for (const item of value) {
            if (!Number.isSafeInteger(item?.id) || item.id < 1 || seen.has(item.id)) continue;
            seen.add(item.id);
            valid.push({id: item.id, nameAr: typeof item.nameAr === 'string' ? item.nameAr.slice(0, 150) : ''});
        }
        return valid.slice(0, MAX_FAVORITES);
    }

    const favorites = (() => {
        let persistent = true;
        let memory = [];
        function storageNotice(text) {
            let node = document.getElementById('favoriteStorageStatus');
            if (!node) {
                node = element('p', '', 'notice'); node.id = 'favoriteStorageStatus'; node.setAttribute('role', 'status');
                (document.querySelector('main') || document.body).prepend(node);
            }
            node.textContent = text;
        }
        function clearStorageNotice() { document.getElementById('favoriteStorageStatus')?.remove(); }
        function read() {
            try {
                const stored = localStorage.getItem(FAVORITES_KEY);
                const values = stored === null ? [] : JSON.parse(stored);
                if (!Array.isArray(values)) throw new SyntaxError('Invalid favorites');
                // Both branches used the same key with different formats: IDs and {id,nameAr}.
                memory = validFavorites(values.map(item => typeof item === 'object' && item !== null ? item : {id:Number(item)}));
                persistent = true;
            } catch (error) {
                if (error.name === 'SyntaxError') memory = [];
                else persistent = false;
                storageNotice('تعذر قراءة المفضلة المحفوظة في هذا المتصفح. قد يكون التخزين معطّلًا أو السجل غير صالح.');
            }
            return memory;
        }
        function write(list) {
            try {
                // New writes store public IDs only. Legacy names are read but never required.
                localStorage.setItem(FAVORITES_KEY, JSON.stringify(list.map(item => String(item.id))));
                memory = list;
                persistent = true;
                clearStorageNotice();
            } catch {
                persistent = false;
                memory = list;
                storageNotice('تعذر حفظ التغيير. تبقى المفضلة في هذه الصفحة فقط وتضيع عند مغادرتها؛ فعّل التخزين المحلي للحفظ الدائم.');
                changed(); return false;
            }
            changed();
            return true;
        }
        function changed() {
            document.dispatchEvent(new CustomEvent('qaryati:favorites'));
            window.dispatchEvent(new Event('qaryati:favorites'));
        }
        // Keeps other open tabs in step.
        addEventListener('storage', event => { if (event.key === FAVORITES_KEY || event.key === null) { read(); changed(); } });
        read();
        return {
            list: () => [...memory],
            ids: () => memory.map(item => String(item.id)),
            has: id => memory.some(item => item.id === Number(id)),
            isPersistent: () => persistent,
            add(village) {
                if (!Number.isSafeInteger(Number(village.id)) || Number(village.id) < 1) return false;
                if (this.has(village.id)) return true;
                if (memory.length >= MAX_FAVORITES) { storageNotice('يمكن حفظ 500 قرية على الأكثر.'); return false; }
                return write([...memory, {id:Number(village.id), nameAr:village.nameAr || ''}]);
            },
            remove(id) { return write(memory.filter(item => item.id !== Number(id))); },
        };
    })();

    function paintFavoriteButton(button) {
        const on = favorites.has(Number(button.dataset.favoriteId));
        button.setAttribute('aria-pressed', String(on));
        button.querySelector('.star').textContent = on ? '★' : '☆';
        button.querySelector('.favorite-label').textContent = on ? 'في المفضلة' : 'أضف للمفضلة';
    }
    function favoriteButton(village) {
        const button = element('button', '', 'favorite-button');
        button.type = 'button';
        button.dataset.favoriteId = village.id;
        button.dataset.villageId = village.id;
        button.setAttribute('aria-label', 'المفضلة: ' + village.nameAr);
        const star = element('span', '', 'star');
        star.setAttribute('aria-hidden', 'true');
        button.append(star, element('span', '', 'favorite-label'));
        paintFavoriteButton(button);
        button.addEventListener('click', () => {
            if (favorites.has(village.id)) { if (favorites.remove(village.id)) toast('أزيلت ' + village.nameAr + ' من المفضلة.'); }
            else if (favorites.add(village)) toast('أضيفت ' + village.nameAr + ' إلى المفضلة.');
        });
        return button;
    }
    document.addEventListener('qaryati:favorites', () => document.querySelectorAll('[data-favorite-id]').forEach(paintFavoriteButton));
    favorites.button = (id, nameAr) => favoriteButton({id:Number(id), nameAr});

    function villageCard(village) {
        const card = element('article', '', 'card village-card');
        card.append(element('h3', village.nameAr));
        if (village.nameEn) {
            const english = element('p', village.nameEn, 'english');
            english.dir = 'ltr';
            english.style.textAlign = 'right';
            card.append(english);
        }
        card.append(element('span', regionLabel(village), 'governorate-tag'));
        const classification=element('p', localityTypeLabel(village.localityType) + ' · ' + historicalStatusLabel(village.historicalStatus), 'locality-classification');
        card.append(classification);
        const actions = element('div', '', 'actions');
        const link = (text, href, className) => {
            const anchor = element('a', text, className);
            anchor.href = href;
            anchor.setAttribute('aria-label', text + ': ' + village.nameAr);
            actions.append(anchor);
        };
        const id = encodeURIComponent(village.id);
        link('الملف الكامل', '/village.html?id=' + id, 'btn');
        // Search results do not say whether a location exists, so only a known absence hides this link.
        if (village.locationAvailable !== false) link('على الخريطة', '/map.html?village=' + id);
        link('مقارنة', '/compare.html?a=' + id);
        actions.append(favoriteButton(village));
        card.append(actions);
        return card;
    }

    /* ---------- Confirmation of high-impact actions ---------- */
    function confirmAction(text, acceptLabel, {danger = false} = {}) {
        return new Promise(resolve => {
            const dialog = element('dialog', '', 'confirm-dialog');
            const accept = element('button', acceptLabel, 'confirm-accept' + (danger ? ' danger' : ''));
            const cancel = element('button', 'إلغاء', 'confirm-cancel secondary');
            accept.type = cancel.type = 'button';
            const actions = element('div', '', 'actions');
            actions.append(accept, cancel);
            dialog.append(element('p', text), actions);
            let result = false;
            accept.addEventListener('click', () => { result = true; dialog.close(); });
            cancel.addEventListener('click', () => dialog.close());
            dialog.addEventListener('close', () => { dialog.remove(); resolve(result); });
            document.body.append(dialog);
            dialog.showModal();
            cancel.focus();
        });
    }

    /* ---------- Arabic form validation messages ---------- */
    function fieldMessage(input) {
        const v = input.validity;
        if (v.valueMissing) return 'هذا الحقل مطلوب.';
        if (v.typeMismatch && input.type === 'email') return 'أدخل بريدًا إلكترونيًا صحيحًا.';
        if (v.tooShort) return `أدخل ${input.minLength} حرفًا على الأقل.`;
        if (v.tooLong) return `لا يمكن تجاوز ${input.maxLength} حرفًا.`;
        if (v.rangeUnderflow || v.rangeOverflow) return `القيمة يجب أن تكون بين ${input.min} و${input.max}.`;
        if (v.stepMismatch) return 'استخدم 6 منازل عشرية على الأكثر.';
        if (v.badInput) return 'أدخل رقمًا صحيحًا.';
        return '';
    }
    /** Shows each problem under its field, tied to it for screen readers, instead of a browser bubble. */
    function arabicValidation(form) {
        for (const input of form.querySelectorAll('input, select, textarea')) {
            const clear = () => {
                input.setCustomValidity('');
                input.classList.remove('has-error');
                input.removeAttribute('aria-invalid');
                input.removeAttribute('aria-describedby');
                input.parentElement.querySelector(':scope > .field-error[data-for="' + input.name + '"]')?.remove();
            };
            input.addEventListener('invalid', event => {
                event.preventDefault();
                clear();
                const text = fieldMessage(input);
                input.setCustomValidity(text);
                input.classList.add('has-error');
                input.setAttribute('aria-invalid', 'true');
                const error = element('p', text, 'field-error');
                error.dataset.for = input.name;
                error.id = (form.id || 'form') + '-' + input.name + '-error';
                input.setAttribute('aria-describedby', error.id);
                input.after(error);
                // Blocking the bubble also blocks the browser's move to the first bad field.
                if (form.querySelector(':invalid') === input) input.focus();
            });
            input.addEventListener('input', clear);
            input.addEventListener('change', clear);
        }
    }

    /* ---------- Recently viewed: this browser only ---------- */
    const RECENT_KEY = 'qaryati.recent.v1';
    const MAX_RECENT = 6;
    const recent = {
        list() {
            try {
                const stored = JSON.parse(localStorage.getItem(RECENT_KEY) ?? '[]');
                return validFavorites(stored).filter(item => item.nameAr).slice(0, MAX_RECENT);
            } catch {
                return [];
            }
        },
        add(village) {
            const list = [{id: village.id, nameAr: village.nameAr}, ...this.list().filter(item => item.id !== village.id)].slice(0, MAX_RECENT);
            try { localStorage.setItem(RECENT_KEY, JSON.stringify(list)); } catch { /* A convenience only. */ }
        },
        clear() {
            try { localStorage.removeItem(RECENT_KEY); } catch { /* Nothing was stored. */ }
        },
    };
    /** Fills a section with links to recent villages, or hides it when there are none. */
    function renderRecent(section) {
        const list = section.querySelector('ul');
        const items = recent.list();
        section.hidden = !items.length;
        list.replaceChildren(...items.map(item => {
            const row = element('li');
            const anchor = element('a', item.nameAr);
            anchor.href = '/village.html?id=' + encodeURIComponent(item.id);
            row.append(anchor);
            return row;
        }));
    }

    /* ---------- Search suggestions from real records ---------- */
    let suggestionNames;
    function attachSuggestions(input) {
        const listId = input.id + '-suggestions';
        const datalist = element('datalist');
        datalist.id = listId;
        input.after(datalist);
        input.setAttribute('list', listId);
        input.addEventListener('focus', async () => {
            suggestionNames ??= fetchJson('/api/v1/villages/map')
                .then(data => [...new Set(data.villages.flatMap(village => [village.nameAr, village.nameEn]).filter(Boolean))])
                .catch(() => { suggestionNames = undefined; return []; });
            const names = await suggestionNames;
            if (datalist.options.length) return;
            datalist.replaceChildren(...names.map(name => { const option = element('option'); option.value = name; return option; }));
        }, {once: false});
    }

    /* ---------- Session across pages ---------- */
    // The login itself is an HttpOnly cookie that scripts cannot read. Only the name and role are kept
    // here, to draw the header without a flash, and the server's answer replaces them on every page.
    const ACCOUNT_KEY = 'qaryati.account';
    const ROLES = ['VISITOR', 'EDITOR', 'VERIFIER', 'ADMIN'];
    const ROLE_LABELS = {VISITOR: 'زائر', EDITOR: 'محرر', VERIFIER: 'مدقق', ADMIN: 'مسؤول'};
    function cachedAccount() {
        try {
            const stored = JSON.parse(sessionStorage.getItem(ACCOUNT_KEY));
            return ROLES.includes(stored?.role) ? {displayName: String(stored.displayName ?? ''), role: stored.role} : null;
        } catch {
            return null;
        }
    }
    let account = cachedAccount();
    const auth = (() => {
        // Tokens written by the previous version of this site.
        try { sessionStorage.removeItem('qaryati.token'); sessionStorage.removeItem('qaryati.role'); } catch { /* Nothing was stored. */ }
        function set(user) {
            account = user ? {displayName: user.displayName, role: user.role} : null;
            try {
                if (account) sessionStorage.setItem(ACCOUNT_KEY, JSON.stringify(account));
                else sessionStorage.removeItem(ACCOUNT_KEY);
            } catch { /* The header is simply redrawn after the next check. */ }
            renderNav();
            renderAccount();
            document.dispatchEvent(new CustomEvent('qaryati:auth', {detail: {user}}));
        }
        /** The server decides. A network failure keeps what is on screen until the next check. */
        async function refresh() {
            try {
                const response = await fetch('/api/v1/auth/session', {cache: 'no-store'});
                if (!response.ok) return {known: false, user: null};
                const data = await response.json();
                const user = data.authenticated ? data.user : null;
                set(user);
                return {known: true, user};
            } catch {
                return {known: false, user: null};
            }
        }
        async function logout() {
            let response;
            try {
                response = await fetch('/api/v1/auth/logout', {method: 'POST', headers: {'X-Qaryati-Request': '1'}, cache: 'no-store'});
            } catch {
                throw Error('تعذر الاتصال بالخادم، لذلك ما زلت مسجل الدخول. حاول تسجيل الخروج مجددًا.');
            }
            // 401 means the session had already ended.
            if (!response.ok && response.status !== 401) throw Error('تعذر تسجيل الخروج. حاول مرة أخرى.');
            set(null);
        }
        return {set, refresh, logout, cached: () => account, ready: null, csrfHeaders: {'X-Qaryati-Request': '1'}};
    })();

    const accountBox = element('div', '', 'account-box');
    function renderAccount() {
        if (!account) {
            const signIn = element('a', 'تسجيل الدخول', 'btn outline');
            signIn.href = '/review.html#loginForm';
            const signUp = element('a', 'إنشاء حساب');
            signUp.href = '/review.html#registerForm';
            accountBox.replaceChildren(signIn, signUp);
            return;
        }
        const name = element('a', '', 'account-name');
        name.href = '/review.html#accountSection';
        name.append(element('strong', account.displayName), element('span', ROLE_LABELS[account.role]));
        const out = element('button', 'خروج', 'outline');
        out.type = 'button';
        out.id = 'headerLogout';
        out.addEventListener('click', async () => {
            out.disabled = true;
            try { await auth.logout(); toast('تم تسجيل الخروج.'); } catch (error) { toast(error.message); out.disabled = false; }
        });
        accountBox.replaceChildren(name, out);
    }

    /* ---------- Header and footer ---------- */
    const NAV_ITEMS = [
        {href: '/', label: 'الرئيسية'},
        {href: '/villages.html', label: 'استكشف التجمعات'},
        {href: '/map.html', label: 'خريطة التجمعات'},
        {href: '/compare.html', label: 'مقارنة التجمعات'},
        {href: '/favorites.html', label: 'المفضلة'},
        {href: '/statistics.html', label: 'الإحصائيات'},
        {href: '/review.html#accountSection', label: 'حسابي'},
        {href: '/review.html#editorSection', label: 'اقتراح تعديل'},
        {href: '/review.html#reviewSection', label: 'مراجعة الطلبات', roles: ['VERIFIER', 'ADMIN']},
        {href: '/review.html#adminSection', label: 'الإدارة', roles: ['ADMIN']},
    ];
    const SEARCHLESS_PAGES = ['/', '/index.html', '/villages.html'];
    const nav = element('nav', '', 'site-nav');
    nav.id = 'siteNav';
    nav.setAttribute('aria-label', 'التنقل الرئيسي');

    function isCurrent(item) {
        const [path, hash] = item.href.split('#');
        const here = location.pathname === '/index.html' ? '/' : location.pathname;
        if (path !== here) return false;
        return !hash || (location.hash || '#accountSection') === '#' + hash;
    }
    function renderNav() {
        const list = element('ul');
        for (const item of NAV_ITEMS) {
            if (item.roles && !item.roles.includes(account?.role)) continue;
            const link = element('a', item.label);
            link.href = item.href;
            link.dataset.navPage = ({'/':'home','/villages.html':'discover','/map.html':'map','/compare.html':'compare','/favorites.html':'favorites','/statistics.html':'statistics','/review.html#accountSection':'account','/review.html#editorSection':'editor','/review.html#reviewSection':'review','/review.html#adminSection':'admin'})[item.href];
            if (isCurrent(item)) link.setAttribute('aria-current', 'page');
            const row = element('li');
            row.append(link);
            list.append(row);
        }
        list.className = 'nav-links'; list.id = 'navLinks'; nav.replaceChildren(list);
    }

    function buildHeader() {
        const skip = element('a', 'تخطَّ إلى المحتوى', 'skip-link');
        skip.href = '#' + (document.querySelector('main')?.id || 'main');
        const header = element('header', '', 'site-header');
        const inner = element('div', '', 'site-header-inner');
        const brand = element('a', 'قريتي', 'brand');
        brand.href = '/';
        brand.append(element('small', 'منصة التجمعات الفلسطينية'));
        inner.append(brand);
        if (!SEARCHLESS_PAGES.includes(location.pathname)) {
            const form = element('form', '', 'site-search');
            form.action = '/villages.html';
            form.setAttribute('role', 'search');
            form.setAttribute('aria-label', 'البحث في دليل التجمعات');
            const input = element('input');
            input.type = 'search';
            input.name = 'name';
            input.id = 'siteSearch';
            input.placeholder = 'ابحث عن تجمع…';
            input.setAttribute('aria-label', 'ابحث عن تجمع في دليل التجمعات');
            form.append(input, element('button', 'بحث'));
            inner.append(form);
        }
        inner.append(accountBox);
        const toggle = element('button', 'القائمة', 'menu-toggle nav-toggle');
        toggle.type = 'button';
        toggle.setAttribute('aria-expanded', 'false');
        toggle.setAttribute('aria-controls', nav.id);
        const setOpen = open => {
            nav.classList.toggle('is-open', open);
            toggle.setAttribute('aria-expanded', String(open));
        };
        toggle.addEventListener('click', () => setOpen(!nav.classList.contains('is-open')));
        // Links within review.html do not reload the page, so the menu has to close itself.
        nav.addEventListener('click', event => { if (event.target.closest('a')) setOpen(false); });
        document.addEventListener('keydown', event => {
            if (event.key === 'Escape' && nav.classList.contains('is-open')) { setOpen(false); toggle.focus(); }
        });
        inner.append(toggle);
        header.append(inner, nav);
        document.body.prepend(skip, header);
    }
    function buildFooter() {
        const footer = element('footer', '', 'site-footer');
        const inner = element('div', '', 'site-footer-inner');
        const about = element('div');
        about.append(element('strong', 'قريتي'), element('p', 'منصة معرفية عن التجمعات الفلسطينية، كل معلومة فيها تُراجع قبل نشرها وتُعرض مع مصدرها.'));
        const note = element('div');
        note.append(element('p', 'مشروع جامعي - Group 11'), element('p', 'بيانات الخريطة: OpenStreetMap وOpenFreeMap وOpenMapTiles.'));
        inner.append(about, note);
        footer.append(inner);
        document.body.append(footer);
    }

    buildHeader();
    renderNav();
    renderAccount();
    addEventListener('hashchange', renderNav);
    auth.ready = auth.refresh();
    // A page restored by the back button, or a tab returned to, may show a login that has since ended.
    addEventListener('pageshow', event => { if (event.persisted) auth.refresh(); });
    document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') auth.refresh(); });
    document.addEventListener('DOMContentLoaded', () => {
        document.querySelector('main')?.setAttribute('tabindex', '-1');
        buildFooter();
    });

    const link = (text, href, className) => { const node = element('a', text, className); node.href = href; return node; };
    const sourceLink = (parent, title, url) => { if (title) parent.append(sourceNode(title, url)); };
    return {element, el:element, MISSING, missing:MISSING, governorateLabel, localityTypeLabel, historicalStatusLabel, regionLabel, populationTypeLabel, locationVerified, formatNumber, safeHttpUrl, sourceNode, sourceLink, link,
        fetchJson, json:fetchJson, showState, toast, favorites, favoriteButton, villageCard, confirmAction, arabicValidation, auth, recent, renderRecent, attachSuggestions};
})();
