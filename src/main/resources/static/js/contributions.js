'use strict';
// Shared controls for submission evidence and evidence supplied for a legacy review.
window.QaryatiContributions = (() => {
    const definitions = {
        POPULATION: {section:'population',fields:{populationCount:['عدد السكان','number',0,null],referenceYear:['سنة المرجع','number',1800,2200],observationType:['نوع التقدير',['CENSUS','ESTIMATE','PROJECTION','UNKNOWN']],notes:['ملاحظات','textarea',null,10000,false]},columns:{populationCount:'population_count',referenceYear:'reference_year',observationType:'observation_type',notes:'notes'}},
        HISTORY: {section:'history',fields:{eventYear:['سنة الحدث (اختياري)','number',-10000,2200,false],title:['عنوان الحدث','text',null,220],description:['وصف الحدث','textarea',null,10000]},columns:{eventYear:'event_year',title:'title',description:'description'}},
        LANDMARK: {section:'landmarks',fields:{name:['اسم المعلم','text',null,200],landmarkCategory:['نوع المعلم','text',null,80],description:['وصف المعلم','textarea',null,10000]},columns:{name:'name',landmarkCategory:'category',description:'description'}},
        ALTERNATIVE_NAME: {section:'names',fields:{name:['الاسم البديل','text',null,180],languageCode:['اللغة',['ar','en']],nameKind:['نوع الاسم',['ALTERNATIVE','FORMER','TRANSLITERATION']]},columns:{name:'name',languageCode:'language_code',nameKind:'name_kind'}}
    };
    const labels={CENSUS:'تعداد',ESTIMATE:'تقدير',PROJECTION:'إسقاط مستقبلي',UNKNOWN:'غير محدد',ar:'العربية',en:'الإنجليزية',ALTERNATIVE:'بديل',FORMER:'سابق',TRANSLITERATION:'كتابة صوتية'};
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
    function evidenceFields(container,prefix) {
        container.id ||= prefix+'-evidence-fields';
        const mode=field(container,prefix,'evidenceMode',['طريقة توثيق المصدر',['URL','PRINT','EXISTING']]);
        for(const [value,text] of [['URL','مصدر برابط'],['PRINT','مصدر مطبوع'],['EXISTING','مصدر مسجل برقم']]) [...mode.options].find(o=>o.value===value).textContent=text;
        const inputs={};
        for(const [key,spec] of Object.entries({sourceId:['رقم المصدر المسجل','number',1,null],title:['عنوان المصدر','text',null,250],publisher:['الناشر','text',null,180,false],url:['رابط المصدر','url',null,2000],publishedYear:['سنة نشر المصدر','number',1800,2200,false],note:['كيف يدعم المصدر هذه المعلومة؟ اذكر الصفحة أو القسم','textarea',null,4000]})) inputs[key]=field(container,prefix,'evidence-'+key,spec);
        function update() {
            for(const [key,input] of Object.entries(inputs)) {
                const enabled=key==='note' || (mode.value==='EXISTING'?key==='sourceId':key!=='sourceId' && (mode.value!=='PRINT'||key!=='url'));
                input.disabled=!enabled;input.hidden=!enabled;container.querySelector('label[for="'+input.id+'"]').hidden=!enabled;
                input.required=enabled && (['note','sourceId','title','url'].includes(key) || (mode.value==='PRINT'&&['publisher','publishedYear'].includes(key)));
            }
        }
        mode.addEventListener('change',update);update();
        Qaryati.arabicValidation(container);
        return {refresh:update,read() {
            const result={};
            for(const [key,input] of Object.entries(inputs)) if(!input.disabled) {
                if(!input.reportValidity()) throw Error('أكمل بيانات الدليل المطلوبة.');
                const value=input.value.trim();
                if(input.required&&!value)throw Error('أكمل بيانات الدليل المطلوبة.');
                if(value) result[key]=input.type==='number'?Number(value):value;
            }
            return result;
        }};
    }
    return {definitions,field,evidenceFields};
})();
