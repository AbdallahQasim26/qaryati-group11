(() => {
    'use strict';
    const {el, link, json, sourceLink, geographicRegionLabel} = Qaryati;
    const $ = id => document.getElementById(id);
    const missing = 'لا تتوفر معلومات موثقة حاليًا';
    const PAGE_SIZE = 12;
    const placePath = id => '/api/v1/villages/' + encodeURIComponent(id);
    const pickers = [...document.querySelectorAll('[data-picker]')].map(card => ({
        card, input: card.querySelector('input'), search: card.querySelector('[data-search]'),
        panel: card.querySelector('[data-panel]'), list: card.querySelector('[role="listbox"]'),
        feedback: card.querySelector('[data-feedback]'), retry: card.querySelector('[data-retry]'),
        more: card.querySelector('[data-more]'), preview: card.querySelector('[data-selected]'),
        choice: null, rows: [], active: -1
    }));
    let operation;

    function say(message = '', error = false) {
        $('message').textContent = message;
        $('message').classList.toggle('error', error);
    }

    function updateActions() {
        const [first, second] = pickers.map(picker => picker.choice);
        const ready = first && second && first.id !== second.id;
        $('compareNow').disabled = !ready || Boolean(operation);
        $('swapCompare').disabled = !ready;
    }

    function savePair() {
        const params = new URLSearchParams();
        pickers.forEach(picker => {
            if (picker.choice) params.set(picker.card.dataset.picker, picker.choice.id);
        });
        history.replaceState(null, '', '/compare.html' + (params.size ? '?' + params : ''));
    }

    function resetResult() {
        QaryatiI18n.unbind($('yearNote'));
        operation?.abort();
        operation = undefined;
        const result = $('comparison');
        result.hidden = true;
        result.replaceChildren();
        result.removeAttribute('aria-busy');
        $('yearNote').hidden = true;
        say();
    }

    function close(picker) {
        clearTimeout(picker.timer);
        picker.request?.abort();
        picker.panel.hidden = true;
        picker.input.setAttribute('aria-expanded', 'false');
        picker.input.removeAttribute('aria-activedescendant');
        picker.active = -1;
    }

    function identity(village) {
        const node = el('div', '', 'compare-identity');
        node.append(QaryatiI18n.nameNode(el('strong'), village));
        if (village.nameEn) {
            const english = QaryatiI18n.nameNode(el('bdi'), village, {secondary: true});
            node.append(english);
        }
        const context = [geographicRegionLabel(village.geographicRegion), Qaryati.regionLabel(village)]
            .filter(Boolean).join(' · ');
        const facts = [Qaryati.localityTypeLabel(village.localityType), Qaryati.historicalStatusLabel(village.historicalStatus),
            village.verifiedOn ? 'هوية موثّقة' : null].filter(Boolean);
        node.append(el('small', context), el('small', facts.join(' · ')));
        return node;
    }

    function thumbnail(target, village) {
        const figure = el('span', '', 'compare-thumb');
        const pin = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
        const outline = document.createElementNS(pin.namespaceURI, 'path');
        pin.setAttribute('viewBox', '0 0 24 24');
        pin.setAttribute('aria-hidden', 'true');
        outline.setAttribute('d', 'M12 22s7-7 7-13A7 7 0 0 0 5 9c0 6 7 13 7 13z M15 9a3 3 0 1 1-6 0 3 3 0 0 1 6 0z');
        pin.append(outline);
        figure.append(pin);
        target.append(figure);
        if (!village) return;
        void Qaryati.loadLocalityCover(village).then(photo => {
            if (!photo || !figure.isConnected) return;
            const image = el('img');
            image.width = 72;
            image.height = 56;
            image.alt = '';
            image.loading = 'lazy';
            image.decoding = 'async';
            image.title = [photo.author, photo.license].filter(Boolean).join(' · ');
            image.addEventListener('error', () => image.remove(), {once:true});
            image.src = photo.src;
            figure.append(image);
        });
    }

    function drawChoice(picker) {
        const village = picker.choice;
        picker.preview.hidden = !village;
        picker.search.hidden = Boolean(village);
        picker.card.classList.toggle('has-choice', Boolean(village));
        picker.preview.replaceChildren();
        if (!village) return;
        const summary = el('div', '', 'compare-preview');
        Qaryati.appendLocalityCover(summary, village);
        summary.append(identity(village));
        const actions = el('div', '', 'actions');
        const change = el('button', 'تغيير التجمع', 'outline');
        const remove = el('button', 'إزالة', 'text-button');
        change.type = remove.type = 'button';
        change.onclick = () => {
            picker.preview.hidden = true;
            picker.search.hidden = false;
            picker.input.value = '';
            picker.input.focus();
            if (picker.panel.hidden) schedule(picker, true);
        };
        remove.onclick = () => {
            choose(picker, null);
            picker.input.focus();
        };
        actions.append(change, remove);
        picker.preview.append(summary, actions);
    }

    function syncOptions() {
        for (const picker of pickers) {
            const other = pickers.find(item => item !== picker).choice;
            [...picker.list.children].forEach((option, index) => {
                option.setAttribute('aria-disabled', String(other?.id === picker.rows[index]?.id));
            });
        }
    }

    function choose(picker, village) {
        if (village && pickers.some(item => item !== picker && item.choice?.id === village.id)) {
            picker.feedback.textContent = 'هذا التجمع مختار في البطاقة الأخرى. اختر تجمعًا مختلفًا.';
            return;
        }
        resetResult();
        close(picker);
        picker.choice = village;
        picker.input.value = '';
        drawChoice(picker);
        syncOptions();
        savePair();
        updateActions();
        if (village) {
            say('تم اختيار ' + QaryatiI18n.name(village) + '.');
            picker.preview.querySelector('button').focus({preventScroll:true});
        }
    }

    function setActive(picker, index) {
        picker.active = index;
        [...picker.list.children].forEach((option, i) => option.setAttribute('aria-selected', String(i === index)));
        const active = picker.list.children[index];
        if (active) {
            picker.input.setAttribute('aria-activedescendant', active.id);
            active.scrollIntoView({block:'nearest'});
        } else picker.input.removeAttribute('aria-activedescendant');
    }

    function addOptions(picker, rows) {
        for (const village of rows) {
            const option = el('li', '', 'compare-option');
            option.id = picker.list.id + '-' + village.id;
            option.setAttribute('role', 'option');
            option.setAttribute('aria-selected', 'false');
            thumbnail(option, village);
            option.append(identity(village));
            option.addEventListener('mousedown', event => event.preventDefault());
            option.addEventListener('click', () => choose(picker, village));
            picker.list.append(option);
        }
        syncOptions();
    }

    async function search(picker, page = 0) {
        picker.request?.abort();
        const request = picker.request = new AbortController();
        picker.feedback.textContent = 'جارٍ البحث…';
        picker.retry.hidden = picker.more.hidden = true;
        picker.list.setAttribute('aria-busy', 'true');
        if (!page) {
            picker.rows = [];
            picker.list.replaceChildren();
            setActive(picker, -1);
        }
        const name = picker.input.value.trim();
        try {
            const data = await json('/api/v1/villages/search?' + new URLSearchParams({name, page, size:PAGE_SIZE}), {signal:request.signal});
            if (request.signal.aborted || picker.request !== request || name !== picker.input.value.trim()) return;
            const newRows = data.villages.filter(row => !picker.rows.some(existing => existing.id === row.id));
            picker.rows.push(...newRows);
            addOptions(picker, newRows);
            picker.feedback.textContent = picker.rows.length ? Qaryati.formatNumber(data.totalElements) + ' نتيجة' : 'لا توجد تجمعات مطابقة.';
            picker.more.hidden = page + 1 >= data.totalPages;
            picker.more.onclick = () => { picker.input.focus(); void search(picker, page + 1); };
        } catch {
            if (request.signal.aborted) return;
            picker.feedback.textContent = 'تعذّر تحميل النتائج.';
            picker.retry.hidden = false;
            picker.retry.onclick = () => { picker.input.focus(); void search(picker, page); };
        } finally {
            if (picker.request === request) picker.list.removeAttribute('aria-busy');
        }
    }

    function schedule(picker, immediate = false) {
        clearTimeout(picker.timer);
        picker.request?.abort();
        picker.panel.hidden = false;
        picker.input.setAttribute('aria-expanded', 'true');
        picker.feedback.textContent = 'جارٍ البحث…';
        picker.rows = [];
        picker.list.replaceChildren();
        picker.more.hidden = picker.retry.hidden = true;
        setActive(picker, -1);
        if (immediate) void search(picker);
        else picker.timer = setTimeout(() => search(picker), 250);
    }

    function dismissOutside(target) {
        for (const picker of pickers) {
            if (picker.search.contains(target)) continue;
            close(picker);
            if (picker.choice && !picker.search.hidden) drawChoice(picker);
        }
    }

    // Keep the panel in place through a pointer click so adjacent controls do not move under it.
    let pointerInProgress = false;
    document.addEventListener('pointerdown', () => { pointerInProgress = true; }, {capture:true});
    const finishPointer = () => setTimeout(() => {
        pointerInProgress = false;
        dismissOutside(document.activeElement);
    }, 0);
    document.addEventListener('pointerup', finishPointer, {capture:true});
    document.addEventListener('pointercancel', finishPointer, {capture:true});
    document.addEventListener('click', () => dismissOutside(document.activeElement));

    for (const picker of pickers) {
        picker.input.addEventListener('focus', () => { if (picker.panel.hidden) schedule(picker, true); });
        picker.input.addEventListener('input', () => schedule(picker));
        picker.search.addEventListener('focusout', event => {
            if (!pointerInProgress) dismissOutside(event.relatedTarget);
        });
        picker.search.addEventListener('keydown', event => {
            if (event.key !== 'Escape' || picker.panel.hidden) return;
            event.preventDefault();
            close(picker);
            if (picker.choice) {
                drawChoice(picker);
                picker.preview.querySelector('button').focus({preventScroll:true});
            } else if (document.activeElement !== picker.input) {
                picker.input.focus();
                close(picker);
            }
        });
        picker.input.addEventListener('keydown', event => {
            if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
                event.preventDefault();
                if (picker.panel.hidden) { schedule(picker, true); return; }
                const total = picker.rows.length;
                if (total) setActive(picker, picker.active < 0 ? (event.key === 'ArrowDown' ? 0 : total - 1)
                    : (picker.active + (event.key === 'ArrowDown' ? 1 : total - 1)) % total);
            } else if (event.key === 'Enter' && !picker.panel.hidden) {
                event.preventDefault();
                if (picker.active >= 0) choose(picker, picker.rows[picker.active]);
            }
        });
    }

    function selectPair(pair) {
        resetResult();
        pickers.forEach((picker, index) => {
            close(picker);
            picker.choice = pair[index] ?? null;
            picker.input.value = '';
            drawChoice(picker);
        });
        savePair();
        updateActions();
    }

    async function suggestions() {
        try {
            const {villages} = await json('/api/v1/villages/search?size=30');
            const groups = Map.groupBy(villages.filter(v => v.governorate), v => v.governorate);
            const pairs = [...groups.values()].filter(group => group.length > 1).slice(0, 3).map(group => group.slice(0, 2));
            const cities = villages.filter(v => v.localityType === 'CITY');
            if (!pairs.length && cities.length > 1) pairs.push(cities.slice(0, 2));
            for (const pair of pairs) {
                const button = el('button', '', 'outline quick-pair');
                button.type = 'button';
                const names = el('strong');
                names.setAttribute('translate', 'no');
                QaryatiI18n.bind(names, () => {
                    const locale = QaryatiI18n.language;
                    names.textContent = locale === 'ar' ? pair.map(v => QaryatiI18n.name(v)).join(' و')
                        : new Intl.ListFormat(locale).format(pair.map(v => QaryatiI18n.name(v)));
                });
                button.append(names, el('small',
                    pair[0].governorate === pair[1].governorate ? Qaryati.regionLabel(pair[0]) : 'مدينتان'));
                button.onclick = () => { selectPair(pair); $('compareNow').focus(); };
                $('quickPairs').append(button);
            }
            $('quickCompare').hidden = !pairs.length;
        } catch { /* Search remains available when suggestions fail. */ }
    }



    function records(cell, items, render) {
        if (!items?.length) { cell.append(el('p', missing, 'empty')); return; }
        for (const item of items) { const article = el('article'); render(article, item); cell.append(article); }
    }
    function description(parent, value) {
        if (!value) { parent.append(el('p', missing, 'empty')); return; }
        const text = QaryatiI18n.authored(el('p', value, 'description'));
        if (value.length > 260) { const details = el('details'); details.append(el('summary', 'عرض الوصف الكامل'), text); parent.append(details); }
        else parent.append(text);
    }
    function renderComparison(profiles) {
        const table = el('table', '', 'compare-table'); table.setAttribute('role','table'); table.append(el('caption', 'مقارنة المعلومات المسجلة للتجمعات المختارة'));
        const head = el('thead'), row = el('tr'), field = el('th', 'المعلومات'); field.scope = 'col'; row.append(field);
        for (const village of profiles) {
            const th = el('th'); th.scope = 'col'; const actions = el('div', '', 'actions');
            Qaryati.appendLocalityCover(th, village);
            actions.append(link('الملف الكامل', '/village.html?id=' + encodeURIComponent(village.id), 'button'));
            if (Qaryati.locationVerified(village)) actions.append(link('على الخريطة', '/map.html?village=' + encodeURIComponent(village.id), 'button secondary'));
            else actions.append(el('span', 'لا يوجد موقع موثق', 'muted'));
            th.append(identity(village), actions); row.append(th);
        }
        head.append(row); table.append(head); const body = el('tbody');
        const fields = [
            ['المعلومات الأساسية', (cell, v) => {
                if (v.municipalAffiliation) cell.append(QaryatiI18n.authored(el('p', v.municipalAffiliation)));
                const names = [...new Set(v.names?.filter(n => n.nameKind !== 'CURRENT'
                    && n.name !== v.nameAr && n.name !== v.nameEn).map(n => n.name))];
                if (names.length) cell.append(QaryatiI18n.authored(el('p', names.join(' · ')), {label: false}));
                if (!names.length && !v.municipalAffiliation) cell.append(el('p', missing, 'empty'));
            }],
            ['الموقع الجغرافي', (cell, v) => {
                const located = Qaryati.locationVerified(v);
                if (v.locationDescription) cell.append(QaryatiI18n.authored(el('p', v.locationDescription)));
                if (v.topography) cell.append(QaryatiI18n.authored(el('p', v.topography)));
                if (located) {
                    const p = el('p', `${v.latitude}, ${v.longitude}`); p.dir = 'ltr'; p.style.textAlign = 'start'; cell.append(p);
                    if (v.locationSource) sourceLink(cell, v.locationSource.title, v.locationSource.url);
                    else cell.append(el('p', 'لا يوجد مصدر مسجل للإحداثيات.', 'muted'));
                } else if (!v.locationDescription && !v.topography) cell.append(el('p', missing, 'empty'));
            }],
            ['السكان', (cell, v) => records(cell, v.population, (node, item) => {
                const heading = el('h3', ` ${Qaryati.formatNumber(item.populationCount)} نسمة`);
                heading.prepend(el('span', 'سنة ' + item.referenceYear, 'year-chip'));
                node.append(heading);
                node.append(el('p',Qaryati.populationTypeLabel(item.observationType)));
                if (item.notes) node.append(QaryatiI18n.authored(el('p', item.notes))); sourceLink(node, item.sourceTitle, item.sourceUrl);
            })],
            ['التاريخ', (cell, v) => records(cell, [...(v.history || [])].sort((a,b) => (a.eventYear ?? Infinity) - (b.eventYear ?? Infinity)), (node, item) => {
                const title = el('h3', `${item.eventYear ?? 'غير مؤرخ'} — `);
                title.append(QaryatiI18n.authored(el('bdi', item.title)));
                node.append(title); description(node, item.description); sourceLink(node, item.sourceTitle, item.sourceUrl);
            })],
            ['التراث والمعالم', (cell, v) => records(cell, [...(v.landmarks || []), ...(v.culturalHeritage || [])], (node, item) => { node.append(QaryatiI18n.authored(el('h3', item.name)), QaryatiI18n.authored(el('p', item.category || item.heritageType))); description(node, item.description); sourceLink(node, item.sourceTitle, item.sourceUrl); })],
            ['الزراعة والاقتصاد', (cell, v) => records(cell, v.agriculture, (node, item) => { node.append(QaryatiI18n.authored(el('h3', item.itemName))); description(node, item.description); sourceLink(node, item.sourceTitle, item.sourceUrl); })],
            ['المرافق والخدمات', (cell, v) => records(cell, v.facilities, (node, item) => { node.append(QaryatiI18n.authored(el('h3', item.facilityName)), QaryatiI18n.authored(el('p', item.facilityType))); description(node, item.description); sourceLink(node, item.sourceTitle, item.sourceUrl); })],
            ['المصادر والمراجع', (cell, v) => records(cell, v.sources, (node, item) => { sourceLink(node, item.title, item.url); if (item.publisher) node.append(QaryatiI18n.authored(el('p', item.publisher))); if (item.referenceNote) node.append(QaryatiI18n.authored(el('p', item.referenceNote))); })]
        ];
        for (const [label, render] of fields) {
            const tr = el('tr'), th = el('th', label); th.scope = 'row'; tr.append(th);
            for (const profile of profiles) {
                const cell = el('td');
                cell.append(QaryatiI18n.nameNode(el('p', '', 'compare-cell-name'), profile));
                render(cell, profile);
                tr.append(cell);
            }
            body.append(tr);
        }
        table.append(body);
        // CSS grid on small screens would otherwise drop the table semantics.
        for (const group of [head, body]) group.setAttribute('role', 'rowgroup');
        for (const line of table.querySelectorAll('tr')) line.setAttribute('role', 'row');
        for (const cell of table.querySelectorAll('thead th')) cell.setAttribute('role', 'columnheader');
        for (const cell of table.querySelectorAll('tbody th')) cell.setAttribute('role', 'rowheader');
        for (const cell of table.querySelectorAll('td')) cell.setAttribute('role', 'cell');
        $('comparison').replaceChildren(table); $('comparison').hidden = false;
        const latest = profile => [...(profile.population || [])].sort((a,b) => b.referenceYear-a.referenceYear)[0];
        const a = latest(profiles[0]), b = latest(profiles[1]);
        function paintWarnings() {
            const warnings = [];
            if (a && b) {
            if (a.referenceYear !== b.referenceYear) warnings.push(`سجل ${QaryatiI18n.name(profiles[0])} من سنة ${a.referenceYear} وسجل ${QaryatiI18n.name(profiles[1])} من سنة ${b.referenceYear}. لا تصح مقارنتهما مباشرة.`);
            if (!a.observationType || !b.observationType || a.observationType !== b.observationType)
                warnings.push('طريقة العد مختلفة أو غير موثقة في أحد السجلين.');
            warnings.push('تحقّق من نطاق السكان والحدود في المصدرين قبل مقارنة الأرقام.');
            }
            $('yearNote').hidden = !warnings.length;
            $('yearNote').replaceChildren(...warnings.flatMap((value, index) => [...(index ? [' '] : []), el('span', value)]));
        }
        QaryatiI18n.bind($('yearNote'), paintWarnings);
    }
    async function compare({reveal = false} = {}) {
        const [first, second] = pickers.map(picker => picker.choice);
        if (!first || !second || first.id === second.id) return;
        resetResult();
        const request = operation = new AbortController();
        updateActions();
        $('comparison').setAttribute('aria-busy', 'true');
        say('جارٍ تحميل المقارنة…');
        try {
            const profiles = await Promise.all([first, second].map(async choice => ({
                ...await json(placePath(choice.id) + '/profile', {signal:request.signal}), geographicRegion:choice.geographicRegion
            })));
            if (request.signal.aborted) return;
            renderComparison(profiles);
            say('اكتملت المقارنة.');
            if (reveal) {
                const results = $('comparison');
                results.focus({preventScroll:true});
                const scrollTarget = $('yearNote').hidden ? results : $('yearNote');
                scrollTarget.scrollIntoView({block:'start'});
            }
        } catch {
            if (!request.signal.aborted) say('تعذّر تحميل المقارنة. اضغط ابدأ المقارنة للمحاولة مجددًا.', true);
        } finally {
            if (operation === request) {
                operation = undefined;
                $('comparison').removeAttribute('aria-busy');
                updateActions();
            }
        }
    }

    async function restorePair() {
        const params = new URLSearchParams(location.search);
        const ids = [params.get('first') ?? params.get('a'), params.get('second') ?? params.get('b')];
        if (!ids.some(Boolean)) return;
        const request = operation = new AbortController();
        const duplicate = ids[0] && ids[0] === ids[1];
        const results = await Promise.allSettled(ids.map((id, index) =>
            id && /^[1-9]\d*$/.test(id) && !(duplicate && index) ? json(placePath(id), {signal:request.signal}) : null));
        if (request.signal.aborted) return;
        const pair = results.map(result => result.status === 'fulfilled' ? result.value : null);
        selectPair(pair);
        if (duplicate) say('لا يمكن مقارنة التجمع بنفسه. اختر تجمعًا آخر.', true);
        else if (pair.every(Boolean)) void compare();
        else if (ids.some((id,index) => id && !pair[index])) say('تعذّر فتح أحد التجمعات من الرابط.', true);
    }

    $('compareForm').addEventListener('submit', event => { event.preventDefault(); void compare({reveal:true}); });
    $('swapCompare').addEventListener('click', () => {
        const wasCompared = !$('comparison').hidden || Boolean(operation);
        selectPair(pickers.map(picker => picker.choice).reverse());
        if (wasCompared) void compare();
    });
    $('resetCompare').addEventListener('click', () => {
        selectPair([]);
        $('firstVillage').focus();
        close(pickers[0]);
        say('أُعيد تعيين المقارنة.');
    });
    void suggestions();
    void restorePair();
})();
