'use strict';
// Shared controls for submission evidence and evidence supplied for a legacy review.
window.QaryatiContributions = (() => {
    const definitions = {
        POPULATION: {section:'population',fields:{populationCount:['عدد السكان','number',0,null],referenceYear:['سنة المرجع','number',1800,2200],observationType:['نوع التقدير',['CENSUS','ESTIMATE','PROJECTION','UNKNOWN']],notes:['ملاحظات','textarea',null,10000,false]},columns:{populationCount:'population_count',referenceYear:'reference_year',observationType:'observation_type',notes:'notes'}},
        HISTORY: {section:'history',fields:{eventYear:['سنة الحدث (اختياري)','number',-10000,2200,false],title:['عنوان الحدث','text',null,220],description:['وصف الحدث','textarea',null,10000]},columns:{eventYear:'event_year',title:'title',description:'description'}},
        LANDMARK: {section:'landmarks',fields:{name:['اسم المعلم','text',null,200],landmarkCategory:['نوع المعلم','text',null,80],description:['وصف المعلم','textarea',null,10000]},columns:{name:'name',landmarkCategory:'category',description:'description'}},
        ALTERNATIVE_NAME: {section:'names',fields:{name:['الاسم البديل','text',null,180],languageCode:['اللغة',['ar','en']],nameKind:['نوع الاسم',['ALTERNATIVE','FORMER','TRANSLITERATION']]},columns:{name:'name',languageCode:'language_code',nameKind:'name_kind'}},
        AGRICULTURE: {section:'agriculture',fields:{itemName:['اسم المحصول أو النشاط','text',null,150],description:['وصف النشاط','textarea',null,10000,false]},columns:{itemName:'item_name',description:'description'}},
        FACILITY: {section:'facilities',fields:{facilityName:['اسم المرفق','text',null,180],facilityType:['نوع المرفق','text',null,90],description:['وصف المرفق','textarea',null,10000,false]},columns:{facilityName:'facility_name',facilityType:'facility_type',description:'description'}}
    };
    const labels={CENSUS:'تعداد',ESTIMATE:'تقدير',PROJECTION:'إسقاط مستقبلي',UNKNOWN:'غير محدد',ar:'العربية',en:'الإنجليزية',ALTERNATIVE:'بديل',FORMER:'سابق',TRANSLITERATION:'كتابة صوتية'};
    function displayField(node, key, value) {
        if (value == null || value === '') { node.textContent = 'غير متوفر'; return node; }
        const formatters = {
            governorate: Qaryati.governorateLabel,
            historicalDistrict: Qaryati.governorateLabel,
            localityType: Qaryati.localityTypeLabel,
            historicalStatus: Qaryati.historicalStatusLabel,
            observationType: value => labels[value],
            languageCode: value => labels[value],
            nameKind: value => labels[value],
        };
        const label = Object.hasOwn(formatters, key) ? formatters[key](value) : null;
        node.textContent = label ?? value;
        return label == null ? QaryatiI18n.authored(node, {label: key !== 'nameAr' && key !== 'nameEn'}) : node;
    }
    function field(container,prefix,key,definition) {
        const [text,type,min,max,required=true]=definition;
        const label=document.createElement('label');label.textContent=text;
        const input=document.createElement(Array.isArray(type)?'select':type==='textarea'?'textarea':'input');
        input.name=key;input.id=prefix+'-'+key;label.htmlFor=input.id;input.required=required;
        if(Array.isArray(type)) for(const value of type){const option=document.createElement('option');option.value=value;option.textContent=labels[value]||value;input.append(option);}
        else if(type!=='textarea') input.type=type;
        if(type==='number') {input.step='1';if(min!==null)input.min=min;input.max=max===null?Number.MAX_SAFE_INTEGER:max;input.dir='ltr';}
        else if(max!==null)input.maxLength=max;
        container.append(label,input);return input;
    }
    function choiceCards(container, name, options, onChange) {
        const group = new Map();
        for (const [value, title, description, icon] of options) {
            const label = Qaryati.element('label', '', 'contribution-choice');
            const input = Qaryati.element('input');
            input.type = 'radio'; input.name = name; input.value = value;
            const text = Qaryati.element('span', '', 'contribution-choice-copy');
            text.append(Qaryati.element('strong', title));
            if (description) text.append(Qaryati.element('small', description));
            const symbol = Qaryati.element('span', icon, 'contribution-choice-icon');
            symbol.setAttribute('aria-hidden', 'true');
            label.append(input, symbol, text);
            container.append(label);
            input.addEventListener('change', () => { if (input.checked) onChange(value); });
            group.set(value, label);
        }
        return group;
    }
    function evidenceFields(container,prefix,{cards = false} = {}) {
        container.id ||= prefix+'-evidence-fields';
        const modes=[['URL','مصدر برابط','مقال أو وثيقة يمكن قراءتها عبر الإنترنت','↗'],['PRINT','مصدر مطبوع','كتاب أو تقرير منشور','▤'],['EXISTING','مصدر مسجل','مرجع سبق توثيقه في قريتي','◇']];
        let modeValue = 'URL';
        let choices;
        let mode;
        if (cards) {
            const group = Qaryati.element('div', '', 'contribution-choices');
            container.append(group);
            choices = choiceCards(group, 'wizardEvidenceMode', modes, value => { modeValue = value; update(); });
            choices.get(modeValue).querySelector('input').checked = true;
        } else {
            mode = field(container,prefix,'evidenceMode',['طريقة توثيق المصدر',modes.map(([value])=>value)]);
            for (const option of mode.options) option.textContent=modes.find(([value])=>value===option.value)[1];
            mode.addEventListener('change',()=>{ modeValue=mode.value; update(); });
        }
        const grid = cards ? Qaryati.element('div', '', 'contribution-evidence-fields') : container;
        if (cards) container.append(grid);
        const sourcePicker = cards ? field(grid,prefix,'sourceChoice',['اختر مصدرًا من ملف التجمع',[] ,null,null,false]) : null;
        const sourceLabel = sourcePicker?.previousElementSibling;
        const inputs={};
        for(const [key,spec] of Object.entries({sourceId:['رقم المرجع المسجل','number',1,null],title:['عنوان المصدر','text',null,250],publisher:['الناشر','text',null,180,false],url:['رابط المصدر','url',null,2000],publishedYear:['سنة نشر المصدر','number',1800,2200,false],note:['كيف يدعم المصدر هذه المعلومة؟ اذكر الصفحة أو القسم','textarea',null,4000]})) inputs[key]=field(grid,prefix,'evidence-'+key,spec);
        if (cards) {
            inputs.title.placeholder = 'مثال: تقرير التعداد العام للسكان';
            inputs.url.placeholder = 'https://…';
            inputs.note.placeholder = 'مثال: الجدول المنشور في الصفحة ١٢ يذكر العدد والسنة.';
            sourcePicker.addEventListener('change', () => {
                inputs.sourceId.value = sourcePicker.value;
                inputs.sourceId.dispatchEvent(new Event('input',{bubbles:true}));
            });
            inputs.sourceId.addEventListener('input', () => {
                sourcePicker.value = inputs.sourceId.value;
                if (sourcePicker.selectedIndex === -1) sourcePicker.selectedIndex = 0;
            });
        }
        function update() {
            for(const [key,input] of Object.entries(inputs)) {
                const enabled=key==='note' || (modeValue==='EXISTING'?key==='sourceId':key!=='sourceId' && (modeValue!=='PRINT'||key!=='url'));
                input.disabled=!enabled;input.hidden=!enabled;
                container.querySelector('label[for="'+input.id+'"]').hidden=!enabled;
                input.required=enabled && (['note','sourceId','title','url'].includes(key) || (modeValue==='PRINT'&&['publisher','publishedYear'].includes(key)));
                if (!enabled) {
                    input.setCustomValidity('');
                    const error = input.nextElementSibling;
                    if (error?.classList.contains('field-error')) error.remove();
                    input.classList.remove('has-error');
                    input.removeAttribute('aria-invalid'); input.removeAttribute('aria-describedby');
                }
            }
            if (sourcePicker) {
                sourcePicker.hidden = sourcePicker.disabled = sourceLabel.hidden = modeValue !== 'EXISTING' || sourcePicker.options.length <= 1;
            }
        }
        update();
        Qaryati.arabicValidation(container);
        return {refresh:update, get mode() { return modeValue; }, get sourceTitle() {
            return sourcePicker?.value ? sourcePicker.selectedOptions[0].textContent : '';
        }, reset() {
            modeValue = 'URL';
            if (choices) choices.get(modeValue).querySelector('input').checked = true;
            else mode.value = modeValue;
            update();
        }, setSources(sources) {
            if (!sourcePicker) return;
            sourcePicker.replaceChildren(new Option('اختر مرجعًا أو أدخل رقم مرجع آخر',''),
                ...sources.map(source => new Option([source.title, source.publisher].filter(Boolean).join(' — '),source.id)));
            sourcePicker.value = inputs.sourceId.value;
            if (sourcePicker.selectedIndex === -1) sourcePicker.selectedIndex = 0;
            update();
        },read() {
            const result={};
            for(const [key,input] of Object.entries(inputs)) if(!input.disabled) {
                if (input.required && !input.value.trim()) input.value='';
                if(!input.reportValidity()) throw Error('أكمل بيانات الدليل المطلوبة.');
                const value=input.value.trim();
                if(input.required&&!value)throw Error('أكمل بيانات الدليل المطلوبة.');
                if (key==='url' && value && !Qaryati.safeHttpUrl(value)) throw Error('أدخل رابطًا يبدأ بـ https:// أو http://.');
                if(value) result[key]=input.type==='number'?Number(value):value;
            }
            return result;
        }};
    }
    return {definitions,field,evidenceFields,choiceCards,labels,displayField};
})();
