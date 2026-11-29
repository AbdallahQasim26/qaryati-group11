'use strict';
(() => {
    const $=id=>document.getElementById(id), el=Qaryati.element;
    const roles={VISITOR:'زائر',EDITOR:'محرر',VERIFIER:'مدقق',ADMIN:'مسؤول'};
    const status={PENDING:'قيد المراجعة',APPROVED:'مقبولة',REJECTED:'مرفوضة'};
    const actions={ROLE_CHANGED:'تغيير دور',ACCOUNT_CHANGED:'حالة حساب',CREDENTIAL_RESET:'إعادة ضبط اعتماد مدير محليًا',SUBMITTED:'إرسال مساهمة',APPROVED:'موافقة',REJECTED:'رفض',LOCALITY_IMPORT:'استيراد منسق',SHARED_EXPORT:'تصدير مشترك',SHARED_IMPORT:'استيراد مشترك'};
    const categories={VILLAGE:'بيانات التجمع',POPULATION:'السكان',HISTORY:'التاريخ',LANDMARK:'معلم',ALTERNATIVE_NAME:'اسم بديل'};
    const dates=value=>QaryatiI18n.date(value, {dateStyle:'medium',timeStyle:'short'});
    const page={users:0,contributions:0,quality:0,audit:0}, revision={};
    let current=null,epoch=0;
    const sectionTabs=new QaryatiSectionTabs($('adminSection'),{defaultTab:'overview',isAvailable:()=>current?.role==='ADMIN'});
    function message(text) { $('adminMessage').textContent=text; $('adminMessage').hidden=!text; }
    function clear() {
        epoch++;current=null;$('adminSection').hidden=true;sectionTabs.refresh();
        for(const id of ['adminStats','adminTrend','recentActivity','adminUsers','adminContributions','adminQuality','qualityStats','adminAudit']) $(id).replaceChildren();
        message('');
    }
    async function api(path,method='GET',body) {
        const response=await fetch(path,{method,cache:'no-store',credentials:'same-origin',headers:{'Content-Type':'application/json',...Qaryati.auth.csrfHeaders},body:body===undefined?undefined:JSON.stringify(body)});
        if(response.status===401 || response.status===403) {
            clear();$('adminNotice').hidden=false;$('adminNotice').textContent='انتهت الجلسة أو تغيرت الصلاحية. أعد التحقق من الحساب.';
            await Qaryati.auth.refresh();throw Error('لا تملك صلاحية تنفيذ العملية.');
        }
        if(!response.ok) throw Error(response.status===409?'تغيّرت البيانات أو سبق تنفيذ القرار. أعد تحميل السجل وراجعه قبل المحاولة.':response.status===400?'تحقق من الحقول والسبب المطلوب. لا يمكن خفض صلاحيتك أو تعطيل حسابك.':response.status===404?'السجل غير موجود.':'تعذر تنفيذ الطلب. حاول مرة أخرى.');
        return response.json();
    }
    function button(text,handler,kind='outline') {
        const b=el('button',text,kind);b.type='button';b.addEventListener('click',()=>busy(b,handler));return b;
    }
    async function busy(control,operation) {
        control.disabled=true;
        try { await operation(); } catch(error) { message(error.message || 'تعذر الاتصال بالخادم.'); }
        finally { if(control.isConnected)control.disabled=false; }
    }
    function stats(container,values) {
        container.replaceChildren(...values.map(([label,value])=>{
            const item=el('div','', 'admin-stat');item.append(el('span',label),el('strong',Qaryati.formatNumber(value)));return item;
        }));
    }
    function activity(item) {
        const row=el('article','', 'admin-row');
        const actor=el('p');
        const author=item.actorName ? QaryatiI18n.authored(el('bdi',item.actorName),{label:false}) : el('span','أداة محلية');
        const when=el('time'); when.dateTime=item.occurredAt;
        QaryatiI18n.bind(when,()=>{when.textContent=dates(item.occurredAt);});
        actor.append(author,item.actorId?' #'+item.actorId:'',' · ',when,' · ',item.eventId);
        row.append(el('h3',actions[item.action]||item.action),actor);
        const target=el('p',item.targetType==='USER'?'المستخدم':item.targetType==='CONTRIBUTION'?'المساهمة':'عملية البيانات');
        target.append(el('bdi',' #'+item.targetId));
        if(item.targetType==='CONTRIBUTION') { const link=el('a',' فتح قائمة المساهمات');link.href='#contributions';link.addEventListener('click',()=>{ $('contributionsFilter').reset();$('requestStatus').value='';page.contributions=0;load('contributions'); });target.append(link); }
        row.append(target);
        if(item.previousValue!==null || item.newValue!==null) {
            const change=el('p');
            const arrow=el('span',' ← ','change-direction');
            arrow.setAttribute('aria-hidden','true');
            change.append(el('bdi',roles[item.previousValue]??item.previousValue??'—'),arrow,
                el('bdi',roles[item.newValue]??item.newValue??'—'));
            row.append(change);
        }
        if(item.reason)row.append(QaryatiI18n.authored(el('p',item.reason,'admin-value')));return row;
    }
    function dailyChart(days) {
        const fields=['submitted','approved','rejected'];
        const maximum=Math.max(1,...days.flatMap(day=>fields.map(field=>day[field])));
        const table=el('table');
        table.append(el('caption','عدد المساهمات والقرارات لكل يوم بتوقيت UTC'));
        const headings=table.createTHead().insertRow();
        for(const label of ['اليوم','مرسلة','مقبولة','مرفوضة']) {
            const heading=el('th',label);heading.scope='col';headings.append(heading);
        }
        const body=table.createTBody();
        for(const day of days) {
            const row=body.insertRow(),date=el('th');date.scope='row';
            QaryatiI18n.bind(date,()=>{date.textContent=QaryatiI18n.language === 'ar'
                ? day.date : QaryatiI18n.date(day.date,{dateStyle:'medium',timeZone:'UTC'});});
            row.append(date);
            for(const field of fields) {
                const cell=row.insertCell();
                cell.append(el('span',Qaryati.formatNumber(day[field])));
                const bar=el('span','','trend-bar '+field);
                bar.style.width=(100*day[field]/maximum)+'%';bar.setAttribute('aria-hidden','true');cell.append(bar);
            }
        }
        $('adminTrend').replaceChildren(table);
    }
    async function overview() {
        const ticket=epoch,seq=revision.overview=(revision.overview||0)+1;
        const result=await api('/api/v1/admin/overview?days='+$('trendDays').value);if(ticket!==epoch || revision.overview!==seq)return;
        stats($('adminStats'),[['المستخدمون',result.users],['الحسابات النشطة',result.activeUsers],['التجمعات',result.localities],['إجمالي المساهمات',result.contributions],['قيد المراجعة',result.pending],['مقبولة',result.approved],['مرفوضة',result.rejected],['قرارات المراجعة',result.moderationDecisions]]);
        dailyChart(result.dailyActivity);
        $('recentActivity').replaceChildren(...result.recentActivity.map(activity));
        if(!result.recentActivity.length)$('recentActivity').append(el('p','لا توجد نشاطات مسجلة بعد.'));
    }
    function pager(kind,result) {
        const prev=button('السابق',async()=>{page[kind]--;await load(kind);});prev.disabled=result.first;
        const next=button('التالي',async()=>{page[kind]++;await load(kind);});next.disabled=result.last;
        $(kind+'Pager').replaceChildren(prev,el('span',`صفحة ${result.number+1} · ${result.totalElements} سجل`),next);
    }
    async function load(kind) {
        const ticket=epoch,seq=revision[kind]=(revision[kind]||0)+1;
        const container=$({users:'adminUsers',contributions:'adminContributions',quality:'adminQuality',audit:'adminAudit'}[kind]);
        container.textContent='جارٍ التحميل…';$(kind+'Pager').replaceChildren();
        const query=new URLSearchParams([...new FormData($(kind+'Filter'))].filter(([,v])=>v!==''));query.set('page',page[kind]);query.set('size','10');
        try {
            const result=await api(`/api/v1/admin/${kind==='quality'?'data-quality':kind}?${query}`);
            if(ticket!==epoch || revision[kind]!==seq)return;
            const data=kind==='quality'?result.records:result;
            const render={users:userRow,contributions:contributionRow,quality:qualityRow,audit:activity}[kind];
            container.replaceChildren(...data.content.map(render));
            if(!data.content.length)container.append(el('p','لا توجد نتائج لهذه المرشحات.'));
            if(kind==='quality')stats($('qualityStats'),[['بيانات ناقصة',result.incomplete],['نقص المصادر',result.missingEvidence],['موقع غير متحقق',result.unverifiedLocation],['تشابه محتمل',result.possibleDuplicates]]);
            pager(kind,data);
        } catch(error) {
            if(ticket!==epoch || revision[kind]!==seq)return;
            container.replaceChildren(el('p',error.message),button('إعادة المحاولة',()=>load(kind)));
        }
    }
    function userRow(user) {
        const row=el('article','', 'admin-row');row.dataset.userId=user.id;
        const name=el('h3');
        name.append(QaryatiI18n.authored(el('bdi',user.displayName),{label:false}), ' · #'+user.id);
        row.append(name,el('p',`${user.email} · ${roles[user.role]} · ${user.active?'نشط':'معطّل'}`));
        const form=el('form');form.className='actions';
        const roleLabel=el('label','الدور الجديد'),select=el('select');select.name='role';select.id='admin-role-'+user.id;roleLabel.htmlFor=select.id;
        for(const [value,label]of Object.entries(roles)){const option=el('option',label);option.value=value;select.append(option);}select.value=user.role;select.disabled=user.id===current.id;roleLabel.append(select);
        const reasonLabel=el('label','سبب التغيير'),reason=el('textarea');reason.id='admin-user-reason-'+user.id;reason.name='reason';reason.maxLength=2000;reason.required=true;reasonLabel.htmlFor=reason.id;reasonLabel.append(reason);
        const save=el('button','حفظ الدور');save.type='submit';save.disabled=user.id===current.id;
        const active=button(user.active?'تعطيل الحساب':'تفعيل الحساب',()=>change('active'),user.active?'danger':'outline');active.disabled=user.id===current.id;
        form.append(roleLabel,reasonLabel,save,active);row.append(form);
        form.addEventListener('submit',e=>{e.preventDefault();busy(save,()=>change('role'));});
        async function change(kind) {
            if(!form.reportValidity() || !reason.value.trim())throw Error('اكتب سببًا واضحًا للتغيير.');
            if(kind==='role' && select.value===user.role)return;
            if(!await Qaryati.confirmAction(`تأكيد ${kind==='role'?'تغيير دور':'تغيير حالة'} ${user.displayName} (#${user.id})؟ ستُلغى جلساته الحالية.`,'تأكيد التغيير',{danger:kind==='active'&&user.active}))return;
            // Disable both actions while the same version is in flight.
            save.disabled=true;active.disabled=true;
            try {
                await api(`/api/v1/admin/users/${user.id}/${kind}`,'PATCH',{reason:reason.value.trim(),expectedVersion:user.version,...(kind==='role'?{role:select.value}:{active:!user.active})});
                message('تم حفظ التغيير وتسجيله وإلغاء الجلسات.');await Promise.all([load('users'),overview(),load('audit')]);
            } finally { if(save.isConnected){save.disabled=false;active.disabled=false;} }
        }
        return row;
    }
    function contributionRow(item) {
        const row=el('article','', 'admin-row');row.dataset.requestId=item.id;
        row.append(el('h3',`#${item.id} · ${item.proposedName||categories[item.category]} · ${status[item.status]}`),el('p',`${item.editorName} (#${item.editorId}) · ${dates(item.createdAt)}${item.villageId?' · تجمع #'+item.villageId:''}`));
        const detail=el('div');row.append(button('فحص المساهمة والأدلة',async()=>{
            const ticket=epoch;const result=await api('/api/v1/edit-requests/'+item.id);if(ticket===epoch && row.isConnected)await showDetail(result,detail);
        }),detail);return row;
    }
    async function showDetail(detail,container) {
        const item=detail.request;container.replaceChildren();
        const definition=QaryatiContributions.definitions[item.category];
        const fields=definition?Object.fromEntries(Object.entries(definition.fields).map(([k,v])=>[k,v[0]])):{nameAr:'الاسم العربي',nameEn:'الاسم الإنجليزي',governorate:'المحافظة',latitude:'خط العرض',longitude:'خط الطول',locationDescription:'وصف الموقع',nameOrigin:'أصل التسمية'};
        const proposed=detail.fact||detail.proposed||{},before=detail.currentFact||detail.current||{};
        const table=el('table'),head=el('thead'),tr=el('tr');for(const label of ['الحقل','المنشور حاليًا','المقترح']){const th=el('th',label);th.scope='col';tr.append(th);}head.append(tr);table.append(head);
        const body=el('tbody');for(const [key,label]of Object.entries(fields)){const r=el('tr'),th=el('th',label);th.scope='row';const values=[before[definition?.columns[key]||key],proposed[key]];r.append(th,...values.map(value=>{const cell=el('td');cell.append(value == null ? '—' : QaryatiContributions.displayField(el('span'),key,value));return cell;}));body.append(r);}table.append(body);
        const wrap=el('div','', 'table-scroll');wrap.append(table);container.append(wrap);
        if(item.villageId){const link=el('a','عرض الملف المنشور للتجمع #'+item.villageId);link.href='/village.html?id='+item.villageId;container.append(link);}
        if(detail.evidence){
            const e=detail.evidence,box=el('div','', 'admin-evidence'),reference=el('p','مصدر #'+e.sourceId+' · ');
            reference.append(QaryatiI18n.authored(el('bdi',e.title)),' · ',QaryatiI18n.authored(el('bdi',[e.publisher,e.publishedYear].filter(Boolean).join(' '))));
            box.append(el('h4','الدليل المقدم'),reference,QaryatiI18n.authored(el('p',e.note,'admin-value')),Qaryati.sourceNode(e.title,e.url));container.append(box);
        }
        else container.append(el('p','هذا طلب قديم بلا دليل مسجل؛ الموافقة تتطلب إضافة مصدر موثق.','notice'));
        if(item.reviewComment)container.append(QaryatiI18n.authored(el('p',`${item.reviewerName} · ${dates(item.reviewedAt)} · ${item.reviewComment}`,'admin-value')));
        if(detail.publication)container.append(el('p',`حُفظ النشر للسجل #${detail.publication.record_id} مع نسختيه قبل التغيير وبعده في ${dates(detail.publication.published_at)}.`));
        if(detail.conflict)container.append(el('p','تغيّرت البيانات المنشورة. الموافقة محظورة؛ يمكن الرفض مع السبب.','notice'));
        if(item.status!=='PENDING')return;
        if(item.editorId===current.id){container.append(el('p','لا يمكنك مراجعة مساهمتك الشخصية.','notice'));return;}
        const form=el('form'),label=el('label','سبب القرار (إلزامي)'),comment=el('textarea');comment.id='admin-review-'+item.id;comment.required=true;comment.maxLength=2000;label.htmlFor=comment.id;form.append(label,comment);
        let evidence;
        if(!detail.evidence){const fieldset=el('fieldset');fieldset.append(el('legend','دليل الموافقة على الطلب القديم'));form.append(fieldset);evidence=QaryatiContributions.evidenceFields(fieldset,'admin-evidence-'+item.id);}
        const controls=el('div','', 'actions');
        for(const decision of ['APPROVED','REJECTED']){
            const b=el('button',decision==='APPROVED'?'موافقة ونشر':'رفض مع السبب',decision==='REJECTED'?'danger':'');b.type='submit';b.value=decision;b.disabled=decision==='APPROVED'&&detail.conflict;controls.append(b);
        }form.append(controls);container.append(form);
        // Evidence fields are relevant only to approval; rejection must remain possible without inventing a source.
        form.noValidate=true;
        form.addEventListener('submit',async event=>{
            event.preventDefault();if(form.dataset.busy)return;
            const decision=event.submitter.value;
            if(!comment.value.trim()){comment.reportValidity();message('اكتب سبب القرار أولًا.');return;}
            form.dataset.busy='1';for(const b of controls.children)b.disabled=true;
            try {
                const citation=decision==='APPROVED'&&evidence?evidence.read():undefined;
                if(!await Qaryati.confirmAction(decision==='APPROVED'?`ستُنشر المساهمة #${item.id} للجميع. هل تؤكد القرار بعد فحص الدليل؟`:`تأكيد رفض المساهمة #${item.id} مع حفظ السبب؟`,'تأكيد القرار',{danger:decision==='REJECTED'}))return;
                await api(`/api/v1/edit-requests/${item.id}/review`,'POST',{decision,comment:comment.value.trim(),evidence:citation});
                message('حُفظ القرار وسجل المراجعة.');await Promise.all([load('contributions'),load('audit'),overview(),load('quality')]);
            }catch(error){message(error.message);}
            finally{delete form.dataset.busy;for(const b of controls.children)b.disabled=b.value==='APPROVED'&&detail.conflict;}
        });
    }
    function qualityRow(item) {
        const row=el('article','', 'admin-row'),link=el('a',`#${item.id} · `);link.href='/village.html?id='+item.id;
        link.append(QaryatiI18n.nameNode(el('bdi'),item));
        const h=el('h3');h.append(link);
        row.append(h,el('p',Qaryati.regionLabel(item)),el('p',[[item.incomplete,'بيانات أساسية ناقصة'],[item.missingEvidence,'نقص في المصادر'],[item.unverifiedLocation,'موقع غير متحقق'],[item.possibleDuplicate,'تشابه اسم ومنطقة يحتاج فحصًا']].filter(([yes])=>yes).map(([,label])=>label).join(' · ')));return row;
    }
    for(const kind of Object.keys(page))$(kind+'Filter').addEventListener('submit',event=>{event.preventDefault();page[kind]=0;load(kind);});
    $('refreshOverview').addEventListener('click',event=>busy(event.target,overview));
    $('trendDays').addEventListener('change',event=>{
        $('adminTrend').replaceChildren();
        busy(event.target,overview);
    });
    function refreshVisibleOverview() {
        if(current && !document.hidden && sectionTabs.active==='overview') {
            overview().catch(error=>message(error.message));
        }
    }
    window.setInterval(refreshVisibleOverview,60000);
    document.addEventListener('visibilitychange',refreshVisibleOverview);
    function state(snapshot) {
        if(snapshot.status==='authenticated' && snapshot.user.role==='ADMIN'){
            if(current?.id===snapshot.user.id)return;current=snapshot.user;epoch++;$('adminSection').hidden=false;$('adminNotice').hidden=true;
            sectionTabs.refresh();
            Promise.all([overview(),...Object.keys(page).map(load)]).catch(e=>message(e.message));
        }else{
            clear();$('adminNotice').hidden=false;
            $('adminNotice').replaceChildren(el('span',snapshot.status==='loading'?'جارٍ التحقق من صلاحية الإدارة…':snapshot.status==='error'?'تعذر التحقق من الحساب. استخدم إعادة المحاولة في رأس الصفحة.':'هذه الصفحة متاحة للمسؤولين فقط. '));
            if(snapshot.known){const link=el('a','الانتقال إلى الحساب');link.href='/review.html#accountSection';$('adminNotice').append(link);}
        }
    }
    document.addEventListener('qaryati:auth-state',event=>state(event.detail));state(Qaryati.auth.snapshot());
})();
