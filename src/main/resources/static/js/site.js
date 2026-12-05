'use strict';
// Shared by every page. Loaded at the start of <body> so the header appears before the content.
window.Qaryati = (() => {
    const {authored, bind, nameNode, name: localityName, number: formatNumber} = QaryatiI18n;
    const assetPrefix = document.currentScript?.getAttribute('src')
        ?.match(/^(\/assets\/[a-f0-9]{64})\/js\/site\.js$/)?.[1] ?? '';
    const assetUrl = path => assetPrefix + path;
    const element = (tag, text, className) => {
        const node = document.createElement(tag);
        node.textContent = text ?? '';
        if (className) node.className = className;
        return node;
    };
    const MISSING = 'لا تتوفر معلومات موثقة';
    const GOVERNORATES = {Nablus:'نابلس',Jenin:'جنين',Bethlehem:'بيت لحم',Salfit:'سلفيت',Hebron:'الخليل',Jerusalem:'القدس',Ramallah:'رام الله والبيرة','Ramallah and Al-Bireh':'رام الله والبيرة',Tulkarm:'طولكرم',Qalqilya:'قلقيلية',Tubas:'طوباس',Jericho:'أريحا',Gaza:'غزة','North Gaza':'شمال غزة','Deir al-Balah':'دير البلح','Khan Yunis':'خان يونس',Rafah:'رفح',Acre:'عكا',Haifa:'حيفا',Safad:'صفد',Tiberias:'طبريا',Nazareth:'الناصرة',Beisan:'بيسان',Jaffa:'يافا',Ramle:'الرملة',Beersheba:'بئر السبع'};
    const governorateLabel = name => GOVERNORATES[name] || name || 'غير محددة';
    const localityTypeLabel = type => ({CITY:'مدينة',TOWN:'بلدة',VILLAGE:'قرية',HAMLET:'تجمع صغير',CAMP:'مخيم',OTHER:'نوع آخر'}[type] || 'النوع غير موثق');
    async function applyCoverageOptions(region, governorate, district, signal) {
        const data = await fetchJson('/api/v1/villages/coverage?' + new URLSearchParams({geographicRegion:region}), {signal});
        if (signal.aborted) return;
        for (const [select, entries] of [[governorate,data.governorates], [district,data.historicalDistricts]]) {
            const selected = select.value;
            select.replaceChildren(select.options[0], ...entries.map(name => new Option(governorateLabel(name),name)));
            select.value = entries.includes(selected) ? selected : '';
        }
    }
    const historicalStatusLabel = status => ({CURRENT:'تجمع معاصر',HISTORICAL:'تاريخي',DEPOPULATED:'مهجّر',DESTROYED:'مدمّر',UNKNOWN:'الحالة غير موثقة'}[status] || 'الحالة غير موثقة');
    const regionLabel = locality => locality.governorate ? 'محافظة ' + governorateLabel(locality.governorate)
        : locality.historicalDistrict ? 'قضاء تاريخي: ' + governorateLabel(locality.historicalDistrict) : 'المنطقة غير موثقة';
    const geographicRegionLabel = region => ({WEST_BANK:'الضفة الغربية', GAZA_STRIP:'قطاع غزة',
        PALESTINE_1948:'أراضي 1948'}[region] || '');
    const populationTypeLabel = type => ({CENSUS:'تعداد',ESTIMATE:'تقدير',PROJECTION:'إسقاط سكاني'}[type] || 'طريقة العدّ غير مذكورة');
    // V8 APIs had no verified flag. Only V7's five documented OSM citations get this
    // compatibility treatment; an explicit false from V9 always remains unverified.
    const legacyLocationUrls=new Set(['432172454','431635457','332778921','332784993','333122688'].map(id=>'https://www.openstreetmap.org/node/'+id));
    const locationVerified=locality=>Boolean(locality?.latitude!=null && locality?.longitude!=null && locality.locationSource &&
        (locality.locationSource.verified===true || (locality.locationSource.verified===undefined && legacyLocationUrls.has(locality.locationSource.url))));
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
            const link = authored(element('a', title));
            link.href = safe;
            link.target = '_blank';
            link.rel = 'noopener noreferrer';
            line.append(link);
        } else {
            line.append(authored(element('bdi', title)));
        }
        return line;
    }

    async function fetchJson(url, options) {
        let response;
        try {
            response = await fetch(url, options);
        } catch (error) {
            if (error.name === 'AbortError') throw error;
            throw Error('تعذر الاتصال بالخادم. حاول مجددًا.');
        }
        if (response.status === 404) { const missing = Error('السجل المطلوب غير موجود.'); missing.status = 404; throw missing; }
        if (!response.ok) throw Error('تعذر تحميل البيانات. حاول مجددًا.');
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
            valid.push({id: item.id, nameAr: typeof item.nameAr === 'string' ? item.nameAr.slice(0, 150) : '',
                ...(typeof item.nameEn === 'string' ? {nameEn: item.nameEn.slice(0, 150)} : {})});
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
                storageNotice('تعذر فتح المفضلة المحفوظة.');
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
                storageNotice('ستبقى المفضلة في هذه الصفحة فقط.');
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
                return write([...memory, {id:Number(village.id), nameAr:village.nameAr || '', nameEn:village.nameEn}]);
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
        bind(button, () => button.setAttribute('aria-label', 'المفضلة: ' + localityName(village)));
        const star = element('span', '', 'star');
        star.setAttribute('aria-hidden', 'true');
        button.append(star, element('span', '', 'favorite-label'));
        paintFavoriteButton(button);
        button.addEventListener('click', () => {
            if (favorites.has(village.id)) { if (favorites.remove(village.id)) toast('أزيلت ' + localityName(village) + ' من المفضلة.'); }
            else if (favorites.add(village)) toast('أضيفت ' + localityName(village) + ' إلى المفضلة.');
        });
        return button;
    }
    document.addEventListener('qaryati:favorites', () => document.querySelectorAll('[data-favorite-id]').forEach(paintFavoriteButton));
    favorites.button = (id, nameAr) => favoriteButton({id:Number(id), nameAr});

    function villageCard(village) {
        const card = element('article', '', 'card village-card');
        appendLocalityCover(card, village);
        card.append(nameNode(element('h3'), village));
        if (village.nameEn) {
            const english = element('p', '', 'english');
            const name = nameNode(element('bdi'), village, {secondary: true});
            english.append(name);
            card.append(english);
        }
        card.append(element('span', regionLabel(village), 'governorate-tag'));
        const classification=element('p', localityTypeLabel(village.localityType) + ' · ' + historicalStatusLabel(village.historicalStatus), 'locality-classification');
        card.append(classification);
        const actions = element('div', '', 'actions');
        const link = (text, href, className) => {
            const anchor = element('a', text, className);
            anchor.href = href;
            bind(anchor, () => anchor.setAttribute('aria-label', QaryatiI18n.translate(text) + ': ' + localityName(village)));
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
                QaryatiI18n.unbind(input);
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
                QaryatiI18n.bind(input, () => input.setCustomValidity(QaryatiI18n.translate(text)));
                input.classList.add('has-error');
                input.setAttribute('aria-invalid', 'true');
                const error = element('p', text, 'field-error');
                error.dataset.for = input.name;
                error.id = (form.id || 'form') + '-' + input.name + '-error';
                input.setAttribute('aria-describedby', error.id);
                input.after(error);
                // Blocking the bubble also blocks the browser's move to the first bad field.
                if (form.querySelector('input:invalid,select:invalid,textarea:invalid') === input) input.focus();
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
            const list = [{id: village.id, nameAr: village.nameAr, nameEn: village.nameEn},
                ...this.list().filter(item => item.id !== village.id)].slice(0, MAX_RECENT);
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
            const anchor = nameNode(element('a'), item);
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
    // The HttpOnly cookie stays out of JavaScript. Each page confirms its account
    // with the server; stored display names/roles never authorize or draw account actions.
    const ACCOUNT_KEY = 'qaryati.account';
    const ROLES = ['VISITOR', 'EDITOR', 'VERIFIER', 'ADMIN'];
    const ROLE_LABELS = {VISITOR: 'زائر', EDITOR: 'محرر', VERIFIER: 'مدقق', ADMIN: 'مسؤول'};
    let account = null;
    const auth = (() => {
        // Remove obsolete display/token caches without ever reading them as identity.
        try { sessionStorage.removeItem(ACCOUNT_KEY); sessionStorage.removeItem('qaryati.token'); sessionStorage.removeItem('qaryati.role'); } catch { /* Storage is optional. */ }
        let status = 'loading', error = null, refreshing = false, reason = 'session';
        let generation = 0, refreshFlight = null, mutation = null;
        const snapshot = () => ({status, known: status === 'authenticated' || status === 'anonymous',
            user: status === 'authenticated' ? account : null, error, refreshing, pending: mutation !== null, reason});
        function notifyState() {
            renderNav();
            renderAccount();
            document.dispatchEvent(new CustomEvent('qaryati:auth-state', {detail: snapshot()}));
        }
        function invalidateRefresh() {
            generation++;
            refreshFlight?.controller.abort();
            refreshFlight = null;
            refreshing = false;
        }
        function serverUser(user) {
            if (!user || !Number.isSafeInteger(user.id) || user.id < 1 || !ROLES.includes(user.role)
                    || typeof user.displayName !== 'string' || typeof user.email !== 'string') {
                throw Error('تعذر التحقق من بيانات الحساب. أعد المحاولة.');
            }
            return Object.freeze({id: user.id, displayName: user.displayName, email: user.email, role: user.role});
        }
        function set(user, options = {}) {
            const confirmed = user === null ? null : serverUser(user);
            const transition = options.reason || (!confirmed && account ? 'expired' : 'session');
            invalidateRefresh();
            account = confirmed;
            status = account ? 'authenticated' : 'anonymous';
            error = null;
            reason = transition;
            notifyState();
            document.dispatchEvent(new CustomEvent('qaryati:auth', {detail: snapshot()}));
            return snapshot();
        }
        /** Share one request; a late response cannot replace a later login/logout. */
        function refresh() {
            if (mutation) return Promise.resolve(snapshot());
            if (refreshFlight) return refreshFlight.promise;
            const flight = {generation: ++generation, controller: new AbortController(), promise: null};
            refreshFlight = flight;
            refreshing = true;
            error = null;
            if (status === 'error') status = 'loading';
            flight.promise = Promise.resolve().then(async () => {
                const timeout = setTimeout(() => flight.controller.abort(), 10000);
                try {
                    const response = await fetch('/api/v1/auth/session', {cache: 'no-store',
                        credentials: 'same-origin', signal: flight.controller.signal});
                    if (!response.ok) throw Error('Session check failed');
                    const data = await response.json();
                    if (typeof data.authenticated !== 'boolean') throw Error('Invalid session response');
                    const user = data.authenticated ? serverUser(data.user) : null;
                    if (flight.generation !== generation) return snapshot();
                    return set(user, {reason: !user && account ? 'expired' : 'session'});
                } catch {
                    if (flight.generation !== generation) return snapshot();
                    status = 'error';
                    refreshing = false;
                    error = 'تعذر التحقق من الجلسة. أعد المحاولة.';
                    notifyState();
                    return snapshot();
                } finally {
                    clearTimeout(timeout);
                    if (refreshFlight === flight) refreshFlight = null;
                }
            });
            notifyState();
            return flight.promise;
        }
        /** One pending account mutation across the card and shared header. */
        function acquireMutation() {
            if (mutation) return null;
            invalidateRefresh();
            const ticket = {};
            mutation = ticket;
            notifyState();
            return () => {
                if (mutation !== ticket) return;
                mutation = null;
                notifyState();
            };
        }
        async function logout() {
            const release = acquireMutation();
            if (!release) throw Error('انتظر اكتمال الطلب الحالي ثم حاول مجددًا.');
            const controller = new AbortController();
            const timeout = setTimeout(() => controller.abort(), 10000);
            try {
                let response;
                try {
                    response = await fetch('/api/v1/auth/logout', {method: 'POST', credentials: 'same-origin',
                        headers: {'X-Qaryati-Request': '1'}, cache: 'no-store', signal: controller.signal});
                } catch {
                    throw Error('تعذر الاتصال بالخادم، لذلك لم يتم تأكيد تسجيل الخروج. حاول مجددًا.');
                }
                // 401 confirms the session already ended; a failure never claims logout.
                if (!response.ok && response.status !== 401) throw Error('تعذر تسجيل الخروج. حاول مرة أخرى.');
                set(null, {reason: 'logout'});
            } finally {
                clearTimeout(timeout);
                release();
            }
        }
        return {set, refresh, logout, snapshot, acquireMutation,
            cached: () => status === 'authenticated' ? account : null, ready: null,
            csrfHeaders: Object.freeze({'X-Qaryati-Request': '1'})};
    })();

    const accountBox = element('div', '', 'account-box');
    accountBox.setAttribute('aria-live', 'polite');
    function renderAccount() {
        const state = auth.snapshot();
        accountBox.setAttribute('aria-busy', String(state.refreshing || state.pending));
        if (state.status === 'loading' || state.status === 'error') {
            accountBox.dataset.accountKey = '';
            const message = element('span', state.status === 'loading' ? 'جارٍ التحقق من الجلسة…' : 'تعذر التحقق من الجلسة');
            message.setAttribute('role', 'status');
            if (state.status === 'error') {
                const retry = element('button', 'إعادة المحاولة', 'outline');
                retry.type = 'button';
                retry.id = 'headerSessionRetry';
                retry.addEventListener('click', async () => {
                    const hadFocus = document.activeElement === retry;
                    await auth.refresh();
                    if (hadFocus && document.activeElement === document.body) accountBox.querySelector('a, button')?.focus();
                });
                accountBox.replaceChildren(message, retry);
            } else accountBox.replaceChildren(message);
            return;
        }
        if (state.status === 'anonymous') {
            if (accountBox.dataset.accountKey === 'anonymous') {
                for (const link of accountBox.querySelectorAll('a')) {
                    link.setAttribute('aria-disabled', String(state.pending));
                    link.tabIndex = state.pending ? -1 : 0;
                }
                return;
            }
            const signIn = element('a', 'تسجيل الدخول', 'btn outline');
            signIn.href = '/review.html?mode=login#accountSection';
            const signUp = element('a', 'إنشاء حساب', 'btn');
            signUp.href = '/review.html?mode=register#accountSection';
            for (const link of [signIn, signUp]) {
                link.setAttribute('aria-disabled', String(state.pending));
                link.tabIndex = state.pending ? -1 : 0;
                link.addEventListener('click', event => {
                    if (auth.snapshot().pending) { event.preventDefault(); toast('انتظر اكتمال الطلب الحالي.'); }
                });
            }
            accountBox.dataset.accountKey = 'anonymous';
            accountBox.replaceChildren(signIn, signUp);
            return;
        }
        const key = JSON.stringify([account.id, account.displayName, account.role]);
        if (accountBox.dataset.accountKey === key) {
            const button = accountBox.querySelector('#headerLogout');
            button.disabled = state.pending;
            button.textContent = state.pending ? 'جارٍ التنفيذ…' : 'خروج';
            return;
        }
        const menu = element('details', '', 'account-menu');
        const name = element('summary', '', 'account-name');
        name.append(element('span', 'حسابي: ', 'visually-hidden'),
            authored(element('strong', account.displayName), {label: false}));
        const actions = element('div', '', 'account-menu-links');
        for (const [title, href] of [
            ['accountOverview','/identity.html?tab=overview'],
            ['accountProfile','/identity.html?tab=identity'],
            ['accountSettings','/identity.html?tab=settings']
        ]) {
            const link = element('a', '', 'account-menu-link');
            link.href = href;
            QaryatiI18n.bind(link, () => { link.textContent = QaryatiI18n.t('community.' + title); });
            actions.append(link);
        }
        menu.append(name, actions);
        menu.addEventListener('keydown', event => {
            if (event.key === 'Escape' && menu.open) { menu.open = false; name.focus(); }
        });
        const out = element('button', state.pending ? 'جارٍ التنفيذ…' : 'خروج', 'outline');
        out.type = 'button';
        out.id = 'headerLogout';
        out.disabled = state.pending;
        out.addEventListener('click', async () => {
            try { await auth.logout(); toast('تم تسجيل الخروج.'); } catch (error) { toast(error.message); }
            if (document.activeElement === document.body) accountBox.querySelector('a, button')?.focus();
        });
        accountBox.dataset.accountKey = key;
        const inbox = accountShortcut('messages','/identity.html?view=messages','✉');
        const notices = accountShortcut('notifications','/identity.html?view=notifications','🔔︎');
        actions.append(out);
        accountBox.replaceChildren(menu,inbox,notices);
        updateAccountBadges();
        loadPreferredLanguage(account.id);
    }

    document.addEventListener('pointerdown', event => {
        const menu = accountBox.querySelector('.account-menu[open]');
        if (menu && !menu.contains(event.target)) menu.open = false;
    });

    function loadPreferredLanguage(owner) {
        try { if(localStorage.getItem('qaryati.language')!==null) return; } catch { return; }
        void fetchJson('/api/v1/community/identity',{signal:AbortSignal.timeout(8000)}).then(profile=>{
            if(auth.snapshot().user?.id===owner && (profile.preferred_language==='ar' || profile.preferred_language==='en')
                    && localStorage.getItem('qaryati.language')===null) {
                QaryatiI18n.setLanguage(profile.preferred_language);
            }
        }).catch(()=>{});
    }

    function accountShortcut(key, href, icon) {
        const item=element('a','','btn outline account-shortcut');
        item.href=href;
        item.dataset.unread=key;
        const view = new URLSearchParams(location.search).get('view');
        if (['/identity.html','/community.html'].includes(location.pathname) && view === key) {
            item.setAttribute('aria-current','page');
        }
        const glyph=element('span',icon);
        glyph.setAttribute('aria-hidden','true');
        const title=element('span','','visually-hidden');
        item.append(glyph,title);
        QaryatiI18n.bind(title,()=>{title.textContent=QaryatiI18n.t('community.'+key);});
        return item;
    }

    function updateAccountBadges() {
        const shortcuts=[...accountBox.querySelectorAll('[data-unread]')];
        if (!shortcuts.length) return;
        void fetchJson('/api/v1/community/unread',{signal:AbortSignal.timeout(8000)}).then(counts=>{
            for (const shortcut of shortcuts) {
                if (!shortcut.isConnected) continue;
                shortcut.querySelector('.account-unread')?.remove();
                const count=counts[shortcut.dataset.unread];
                if(count>0) shortcut.append(element('bdi',QaryatiI18n.number(count),'account-unread'));
            }
        }).catch(()=>{});
    }
    document.addEventListener('qaryati:unread',updateAccountBadges);
    window.addEventListener('focus',updateAccountBadges);

    /* ---------- Header and footer ---------- */
    const NAV_ITEMS = [
        {href: '/', label: 'الرئيسية'},
        {href: '/villages.html', label: 'استكشف التجمعات'},
        {href: '/map.html', label: 'خريطة التجمعات'},
        {href: '/community.html', label: 'مجتمع قريتي'},
        {href: '/compare.html', label: 'مقارنة التجمعات'},
        {href: '/favorites.html', label: 'المفضلة', guestsOnly: true},
        {href: '/about.html', label: 'عن قريتي'},
    ];
    const SEARCHLESS_PAGES = ['/', '/index.html', '/villages.html', '/map.html'];
    const nav = element('nav', '', 'site-nav');
    nav.id = 'siteNav';
    nav.setAttribute('aria-label', 'التنقل الرئيسي');

    function isCurrent(item) {
        const [path, hash] = item.href.split('#');
        const here = location.pathname === '/index.html' ? '/' : location.pathname;
        if (path !== here) return false;
        const aliases = {account:'accountSection','edit-request':'editorSection','my-requests':'mineSection','review-queue':'reviewSection',permissions:'adminSection'};
        const currentHash = location.hash.slice(1) || 'accountSection';
        return !hash || (aliases[currentHash] || currentHash) === hash;
    }
    let navSignature;
    function renderNav() {
        const role = auth.cached()?.role;
        const signature = [role, location.pathname, location.hash].join('|');
        if (signature === navSignature) return;
        navSignature = signature;
        const list = element('ul');
        for (const item of NAV_ITEMS) {
            if (item.guestsOnly && role) continue;
            const link = element('a', item.label);
            link.href = item.href;
            if (item.href === '/community.html') {
                QaryatiI18n.bind(link, () => { link.textContent = QaryatiI18n.t('community.navLabel'); });
            }
            link.dataset.navPage = ({'/':'home','/villages.html':'discover','/map.html':'map','/community.html':'community','/compare.html':'compare','/favorites.html':'favorites','/about.html':'about'})[item.href];
            if (isCurrent(item)) link.setAttribute('aria-current', 'page');
            const row = element('li');
            row.append(link);
            list.append(row);
        }
        list.className = 'nav-links'; list.id = 'navLinks'; nav.replaceChildren(list);
    }

    function languageSwitch() {
        const group = element('div', '', 'language-switch');
        group.setAttribute('role', 'group');
        group.setAttribute('translate', 'no');
        const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
        svg.setAttribute('viewBox', '0 0 24 24');
        svg.setAttribute('aria-hidden', 'true');
        svg.setAttribute('fill', 'none');
        svg.setAttribute('stroke', 'currentColor');
        svg.setAttribute('stroke-width', '1.5');
        const circle = document.createElementNS(svg.namespaceURI, 'circle');
        for (const [key, value] of Object.entries({cx:12, cy:12, r:9})) circle.setAttribute(key, value);
        const lines = document.createElementNS(svg.namespaceURI, 'path');
        lines.setAttribute('d', 'M3 12h18M12 3c5 5 5 13 0 18-5-5-5-13 0-18Z');
        svg.append(circle, lines);
        group.append(svg);
        for (const [language, label, fullName] of [['ar', 'عربي', 'العربية'], ['en', 'EN', 'English']]) {
            const button = element('button', label);
            button.type = 'button';
            button.lang = language;
            button.dataset.language = language;
            button.setAttribute('aria-label', fullName);
            button.addEventListener('click', () => QaryatiI18n.setLanguage(language));
            group.append(button);
        }
        return bind(group, () => {
            group.setAttribute('aria-label', QaryatiI18n.t('shared.language'));
            for (const button of group.querySelectorAll('button')) {
                button.setAttribute('aria-pressed', String(button.dataset.language === QaryatiI18n.language));
            }
        });
    }

    function buildHeader() {
        const skip = element('a', 'تخطَّ إلى المحتوى', 'skip-link');
        skip.href = '#' + (document.querySelector('main')?.id || 'main');
        const header = element('header', '', 'site-header');
        const inner = element('div', '', 'site-header-inner');
        const brand = element('a', '', 'brand');
        brand.href = '/';
        const mark = element('span', '', 'brand-mark');
        mark.setAttribute('aria-hidden', 'true');
        const wordmark = element('span', 'قريتي', 'brand-wordmark');
        wordmark.append(element('small', 'أطلس التجمعات الفلسطينية'));
        brand.append(mark, wordmark);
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
        inner.append(languageSwitch());
        const toggle = element('button', 'القائمة', 'menu-toggle nav-toggle');
        toggle.type = 'button';
        toggle.setAttribute('aria-label', 'القائمة');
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
        const inner = element('div', '', 'site-footer-inner container');
        const intro = element('div', '', 'site-footer-intro');
        const brand = element('a', '', 'brand site-footer-brand');
        brand.href = '/';
        const mark = element('span', '', 'brand-mark');
        mark.setAttribute('aria-hidden', 'true');
        const wordmark = element('span', 'قريتي', 'brand-wordmark');
        wordmark.append(element('small', 'أطلس التجمعات الفلسطينية'));
        brand.append(mark, wordmark);
        intro.append(brand, element('p', 'نوثّق التجمعات الفلسطينية وتاريخها وتراثها، بمعلومات مسندة ومساهمات المجتمع.'));

        const column = (title, links) => {
            const block = element('nav', '', 'site-footer-nav');
            block.setAttribute('aria-label', title);
            const list = element('ul');
            for (const [text, href] of links) {
                const item = element('li');
                const anchor = element('a', text);
                anchor.href = href;
                item.append(anchor);
                list.append(item);
            }
            block.append(element('h2', title), list);
            return block;
        };
        inner.append(intro,
            column('استكشف', [['دليل التجمعات', '/villages.html'], ['الخريطة', '/map.html'], ['المقارنة', '/compare.html']]),
            column('المساهمة', [['ساهم بمعلومة', '/review.html#editorSection'], ['حسابي', '/review.html#accountSection']]),
            column('المنصة', [['عن قريتي', '/about.html'], ['آلية المراجعة', '/about.html#how']]));
        footer.append(inner);
        document.body.append(footer);
    }

    buildHeader();
    renderNav();
    renderAccount();
    addEventListener('hashchange', renderNav);
    document.addEventListener('qaryati:tabchange', renderNav);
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
    function localityPhoto(locality) {
        if (locality.nameAr === 'حارس' && locality.nameEn === 'Haris' && locality.governorate === 'Salfit') {
            return {
                src: '/images/haris-salfit.jpg',
                alt: 'قرية حارس كما تظهر من الجنوب الغربي',
                width: 960,
                height: 640,
                attribution: 'יעקב · 2016 · تصغير الصورة',
                creditUrl: 'https://commons.wikimedia.org/wiki/File:Hares9307.JPG',
                license: 'CC BY-SA 4.0',
                licenseUrl: 'https://creativecommons.org/licenses/by-sa/4.0/'
            };
        }
        if (locality.nameAr !== 'بتير' || locality.nameEn !== 'Battir' || locality.governorate !== 'Bethlehem') return null;
        return {
            src: '/images/battir-terraces.jpg',
            alt: 'مدرّجات بتير وبيوتها الحجرية',
            attribution: 'Labour Palestine · 2015',
            creditUrl: 'https://commons.wikimedia.org/wiki/File:Village_of_Battir.jpg',
            license: 'CC BY 2.0',
            licenseUrl: 'https://creativecommons.org/licenses/by/2.0/'
        };
    }
    function renderLocalityPhoto(figure, photo) {
        const image = figure.querySelector('img');
        image.src = photo.src;
        setPhotoAlt(image, photo);
        if (photo.width && photo.height) Object.assign(image, {width: photo.width, height: photo.height});
        else Object.assign(image, {width: 1280, height: 850});
        const author = figure.querySelector('[data-photo-credit]');
        author.textContent = photo.takenWhen || photo.displayOrder != null ? photo.attribution + ' · نسخة مصغّرة' : photo.attribution;
        const origin = safeHttpUrl(photo.creditUrl);
        if (origin) author.href = origin; else author.removeAttribute('href');
        author.rel = 'noopener noreferrer';
        const license = figure.querySelector('[data-photo-license]');
        license.textContent = photo.license;
        const rights = safeHttpUrl(photo.licenseUrl);
        if (rights) license.href = rights; else license.removeAttribute('href');
        license.rel = 'noopener noreferrer';
        const description = figure.querySelector('[data-photo-description]');
        if (description) {
            const parts = [
                photoContextLabel(photo) && element('span', photoContextLabel(photo)),
                photo.takenWhen ? authored(element('bdi', photo.takenWhen))
                    : photo.displayOrder != null && element('span', 'تاريخ التصوير غير معروف'),
                photo.caption && photoCaption(photo),
            ].filter(Boolean);
            description.replaceChildren(...parts.flatMap((part, index) => [...(index ? [' · '] : []), part]));
            description.hidden = !description.textContent;
        }
        figure.hidden = false;
    }
    function setPhotoAlt(image, photo) {
        QaryatiI18n.unbind(image);
        image.toggleAttribute('data-i18n-original-alt', photo.displayOrder != null);
        image.alt = photo.alt || '';
        if (photo.titleEn || photo.captionEn)
            QaryatiI18n.nameNode(image, {nameAr: photo.alt, nameEn: photo.titleEn || photo.captionEn}, {attribute:'alt'});
    }
    function photoCaption(photo, includeDate = false) {
        const text = (value) => [value, includeDate && photo.takenWhen].filter(Boolean).join(' · ');
        const caption = element('bdi', text(photo.caption ?? photo.alt));
        if (photo.captionEn) return QaryatiI18n.nameNode(caption, {nameAr:caption.textContent, nameEn:text(photo.captionEn)});
        return photo.displayOrder != null ? authored(caption) : caption;
    }
    function photoContextLabel(photo) {
        return ({
            CONFLICT_DOCUMENTATION: 'توثيق آثار الحرب',
            SURVIVING_SITE: 'صورة حديثة لبقايا الموقع',
            PRE_2023_GAZA: 'قبل حرب 2023',
            DOCUMENTARY_ONLY: 'صورة توثيقية',
            HISTORICAL_PHOTOGRAPH: 'صورة تاريخية',
            HISTORICAL_DETAIL: 'تفصيل تاريخي',
            HISTORICAL_AERIAL: 'صورة جوية تاريخية',
            MODERN_LOCALITY: 'صورة معاصرة',
            PRE_DEPOPULATION: 'قبل تهجير التجمع',
            OTTOMAN: 'العهد العثماني',
            BRITISH_MANDATE: 'الانتداب البريطاني'
        })[photo.photoContext] || (photo.photoKind === 'ARCHIVAL' ? 'صورة أرشيفية' : '');
    }
    const coverRequests = new Map();
    const coverCache = new Map();
    let coverTimer;

    function approvedPhoto(photo) {
        if (photo?.photoId && /^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/.test(photo.photoId)) {
            const prefix = '/api/v1/villages/photo-assets/' + photo.photoId;
            return photo.src === prefix+'/full.jpg' && photo.thumbnail === prefix+'/thumb.jpg'
                && (!photo.creditUrl || safeHttpUrl(photo.creditUrl)) && (!photo.licenseUrl || safeHttpUrl(photo.licenseUrl));
        }
        return photo && /^\/images\/localities\/[a-f0-9]{64}\.jpg$/.test(photo.src)
            && photo.thumbnail === photo.src.replace(/\.jpg$/, '-330.jpg')
            && safeHttpUrl(photo.creditUrl) && safeHttpUrl(photo.licenseUrl);
    }

    async function batchCovers() {
        const ids = [...coverRequests.keys()].slice(0, 30);
        if (!ids.length) return;
        const pending = ids.map(id => [id, coverRequests.get(id)]);
        ids.forEach(id => coverRequests.delete(id));
        if (coverRequests.size) coverTimer = setTimeout(batchCovers, 0);
        let approved = new Map();
        try {
            const photos = await fetchJson('/api/v1/villages/photo-covers?' + new URLSearchParams({ids: ids.join(',')}));
            approved = new Map(photos.filter(photo => approvedPhoto(photo) && photo.coverEligible !== false)
                .map(photo => [photo.villageId, photo]));
            pending.forEach(([id]) => coverCache.set(id, approved.get(id) ?? null));
        } catch { /* Legacy covers remain available on installations without the extension. */ }
        for (const [id, waiters] of pending) waiters.forEach(resolve => resolve(approved.get(id) ?? null));
    }

    async function loadLocalityCover(village) {
        const id = Number(village.id);
        if (!Number.isSafeInteger(id) || id <= 0) return localityPhoto(village);
        if (!coverCache.has(id)) {
            const approved = await new Promise(resolve => {
                if (!coverRequests.has(id)) coverRequests.set(id, []);
                coverRequests.get(id).push(resolve);
                clearTimeout(coverTimer);
                coverTimer = setTimeout(batchCovers, 0);
            });
            if (approved) return {...approved, src: approved.thumbnail};
        }
        const approved = coverCache.get(id);
        return approved ? {...approved, src: approved.thumbnail} : localityPhoto(village);
    }

    async function loadLocalityPhotos(village) {
        const legacy = localityPhoto(village);
        try {
            const data = await fetchJson('/api/v1/villages/' + encodeURIComponent(village.id) + '/photos');
            const photos = data.filter(approvedPhoto);
            if (photos.length) return photos.some(photo => photo.coverEligible !== false) || !legacy
                ? photos : [legacy, ...photos];
        } catch { /* Render the already-supported locally sourced cover. */ }
        return legacy ? [legacy] : [];
    }

    function appendLocalityCover(target, village) {
        loadLocalityCover(village).then(photo => {
            if (!target.isConnected) return;
            const noPhoto = () => target.prepend(element('p', 'لم تتوفر صورة غلاف موثّقة بعد.', 'locality-photo-placeholder'));
            if (!photo) { noPhoto(); return; }
            const figure = element('figure', '', 'locality-card-photo');
            const img = element('img');
            img.loading = 'lazy';
            img.decoding = 'async';
            img.addEventListener('error', () => { figure.remove(); noPhoto(); }, {once: true});
            const caption = element('figcaption');
            const description = element('span');
            description.dataset.photoDescription = '';
            const credit = element('a');
            const license = element('a');
            credit.dataset.photoCredit = license.dataset.photoLicense = '';
            caption.append(description, ' ', credit, ' · ', license);
            figure.append(img, caption);
            renderLocalityPhoto(figure, photo);
            target.prepend(figure);
        });
    }
    return {element, el:element, assetUrl, MISSING, missing:MISSING, governorateLabel, geographicRegionLabel, localityTypeLabel, historicalStatusLabel, regionLabel, populationTypeLabel, locationVerified, formatNumber, safeHttpUrl, sourceNode, sourceLink, link, applyCoverageOptions,
        fetchJson, json:fetchJson, showState, toast, favorites, favoriteButton, villageCard, localityPhoto,
        renderLocalityPhoto, setPhotoAlt, photoCaption, photoContextLabel, approvedPhoto, loadLocalityCover, loadLocalityPhotos, appendLocalityCover, confirmAction, arabicValidation, auth, recent, renderRecent, attachSuggestions};
})();
