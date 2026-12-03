'use strict';

window.QaryatiContributionWizard = ({api, onSubmitted}) => {
    const {definitions, field, evidenceFields, choiceCards, labels} = QaryatiContributions;
    const {element, regionLabel, localityTypeLabel, historicalStatusLabel} = Qaryati;
    const $ = id => document.getElementById(id);
    const form = $('editForm');
    const modes = [
        ['CORRECT', 'تصحيح معلومة', 'اقترح تعديلًا على معلومة منشورة.', '✎'],
        ['ADD_FACT', 'إضافة معلومة جديدة', 'أضف سجلًا موثقًا إلى تجمع موجود.', '+'],
        ['CREATE', 'إضافة تجمع جديد', 'اقترح تجمعًا غير موجود في الدليل.', '◇']
    ];
    const categories = [
        ['BASIC', 'البيانات الأساسية', '', '▤'], ['LOCATION', 'الموقع الجغرافي', '', '⌖'],
        ['POPULATION', 'السكان', '', '◉'], ['HISTORY', 'أحداث تاريخية', '', '◷'],
        ['LANDMARK', 'المعالم والتراث', '', '◇'], ['ALTERNATIVE_NAME', 'الأسماء البديلة', '', '≡'],
        ['AGRICULTURE', 'الزراعة والأنشطة', '', '♧'], ['FACILITY', 'المرافق والخدمات', '', '⊞']
    ];
    const identity = {
        nameAr: ['الاسم العربي', 'text', null, 150],
        nameEn: ['الاسم الإنجليزي', 'text', null, 150, false],
        governorate: ['المحافظة', 'text', null, 100, false],
        nameOrigin: ['أصل التسمية', 'textarea', null, 10000, false],
        localityType: ['نوع التجمع', ['CITY', 'TOWN', 'VILLAGE', 'HAMLET', 'CAMP', 'OTHER'], null, null, false],
        historicalStatus: ['الحالة التاريخية', ['CURRENT', 'HISTORICAL', 'DEPOPULATED', 'DESTROYED', 'UNKNOWN'], null, null, false],
        historicalDistrict: ['القضاء التاريخي', 'text', null, 100, false],
        locationDescription: ['وصف الموقع', 'textarea', null, 10000, false],
        latitude: ['خط العرض', 'number', -90, 90, false],
        longitude: ['خط الطول', 'number', -180, 180, false]
    };
    const geography = ['locationDescription', 'latitude', 'longitude'];
    const classification = ['localityType', 'historicalStatus', 'historicalDistrict'];
    const historical = ['HISTORICAL', 'DEPOPULATED', 'DESTROYED'];
    const modeNames = new Map(modes.map(([key, title]) => [key, title]));
    const categoryNames = new Map(categories.map(([key, title]) => [key, title]));
    const evidenceNames = {URL:'مصدر برابط', PRINT:'مصدر مطبوع', EXISTING:'مصدر مسجل'};
    const steps = [...form.querySelectorAll('[data-wizard-step]')];
    const progress = [...form.querySelectorAll('.contribution-progress li')];
    const evidence = evidenceFields($('submissionEvidence'), 'submission', {cards:true});
    const queryInput = $('localityQuery');
    const resultList = $('wizardResults');
    const next = $('wizardNext');
    const previous = $('wizardPrevious');
    const submit = $('wizardSubmit');
    const inputs = new Map();
    const drafts = new Map();
    const editableFields = new Map();
    let step, mode, category, village, record, baseValues, fieldKey, dirty, submitting;
    let selectionVersion = 0, searchVersion = 0, sessionVersion = 0, recordVersion = 0;
    let searching, selectionPending, options = [], activeOption = -1;
    let map, marker;

    const modeCards = choiceCards($('wizardModes'), 'wizardMode', modes, chooseMode);
    const categoryCards = choiceCards($('wizardCategories'), 'wizardCategory', categories, chooseCategory);

    function report(message = '', focus = false) {
        const alert = $('wizardError');
        alert.textContent = message;
        alert.hidden = !message;
        if (message && focus) alert.focus();
    }

    function showStep(number, focus = true) {
        step = number;
        for (const [index, section] of steps.entries()) {
            section.hidden = index + 1 !== step;
            if (index + 1 === step) progress[index].setAttribute('aria-current', 'step');
            else progress[index].removeAttribute('aria-current');
            progress[index].classList.toggle('is-complete', index + 1 < step);
        }
        previous.hidden = step === 1;
        next.hidden = step === 4;
        submit.hidden = step !== 4;
        report();
        if (focus) $('wizardTitle' + number).focus();
        if (map && mapVisible()) requestAnimationFrame(() => map.invalidateSize());
        if (step === 2) void loadGovernorates();
    }

    async function loadGovernorates() {
        const list = $('wizardGovernorates');
        if (list.options.length) return;
        try {
            const result = await api('/api/v1/statistics/overview');
            list.replaceChildren(...result.governorates.filter(item => item.governorate)
                .map(item => new Option(Qaryati.governorateLabel(item.governorate),item.governorate)));
        } catch { /* The field also accepts a typed governorate. */ }
    }

    function display(key, value) {
        if (value == null || value === '') return 'غير مذكور';
        if (key === 'localityType') return localityTypeLabel(value);
        if (key === 'historicalStatus') return historicalStatusLabel(value);
        if (key === 'governorate') return Qaryati.governorateLabel(value);
        return Object.hasOwn(labels, value) ? labels[value] : String(value);
    }

    function localityText(locality) {
        return [locality.nameEn, regionLabel(locality),
            locality.governorate && locality.historicalDistrict &&
                'قضاء تاريخي: ' + Qaryati.governorateLabel(locality.historicalDistrict),
            locality.localityType && localityTypeLabel(locality.localityType),
            historical.includes(locality.historicalStatus) && historicalStatusLabel(locality.historicalStatus),
            locality.latitude != null && locality.longitude != null
                ? Number(locality.latitude).toFixed(4) + ' ، ' + Number(locality.longitude).toFixed(4) : ''].filter(Boolean).join(' · ');
    }

    function renderSelected() {
        const selection = $('wizardSelected');
        selection.replaceChildren();
        selection.hidden = !village;
        if (!village) return;
        const details = element('div', '', 'contribution-selection-copy');
        details.append(QaryatiI18n.nameNode(element('strong'), village), element('p', localityText(village)));
        const change = element('button', 'تغيير التجمع', 'text-button');
        change.type = 'button';
        change.addEventListener('click', () => { queryInput.select(); queryInput.focus(); search(); });
        const profile = element('a','عرض الملف المنشور');
        profile.href = '/village.html?id=' + encodeURIComponent(village.id);
        profile.target = '_blank'; profile.rel = 'noopener noreferrer';
        const actions = element('div', '', 'contribution-selection-actions');
        actions.append(profile, change);
        selection.append(details, actions);
    }

    function closeResults() {
        options = [];
        activeOption = -1;
        resultList.hidden = true;
        resultList.replaceChildren();
        queryInput.setAttribute('aria-expanded', 'false');
        queryInput.removeAttribute('aria-activedescendant');
    }

    function search() {
        clearTimeout(searching);
        const version = ++searchVersion;
        const term = queryInput.value.trim();
        closeResults();
        const status = $('wizardSearchStatus');
        status.textContent = '';
        if (!term || mode === 'CREATE') return;
        searching = setTimeout(async () => {
            status.textContent = 'جارٍ البحث…';
            try {
                const result = await api('/api/v1/villages/search?' + new URLSearchParams({name:term, size:12}));
                if (version !== searchVersion || step !== 1) return;
                options = result.villages;
                for (const [index, locality] of options.entries()) {
                    const item = element('li');
                    item.id = 'wizard-locality-option-' + index;
                    item.setAttribute('role', 'option');
                    item.setAttribute('aria-selected', 'false');
                    item.append(QaryatiI18n.nameNode(element('strong'), locality), element('span', localityText(locality)));
                    item.addEventListener('pointerdown', event => event.preventDefault());
                    item.addEventListener('click', () => { void selectVillage(locality.id); });
                    resultList.append(item);
                }
                resultList.hidden = options.length === 0;
                queryInput.setAttribute('aria-expanded', String(!resultList.hidden));
                status.textContent = options.length === 0 ? 'لم نجد تجمعًا بهذا الاسم.' :
                    result.totalElements > options.length ? 'أضف جزءًا من الاسم لتضييق البحث.' : '';
            } catch (error) {
                if (version === searchVersion) status.textContent = error.message;
            }
        }, 220);
    }

    queryInput.addEventListener('input', search);
    queryInput.addEventListener('blur', () => {
        ++searchVersion;
        clearTimeout(searching);
        closeResults();
        if (!selectionPending) $('wizardSearchStatus').textContent = '';
    });
    queryInput.addEventListener('keydown', event => {
        if (event.key === 'Escape' && !resultList.hidden) { event.preventDefault(); closeResults(); }
        if (event.key === 'Enter') {
            event.preventDefault();
            if (activeOption >= 0) void selectVillage(options[activeOption].id);
        }
        if (!options.length || !['ArrowDown', 'ArrowUp'].includes(event.key)) return;
        event.preventDefault();
        activeOption = event.key === 'ArrowDown' ? Math.min(activeOption + 1, options.length - 1)
            : activeOption <= 0 ? options.length - 1 : activeOption - 1;
        for (const [index, item] of [...resultList.children].entries()) item.setAttribute('aria-selected', String(index === activeOption));
        const item = resultList.children[activeOption];
        queryInput.setAttribute('aria-activedescendant', item.id);
        item.scrollIntoView({block:'nearest'});
    });

    async function selectVillage(id, {prefill = false} = {}) {
        ++searchVersion;
        clearTimeout(searching);
        closeResults();
        report();
        rememberFields();
        const request = ++selectionVersion;
        selectionPending = true;
        $('wizardSearchStatus').textContent = 'جارٍ تحميل بيانات التجمع…';
        try {
            const profile = await api('/api/v1/villages/' + encodeURIComponent(id) + '/profile');
            if (request !== selectionVersion) return;
            if (village?.id !== profile.id) { record = null; ++recordVersion; }
            village = profile;
            queryInput.value = QaryatiI18n.name(profile);
            evidence.setSources(profile.sources || []);
            renderSelected();
            renderCategory();
            if (!prefill) markDirty();
            $('wizardSearchStatus').textContent = '';
        } catch (error) {
            if (request === selectionVersion) $('wizardSearchStatus').textContent = error.message;
        } finally {
            if (request === selectionVersion) selectionPending = false;
        }
    }

    function chooseMode(value) {
        rememberFields();
        mode = value;
        modeCards.get(value).querySelector('input').checked = true;
        $('wizardLocality').hidden = mode === 'CREATE';
        if (mode === 'CREATE') {
            ++searchVersion;
            ++selectionVersion;
            selectionPending = false;
            closeResults();
            evidence.setSources([]);
        }
        else evidence.setSources(village?.sources || []);
        if (mode === 'ADD_FACT' && !definitions[category]) category = null;
        if (mode === 'CORRECT' && !category) category = 'BASIC';
        record = null;
        ++recordVersion;
        renderCategory();
        report();
    }

    function chooseCategory(value) {
        rememberFields();
        category = value;
        record = null;
        ++recordVersion;
        renderCategory();
        report();
    }

    function recordLabel(item) {
        const values = category === 'POPULATION'
            ? [item.referenceYear, Qaryati.formatNumber(item.populationCount), display('observationType', item.observationType)]
            : [item.title || item.name || item.itemName || item.facilityName, item.eventYear, item.facilityType];
        return [...values, item.sourceTitle].filter(value => value != null && value !== '').join(' · ');
    }

    function renderCategory() {
        $('wizardCategoryGroup').hidden = mode === 'CREATE';
        for (const [value, card] of categoryCards) {
            card.hidden = mode === 'ADD_FACT' && !definitions[value];
            card.querySelector('input').checked = category === value;
        }
        const correction = mode === 'CORRECT' && Boolean(definitions[category]);
        $('targetRecord').hidden = !correction;
        const select = $('targetRecordId');
        const records = correction ? (village?.[definitions[category].section] || []).filter(item => item.nameKind !== 'CURRENT') : [];
        select.replaceChildren(new Option('اختر معلومة منشورة…', ''), ...records.map(item => new Option(recordLabel(item), item.id)));
        select.value = record?.recordId || '';
        select.disabled = records.length === 0;
        $('wizardRecordStatus').textContent = correction && !records.length ? 'لا توجد سجلات في هذه الفئة. يمكنك إضافة معلومة.' : '';
        $('checkIdentityBlock').hidden = mode !== 'CREATE';
        if (mode !== 'CREATE') $('identityCandidates').replaceChildren();
        renderFields();
    }

    $('targetRecordId').addEventListener('change', async event => {
        rememberFields();
        const id = event.target.value;
        const request = ++recordVersion;
        record = null;
        renderFields();
        const status = $('wizardRecordStatus');
        status.textContent = id ? 'جارٍ تحميل القيمة المنشورة…' : '';
        if (!id) return;
        try {
            const result = await api('/api/v1/villages/' + village.id + '/facts/' + category + '/' + id);
            if (request !== recordVersion) return;
            record = result;
            status.textContent = '';
            renderFields();
        } catch (error) {
            if (request === recordVersion) status.textContent = error.message;
        }
    });

    function rememberFields() {
        if (fieldKey) drafts.set(fieldKey, Object.fromEntries([...inputs].map(([key,input]) => [key,input.value])));
    }

    function renderFields() {
        const container = $('wizardFields');
        const picker = $('wizardFieldPicker');
        const options = picker.querySelector('div');
        inputs.clear();
        container.replaceChildren();
        options.replaceChildren();
        picker.hidden = true;
        fieldKey = null;
        const fact = definitions[category];
        const isCreate = mode === 'CREATE';
        const isCorrection = mode === 'CORRECT';
        const visible = isCreate || (category && (!isCorrection || (fact ? record : village)));
        if (!mode || !visible) { $('wizardMapControls').hidden = true; return; }
        const specs = isCreate ? identity : fact ? fact.fields : Object.fromEntries(Object.entries(identity)
            .filter(([key]) => (category === 'LOCATION') === geography.includes(key)));
        baseValues = isCorrection ? (fact ? record.fact : village) : {};
        fieldKey = [mode, isCreate ? '' : village?.id, isCreate ? '' : category, record?.recordId].join(':');
        const saved = drafts.get(fieldKey);
        const extraFields = ['nameOrigin', ...classification, 'locationDescription'];
        const extras = isCreate ? element('details', '', 'contribution-creation-extras') : null;
        const extrasGrid = isCreate ? element('div', '', 'contribution-fields') : null;
        if (extras) extras.append(element('summary', 'التصنيف التاريخي وتفاصيل إضافية'), extrasGrid);
        const rows = new Map();
        for (const [key,spec] of Object.entries(specs)) {
            const row = element('div', '', 'contribution-field');
            const control = element('div', '', 'contribution-field-control');
            if (isCorrection) {
                row.classList.add('has-current');
                const current = element('div', '', 'contribution-current');
                current.append(element('span', 'المنشور حاليًا'), QaryatiContributions.displayField(element('p'), key, baseValues[key]));
                row.append(current);
            }
            const [title, type] = spec;
            const input = field(control, fact && !isCreate ? 'fact' : 'identity', key,
                [isCorrection ? title + ' المقترح' : title, ...spec.slice(1)]);
            if (Array.isArray(type)) {
                if (!input.required) input.prepend(new Option('غير مذكور', ''));
                for (const option of input.options) option.textContent = display(key, option.value);
            }
            if (['nameEn'].includes(key)) input.dir = 'ltr';
            if (key === 'governorate') input.setAttribute('list', 'wizardGovernorates');
            if (key === 'latitude' || key === 'longitude') input.step = '0.000001';
            if (isCorrection || saved || !input.required) input.value = saved?.[key] ?? baseValues[key] ?? '';
            inputs.set(key,input);
            rows.set(key,row);
            row.append(control);
            (extras && extraFields.includes(key) ? extrasGrid : container).append(row);
            function highlight() {
                row.classList.toggle('is-changed', isCorrection && inputValue(input) !== comparable(baseValues[key], input.type));
            }
            input.addEventListener('input', highlight);
            input.addEventListener('change', highlight);
            highlight();
        }
        if (extras) container.append(extras);
        if (inputs.has('governorate')) {
            const updateRequirement = () => {
                const wasHistorical = isCorrection && !village.governorate && historical.includes(village.historicalStatus);
                const isHistorical = historical.includes(inputs.get('historicalStatus')?.value) &&
                    Boolean(inputs.get('historicalDistrict')?.value.trim());
                inputs.get('governorate').required = !(wasHistorical || isHistorical);
            };
            inputs.get('historicalStatus')?.addEventListener('change', updateRequirement);
            inputs.get('historicalDistrict')?.addEventListener('input', updateRequirement);
            updateRequirement();
        }
        function updateVisibility() {
            if (isCorrection) {
                const keys = editableFields.get(fieldKey);
                for (const [key,row] of rows) row.hidden = inputs.get(key).disabled = !keys.has(key);
            }
            $('wizardMapControls').hidden = !inputs.has('latitude') || inputs.get('latitude').disabled;
        }
        if (isCorrection) {
            const choices = category === 'LOCATION' ? [['الإحداثيات', ['latitude','longitude']], ['وصف الموقع',['locationDescription']]]
                : [...inputs.keys()].map(key => [specs[key][0], [key]]);
            const defaultChoice = category === 'HISTORY' ? choices.find(([,keys]) => keys.includes('title')) : choices[0];
            if (!editableFields.has(fieldKey)) editableFields.set(fieldKey,new Set(defaultChoice[1]));
            const visibleKeys = editableFields.get(fieldKey);
            for (const [title,keys] of choices) {
                const label = element('label', '', 'contribution-field-choice');
                const control = element('input');
                control.type = 'checkbox';
                control.value = keys[0];
                control.checked = visibleKeys.has(keys[0]);
                label.append(control, element('span',title));
                options.append(label);
                control.addEventListener('change', () => {
                    for (const key of keys) {
                        if (control.checked) visibleKeys.add(key);
                        else visibleKeys.delete(key);
                    }
                    updateVisibility();
                    if (mapVisible()) requestAnimationFrame(() => { map.invalidateSize(); syncMarker(true); });
                    report();
                });
            }
            picker.hidden = false;
        }
        updateVisibility();
        if (inputs.has('latitude')) {
            for (const key of ['latitude','longitude']) inputs.get(key).addEventListener('change', () => syncMarker());
            if (mapVisible()) syncMarker(true);
        }
        Qaryati.arabicValidation(container);
    }

    function comparable(value, type) {
        if (value == null || String(value).trim() === '') return null;
        return type === 'number' ? Number(value) : String(value).trim();
    }

    function inputValue(input) { return comparable(input.value, input.type); }

    function mapVisible() { return step === 2 && !$('wizardMap').hidden && !$('wizardMapControls').hidden; }
    function mapCoordinates() {
        const a = inputs.get('latitude'), b = inputs.get('longitude');
        if (!a?.value || !b?.value || !a.validity.valid || !b.validity.valid) return null;
        return [Number(a.value), Number(b.value)];
    }

    function syncMarker(recenter = false) {
        if (!map || !mapVisible()) return;
        const point = mapCoordinates();
        if (!point) { marker?.remove(); marker = null; return; }
        if (marker) marker.setLatLng(point);
        else {
            marker = L.marker(point, {draggable:true, title:'الموقع المقترح'}).addTo(map);
            marker.on('dragend', () => usePoint(marker.getLatLng()));
        }
        if (recenter) map.setView(point, 12);
        else if (!map.getBounds().contains(point)) map.panTo(point);
    }

    function usePoint({lat, lng}) {
        if (!mapVisible()) return;
        for (const [key,value] of [['latitude', lat], ['longitude', lng]]) {
            const input = inputs.get(key);
            input.value = Math.max(Number(input.min), Math.min(Number(input.max), value)).toFixed(6);
            input.dispatchEvent(new Event('input', {bubbles:true}));
        }
        syncMarker();
    }

    $('wizardMapToggle').addEventListener('click', () => {
        const canvas = $('wizardMap');
        const open = canvas.hidden;
        canvas.hidden = !open;
        $('wizardMapCenter').hidden = !open;
        $('wizardMapToggle').setAttribute('aria-expanded', String(open));
        if (!open) return;
        if (!map) {
            const point = mapCoordinates();
            map = L.map(canvas, {zoomControl:false, maxZoom:18}).setView(point || [31.9, 35.2], point ? 12 : 8);
            L.control.zoom({position:'topleft', zoomInTitle:'تكبير', zoomOutTitle:'تصغير'}).addTo(map);
            QaryatiBasemap.attach(map, {
                notice: $('wizardMapNotice'), message: $('wizardMapStatus'), retry: $('wizardMapRetry')
            });
            map.on('click', event => usePoint(event.latlng));
            map.on('resize', () => {
                const point = mapVisible() && mapCoordinates();
                if (point && !map.getBounds().contains(point)) map.panTo(point, {animate:false});
            });
        }
        requestAnimationFrame(() => { map.invalidateSize(); syncMarker(true); });
    });
    $('wizardMapCenter').addEventListener('click', () => usePoint(map.getCenter()));

    $('checkIdentity').addEventListener('click', async event => {
        const name = inputs.get('nameAr')?.value.trim();
        if (!name) { inputs.get('nameAr')?.reportValidity(); return; }
        const button = event.target, currentSession = sessionVersion;
        button.disabled = true;
        try {
            const result = await api('/api/v1/villages/identity-candidates?' + new URLSearchParams({name}));
            if (currentSession !== sessionVersion || mode !== 'CREATE') return;
            const box = $('identityCandidates');
            box.replaceChildren(element('p', result.candidates.length ? 'تحقق من هذه الملفات قبل اقتراح تجمع جديد.' : 'لا يوجد اسم مطابق. راجع المصادر قبل المتابعة.'));
            for (const candidate of result.candidates) {
                const link = QaryatiI18n.nameNode(element('a'), candidate);
                link.href = '/village.html?id=' + candidate.id;
                const row = element('p');
                row.append(link, ' — ' + localityText(candidate));
                box.append(row);
            }
            if (result.hasMore) box.append(element('p','توجد نتائج أخرى في الدليل.'));
        } catch (error) {
            if (currentSession === sessionVersion) report(error.message, true);
        } finally { button.disabled = false; }
    });

    function validateSettlement() {
        if (!mode) throw Error('اختر نوع المساهمة.');
        if (mode !== 'CREATE' && (!village || selectionPending)) throw Error('اختر تجمعًا من نتائج البحث وانتظر تحميل ملفه.');
    }

    function changes() {
        if (mode !== 'CREATE' && !category) throw Error('اختر فئة المعلومة.');
        if (mode === 'CORRECT' && definitions[category] && !record) throw Error('اختر المعلومة المنشورة وانتظر تحميل قيمتها.');
        const activeInputs = [...inputs].filter(([,input]) => !input.disabled);
        for (const [,input] of activeInputs) {
            if (input.required && !input.value.trim()) input.value = '';
            if (!input.checkValidity()) {
                const panel = input.closest('details');
                if (panel) panel.open = true;
                input.focus();
                throw Error('تحقق من الحقل المشار إليه.');
            }
        }
        const proposed = Object.fromEntries(activeInputs.map(([key,input]) => [key, inputValue(input)]));
        if (Object.hasOwn(proposed,'latitude') && (proposed.latitude == null) !== (proposed.longitude == null)) throw Error('أدخل خطي العرض والطول معًا، أو اتركهما فارغين.');
        const year = new Date().getUTCFullYear();
        const effective = {...baseValues, ...proposed};
        if (category === 'HISTORY' && mode !== 'CREATE' && effective.eventYear > year) throw Error('سنة الحدث التاريخي لا يمكن أن تكون في المستقبل.');
        if (category === 'POPULATION' && mode !== 'CREATE' && effective.referenceYear > year &&
            effective.observationType !== 'PROJECTION') throw Error('اختر «إسقاط مستقبلي» للسنوات المقبلة.');
        const entries = Object.entries(proposed).filter(([key,value]) => mode === 'CORRECT'
            ? value !== comparable(baseValues[key], inputs.get(key).type) : value != null);
        if (mode === 'CORRECT' && !entries.length) throw Error('غيّر قيمة واحدة على الأقل قبل المتابعة.');
        return {proposed, entries};
    }

    function proposal(details) {
        validateSettlement();
        const {proposed, entries} = details || changes();
        const result = {villageId: mode === 'CREATE' ? null : village.id, evidence:evidence.read()};
        if (mode !== 'CREATE' && definitions[category]) {
            result.changeType = mode === 'CORRECT' ? 'CORRECT_FACT' : 'ADD_FACT';
            result.fact = {category, ...Object.fromEntries(Object.keys(definitions[category].fields)
                .map(key => [key, Object.hasOwn(proposed,key) ? proposed[key] : baseValues[key] ?? null]))};
            if (mode === 'CORRECT') { result.baseHash = record.baseline; result.targetRecordId = record.recordId; }
        } else {
            result.changeType = mode === 'CREATE' ? 'CREATE' : 'UPDATE';
            result.baseHash = mode === 'CREATE' ? null : village.revision;
            result.draft = Object.fromEntries(Object.keys(identity)
                .filter(key => mode === 'CREATE' || !classification.includes(key) || entries.some(([changed]) => classification.includes(changed)))
                .map(key => [key, Object.hasOwn(proposed,key) ? proposed[key] : village?.[key] ?? null]));
        }
        return result;
    }

    function renderSummary() {
        const details = changes();
        const data = proposal(details);
        const summary = $('wizardSummary');
        summary.replaceChildren();
        function group(title, stepNumber) {
            const block = element('section', '', 'contribution-summary-section');
            const header = element('div', '', 'contribution-summary-heading');
            const edit = element('button', 'تعديل', 'text-button');
            edit.type='button'; edit.setAttribute('aria-label', 'تعديل ' + title);
            edit.addEventListener('click', () => { if (!submitting) showStep(stepNumber); });
            header.append(element('h3', title), edit);
            block.append(header);
            summary.append(block);
            return block;
        }
        const settlement = group('التجمع ونوع المساهمة',1);
        settlement.append(mode === 'CREATE' ? QaryatiI18n.authored(element('strong', data.draft.nameAr), {label: false})
            : QaryatiI18n.nameNode(element('strong'), village),
            element('p', mode === 'CREATE' ? data.draft.governorate || data.draft.historicalDistrict : localityText(village)),
            element('p',modeNames.get(mode)));
        const info = group('المعلومة',2);
        info.append(element('p',mode === 'CREATE' ? 'البيانات الأساسية والموقع' : categoryNames.get(category)));
        for (const [key,value] of details.entries) {
            const row = element('div', '', 'contribution-summary-row');
            row.append(element('strong',(definitions[category] && mode !== 'CREATE' ? definitions[category].fields : identity)[key][0]));
            const line = (prefix, content, style) => {
                const p = element('p', prefix, style);
                p.append(QaryatiContributions.displayField(element('span'), key, content));
                return p;
            };
            if (mode === 'CORRECT') row.append(line('المنشور: ', baseValues[key], 'contribution-summary-before'));
            row.append(line(mode === 'CORRECT' ? 'المقترح: ' : '', value, 'contribution-summary-after'));
            info.append(row);
        }
        const source = group('المصدر',3);
        const citation = data.evidence;
        const title = citation.title || evidence.sourceTitle;
        source.append(element('p',evidenceNames[evidence.mode]),
            title ? QaryatiI18n.authored(element('strong', title)) : element('strong', 'مرجع مسجل'),
            QaryatiI18n.authored(element('p',[citation.publisher,citation.publishedYear].filter(Boolean).join(' · '))));
        if (citation.url) {
            const link = element('a', 'فتح المصدر');
            link.href = citation.url; link.target='_blank'; link.rel='noopener noreferrer';
            source.append(link);
        }
        source.append(QaryatiI18n.authored(element('p',citation.note)));
    }

    function advance() {
        try {
            if (step === 1) validateSettlement();
            if (step === 2) changes();
            if (step === 3) renderSummary();
            showStep(step + 1);
        } catch (error) { report(error.message, !form.querySelector(':focus[aria-invalid="true"]')); }
    }

    function beforeUnload(event) { event.preventDefault(); event.returnValue = ''; }

    function reset() {
        ++sessionVersion;
        ++searchVersion;
        ++selectionVersion;
        ++recordVersion;
        clearTimeout(searching);
        form.reset();
        for (const control of form.querySelectorAll('.has-error')) {
            control.setCustomValidity('');
            control.classList.remove('has-error');
            control.removeAttribute('aria-invalid');
            control.removeAttribute('aria-describedby');
        }
        form.querySelectorAll('.field-error').forEach(error => error.remove());
        mode = category = village = record = fieldKey = null;
        submitting = selectionPending = dirty = false;
        drafts.clear();
        editableFields.clear();
        evidence.reset();
        evidence.setSources([]);
        closeResults();
        renderSelected();
        $('wizardSearchStatus').textContent = '';
        $('identityCandidates').replaceChildren();
        $('wizardLocality').hidden = false;
        $('wizardMap').hidden = $('wizardMapCenter').hidden = $('wizardMapStatus').hidden = true;
        $('wizardMapToggle').setAttribute('aria-expanded','false');
        $('wizardRequestReference').textContent = '';
        $('wizardConfirmation').hidden = true;
        $('wizardSummary').replaceChildren();
        submit.disabled = previous.disabled = false;
        submit.textContent = 'إرسال للمراجعة';
        form.hidden = false;
        removeEventListener('beforeunload', beforeUnload);
        renderCategory();
        showStep(1,false);
    }

    function markDirty() {
        dirty = true;
        addEventListener('beforeunload', beforeUnload);
    }

    form.addEventListener('input', event => { if (event.target !== queryInput) markDirty(); });
    form.addEventListener('change', event => { if (event.target !== queryInput) markDirty(); });
    previous.addEventListener('click', () => showStep(step - 1));
    next.addEventListener('click', advance);
    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (submitting || form.hidden) return;
        if (step < 4) { advance(); return; }
        const requestSession = sessionVersion;
        submitting = true;
        submit.disabled = previous.disabled = true;
        submit.textContent = 'جارٍ الإرسال…';
        report();
        try {
            const route = new URLSearchParams(location.search);
            const source = route.get('communityContent');
            const endpoint = source && /^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/i.test(source)
                ? '/api/v1/community/documentation/' + source + '?reply=' + (route.get('communityReply') === 'true')
                : '/api/v1/edit-requests';
            const result = await api(endpoint, 'POST', proposal());
            if (requestSession !== sessionVersion) return;
            reset();
            form.hidden = true;
            $('wizardRequestReference').textContent = result.id
                ? 'رقم المساهمة ' + Qaryati.formatNumber(result.id) + ' · قيد المراجعة' : 'مساهمتك قيد المراجعة.';
            $('wizardConfirmation').hidden = false;
            $('wizardSuccessTitle').focus();
            onSubmitted();
        } catch (error) {
            if (requestSession === sessionVersion) {
                submitting = false;
                submit.disabled = previous.disabled = false;
                submit.textContent = 'إرسال للمراجعة';
                report(error.message, true);
            }
        }
    });
    $('wizardRestart').addEventListener('click', () => { reset(); $('wizardTitle1').focus(); });
    reset();
    return {reset, preselect(id, requestedCategory) {
        if (!id || dirty || village) return;
        const addingFact = categoryNames.has(requestedCategory) && Object.hasOwn(definitions, requestedCategory);
        chooseMode(addingFact ? 'ADD_FACT' : 'CORRECT');
        if (addingFact) chooseCategory(requestedCategory);
        return selectVillage(id, {prefill:true});
    }};
};
