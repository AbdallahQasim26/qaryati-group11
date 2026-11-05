'use strict';
// The login is an HttpOnly cookie, so this page never holds a token. `current` is what the server last confirmed.
let current = null;
let loadedVillageId = null;
let loadedRevision = null;
let loadedFactId = null;
let loadedFactRevision = null;
let loadedProfile = null;
const pages = {mine: 0, pending: 0, users: 0};
const pageSize = 10;
const $ = id => document.getElementById(id);
const msg = (text, kind = '') => { $('message').hidden = !text; $('message').textContent = text; $('message').className = 'sticky-message' + (kind ? ' is-' + kind : ''); };
const roles = {VISITOR:'زائر',EDITOR:'محرر',VERIFIER:'مدقق',ADMIN:'مسؤول'};
const statuses = {PENDING:'قيد المراجعة',APPROVED:'مقبول',REJECTED:'مرفوض'};
const types = {CREATE:'إضافة',UPDATE:'تعديل',ADD_FACT:'إضافة معلومة',CORRECT_FACT:'تصحيح معلومة'};
const categories = {VILLAGE:'بيانات التجمع',POPULATION:'السكان',HISTORY:'حدث تاريخي',LANDMARK:'معلم',ALTERNATIVE_NAME:'اسم بديل'};
const fields = {nameAr:'الاسم العربي',nameEn:'الاسم الإنجليزي',governorate:'المحافظة',latitude:'خط العرض',longitude:'خط الطول',locationDescription:'وصف الموقع',nameOrigin:'أصل التسمية'};
const node = (tag, text) => { const item = document.createElement(tag); item.textContent = text ?? ''; return item; };
const values = form => Object.fromEntries(new FormData(form).entries());
const date = value => value ? new Date(value).toLocaleString('ar') : '';
const REVIEWERS = ['VERIFIER','ADMIN'];
const EDITORS = ['VISITOR','EDITOR','VERIFIER','ADMIN'];
const {definitions,field,evidenceFields} = QaryatiContributions;
const requestedVillage = /^[1-9]\d*$/.test(new URLSearchParams(location.search).get('village') ?? '') ? new URLSearchParams(location.search).get('village') : null;

for (const form of document.forms) {
    if (['loginForm', 'registerForm'].includes(form.id)) continue;
    Qaryati.arabicValidation(form);
    for (const label of form.querySelectorAll('label')) {
        const input = label.nextElementSibling;
        if (input?.matches('input,select,textarea')) {
            input.id ||= form.id + '-' + input.name; label.htmlFor = input.id;
        }
    }
    form.addEventListener('submit', () => { msg('جارٍ تنفيذ الطلب…'); });
}
for (const input of document.querySelectorAll('textarea')) input.maxLength = 10000;
for (const option of $('roleForm').elements.role.options) option.textContent = roles[option.value];

function resetSession() {
    current = null;
    Qaryati.auth.set(null, {reason: 'expired'});
    clearAccountData();
    showSections(false);
}
function clearAccountData() {
    $('editForm').reset(); $('roleForm').reset(); changeCategory();
    for (const key of Object.keys(pages)) pages[key] = 0;
    for (const id of ['mineList','pendingList','userList']) $(id).replaceChildren();
}
async function api(path, method = 'GET', body = null) {
    const requestUser = current?.id;
    const headers = {Accept:'application/json', ...Qaryati.auth.csrfHeaders};
    if (body !== null) headers['Content-Type'] = 'application/json';
    let response;
    try {
        response = await fetch(path, {method, headers, cache:'no-store', body:body === null ? undefined : JSON.stringify(body)});
    } catch {
        throw Error('تعذر الاتصال بالخادم. تحقق من اتصالك ثم حاول مرة أخرى.');
    }
    const data = response.status === 204 ? {} : await response.json().catch(() => ({}));
    if (requestUser && requestUser !== current?.id) throw Error('تغيرت الجلسة. أعد تنفيذ الإجراء بعد تسجيل الدخول.');
    if (!response.ok) {
        if (response.status === 401 && current) { resetSession(); throw Error('انتهت الجلسة أو تغيرت صلاحياتك. سجل الدخول مجددًا.'); }
        if (data.message === 'You cannot review your own request') throw Error('لا يمكنك مراجعة طلبك الشخصي.');
        if (response.status === 403) throw Error('لا تملك صلاحية تنفيذ هذا الإجراء.');
        const field = /^draft\.(\w+):/.exec(data.message ?? '')?.[1];
        if (fields[field]) throw Error(`تحقق من قيمة الحقل: ${fields[field]}.`);
        const errors = {'Rejection requires a reason':'يجب كتابة سبب الرفض.','Request already reviewed':'تمت مراجعة هذا الطلب سابقًا.',
            'Village no longer exists':'لم تعد هذا التجمع موجودة.','Village not found':'التجمع غير موجودة.','Request not found':'الطلب غير موجود.',
            'Village changed after the request was submitted':'تغيرت بيانات التجمع بعد إرسال الطلب. ارفض الطلب مع توضيح السبب واطلب اقتراحًا محدثًا.',
            'Village changed before the proposal was submitted':'تغيرت بيانات التجمع أثناء التحرير. حمّل البيانات الحالية ثم أعد التعديل.',
            'Cannot remove your own admin role':'لا يمكنك إزالة صلاحية المسؤول عن حسابك.'};

        throw Error(errors[data.message] || (response.status === 400 ? 'تحقق من الحقول المطلوبة وحدود القيم المدخلة.' : response.status === 404 ? 'السجل غير موجود.' : 'تعذر تنفيذ الطلب. حاول مجددًا.'));
    }
    return data;
}
async function busy(button, operation) {
    button.disabled = true;
    try { await operation(); } catch (error) { msg(error.message, 'error'); } finally { button.disabled = false; }
}
/** Explains a navigation link whose section this account cannot see. The backend enforces it either way. */
function revealRequestedSection(moveFocus = true) {
    const notice = $('accessNotice');
    const id = location.hash.slice(1);
    if (['loginForm', 'registerForm', 'accountSection'].includes(id)) { notice.hidden = true; return; }
    const needs = {editorSection:{roles:EDITORS, login:'سجل الدخول لإرسال مساهمة موثقة للمراجعة.', denied:'سجل الدخول لإرسال مساهمة موثقة.'},
        reviewSection:{roles:REVIEWERS, login:'سجل الدخول بحساب مدقق أو مسؤول لمراجعة الطلبات.', denied:'مراجعة الطلبات متاحة للمدقق والمسؤول فقط.'},
        adminSection:{roles:['ADMIN'], login:'سجل الدخول بحساب مسؤول لإدارة الصلاحيات.', denied:'إدارة الصلاحيات متاحة للمسؤول فقط.'}}[id];
    const allowed = !needs || needs.roles.includes(current?.role);
    notice.hidden = allowed;
    if (!allowed) notice.textContent = current ? needs.denied : needs.login;
    const target = allowed ? document.getElementById(id) : $('accountSection');
    if (moveFocus && target && !target.hidden && (id || location.hash)) { target.scrollIntoView({block:'start'}); target.focus({preventScroll:true}); }
}
addEventListener('hashchange', () => revealRequestedSection());
async function loadVillageChoices() {
    const select = edit.elements.villageId;
    const villages = await api('/api/v1/villages');
    const chosen = select.value;
    select.replaceChildren(select.options[0]);
    villages.sort((a, b) => a.nameAr.localeCompare(b.nameAr, 'ar'));
    for (const village of villages) {
        const option = node('option', `#${village.id} — ${village.nameAr} — ${Qaryati.regionLabel(village)}`);
        option.value = village.id; select.append(option);
    }
    select.value = chosen;
    const known = [...new Set(villages.map(village => village.governorate).filter(Boolean))].sort();
    $('governorateOptions').replaceChildren(...known.map(name => { const option = node('option'); option.value = name; return option; }));
}
async function loadSelectedVillage() {
    const id = Number(edit.elements.villageId.value);
    if (!Number.isSafeInteger(id) || id < 1) throw Error('اختر التجمع أولًا.');
    const profile = await api(`/api/v1/villages/${id}/profile`);
    loadedProfile=profile;
    if (edit.elements.category.value === 'VILLAGE') for (const field of Object.keys(fields)) edit.elements[field].value = profile[field] ?? '';
    const historical=profile.governorate==null && ['HISTORICAL','DEPOPULATED','DESTROYED'].includes(profile.historicalStatus);
    edit.elements.governorate.required=!historical;
    edit.elements.governorate.placeholder=historical?'لا تُنسب لهذا التجمع محافظة حالية؛ يُعرض قضاؤه التاريخي في الملف.':'';
    loadedVillageId = id; loadedRevision = profile.revision;
    fillTargetChoices();
    msg(`تم تحميل بيانات ${profile.nameAr}. عدّل الحقول ثم أرسل الطلب.`);
}
/** A village's "suggest an edit" link opens the form on that village once the account can edit. */
async function openRequestedVillage() {
    if (!requestedVillage || !EDITORS.includes(current?.role)) return;
    edit.elements.changeType.value = 'UPDATE'; changeType();
    if (/^[1-9]\d*$/.test(requestedVillage) && ![...edit.elements.villageId.options].some(o=>o.value===requestedVillage)) {
        const locality=await api('/api/v1/villages/'+encodeURIComponent(requestedVillage));
        const option=node('option',locality.nameAr);option.value=requestedVillage;edit.elements.villageId.append(option);
    }
    edit.elements.villageId.value = requestedVillage;
    if (edit.elements.villageId.value === requestedVillage) await loadSelectedVillage();
}
function showSections(navigate = true) {
    const role = current?.role;
    const known = Qaryati.auth.snapshot().known;
    $('editorSection').hidden = !known || !EDITORS.includes(role);
    $('mineSection').hidden = !known || !current;
    $('reviewSection').hidden = !known || !REVIEWERS.includes(role);
    $('adminSection').hidden = !known || role !== 'ADMIN';
    const tabs = [['accountSection','حسابي'],['editorSection','اقتراح تعديل'],['mineSection','طلباتي'],['reviewSection','مراجعة الطلبات'],['adminSection','الصلاحيات']].filter(([id]) => !$(id).hidden);
    $('accountTabs').hidden = !known || !current;
    $('accountTabs').replaceChildren(...tabs.map(([id, label]) => { const row = node('li'); const link = node('a', label); link.href = '#' + id; row.append(link); return row; }));
    revealRequestedSection(navigate);
}
async function enterSession() {
    showSections();
    await loadRequests('mine');
    if (REVIEWERS.includes(current?.role)) await loadRequests('pending');
    if (EDITORS.includes(current?.role)) { await loadVillageChoices(); await openRequestedVillage(); }
}
/** Follows the server's view of the session, including a logout from the header or another tab. */
async function syncSession(user) {
    if (!user && current) {
        current = null; clearAccountData(); showSections(false); msg('');
    } else if (user && (user.id !== current?.id || user.role !== current?.role)) {
        if (current) clearAccountData();
        current = user;
        showSections(false);
        try { await enterSession(); } catch (error) { msg(error.message, 'error'); }
    } else {
        if (user) current = user;
        showSections(false);
    }
}
document.addEventListener('qaryati:auth', event => { void syncSession(event.detail.user); });
// A failed session check hides privileged controls without discarding an editor's draft.
document.addEventListener('qaryati:auth-state', () => showSections(false));
async function restoreSession() {
    await Qaryati.auth.ready;
    const {known, user} = Qaryati.auth.snapshot();
    if (known) await syncSession(user);
    else showSections();
}
const edit = $('editForm');
const submissionEvidence=evidenceFields($('submissionEvidence'),'submission');
function fillTargetChoices() {
    loadedFactId=null;loadedFactRevision=null;
    const select=edit.elements.targetRecordId;select.replaceChildren(node('option','اختر سجلًا…'));select.options[0].value='';
    const definition=definitions[edit.elements.category.value];
    for(const record of loadedProfile?.[definition?.section] || []) {
        if(record.nameKind==='CURRENT') continue;
        const option=node('option',`#${record.id} — ${record.name || record.title || record.referenceYear} — ${record.populationCount ?? record.description ?? record.nameKind ?? ''}`);
        option.value=record.id;select.append(option);
    }
}
function changeCategory() {
    const category=edit.elements.category.value;const identity=category==='VILLAGE';
    $('identityFields').hidden=!identity;$('identityFields').disabled=!identity;
    $('factFields').hidden=identity;$('factFields').disabled=identity;
    $('factFields').replaceChildren(node('legend','تفاصيل المعلومة'));
    if(!identity) for(const [key,spec] of Object.entries(definitions[category].fields)) field($('factFields'),'fact',key,spec);
    if(!identity)Qaryati.arabicValidation($('factFields'));
    edit.elements.changeType.replaceChildren(...(identity?[['CREATE','إضافة تجمع جديد'],['UPDATE','تعديل تجمع موجود']]:[['ADD_FACT','إضافة معلومة'],['CORRECT_FACT','تصحيح سجل منشور']]).map(([value,label])=>{const option=node('option',label);option.value=value;return option;}));
    changeType();
}
edit.elements.category.addEventListener('change',changeCategory);
function changeType() {
    loadedVillageId = null; loadedRevision = null;
    loadedFactId=null;loadedFactRevision=null;loadedProfile=null;
    $('identityCandidates').replaceChildren();
    submissionEvidence.refresh();
    edit.elements.governorate.required=true; edit.elements.governorate.placeholder='';
    const selected = edit.elements.changeType.value !== 'CREATE';
    edit.elements.villageId.disabled = !selected; edit.elements.villageId.required = selected;
    const correction=edit.elements.changeType.value==='CORRECT_FACT';
    $('targetRecord').hidden=!correction;edit.elements.targetRecordId.disabled=!correction;edit.elements.targetRecordId.required=correction;
    $('loadVillage').hidden = !selected;
    if(selected && edit.elements.villageId.value) busy($('loadVillage'),loadSelectedVillage);
}
edit.elements.changeType.addEventListener('change', () => {
    changeType();
    // Picks up villages published since the list was last fetched.
    if (edit.elements.changeType.value !== 'CREATE') loadVillageChoices().catch(error => msg(error.message, 'error'));
});
edit.elements.villageId.addEventListener('change', () => {
    loadedVillageId = null; loadedRevision = null;
    if (edit.elements.villageId.value) busy($('loadVillage'), loadSelectedVillage);
});
$('loadVillage').addEventListener('click', event => busy(event.target, loadSelectedVillage));
$('findVillage').addEventListener('click',event=>busy(event.target,async()=>{
    const query=$('localityQuery').value.trim();if(!query)throw Error('أدخل اسم التجمع للبحث.');
    const result=await api('/api/v1/villages/search?'+new URLSearchParams({name:query,size:'50',match:'CONTAINS'}));
    const select=edit.elements.villageId;select.replaceChildren(node('option','اختر تجمع…'));select.options[0].value='';
    for(const village of result.villages){const option=node('option',`#${village.id} — ${village.nameAr} — ${Qaryati.regionLabel(village)}`);option.value=village.id;select.append(option);}
    loadedVillageId=null;loadedRevision=null;loadedFactId=null;loadedFactRevision=null;
    msg(`عُثر على ${result.totalElements} تجمع. اختر المعرّف والمنطقة الصحيحين؛ يعرض الاختيار أول 50 نتيجة.`);
}));
edit.elements.targetRecordId.addEventListener('change',()=>busy($('loadVillage'),async()=>{
    loadedFactId=null;loadedFactRevision=null;
    const id=Number(edit.elements.targetRecordId.value);if(!id)return;
    const category=edit.elements.category.value;
    const record=await api(`/api/v1/villages/${edit.elements.villageId.value}/facts/${category}/${id}`);
    for(const key of Object.keys(definitions[category].fields)) edit.elements[key].value=record.fact[key] ?? '';
    loadedFactId=id;loadedFactRevision=record.baseline;
}));
async function showIdentityCandidates(name,container) {
    const result=await api('/api/v1/villages/identity-candidates?'+new URLSearchParams({name}));
    container.replaceChildren(node('p',result.candidates.length?'تجمعات منشورة متشابهة؛ راجع المعرّف والمنطقة والمصدر قبل إنشاء هوية جديدة:':'لم يظهر تطابق بالاسم. هذا لا يثبت أن التجمع جديد.'));
    for(const candidate of result.candidates){const line=node('p',`#${candidate.id} — ${candidate.nameAr} — ${Qaryati.regionLabel(candidate)} — ${candidate.externalIds.map(id=>id.provider+': '+id.value).join('، ')} `);const link=node('a','عرض الملف');link.href='/village.html?id='+candidate.id;line.append(link);container.append(line);}
    if(result.hasMore)container.append(node('p','توجد نتائج إضافية؛ ضيّق البحث في صفحة التجمعات.'));
}
$('checkIdentity').addEventListener('click',event=>busy(event.target,async()=>{
    const name=edit.elements.nameAr.value.trim();if(!name)throw Error('أدخل الاسم العربي أولًا.');
    await showIdentityCandidates(name,$('identityCandidates'));
}));
edit.addEventListener('submit', event => {
    event.preventDefault(); busy(event.submitter, async () => {
        const data = values(edit); const update = data.changeType === 'UPDATE';
        const identity=data.category==='VILLAGE';
        if (data.changeType!=='CREATE' && loadedVillageId !== Number(data.villageId)) throw Error('اختر التجمع وانتظر تحميل بياناته الحالية قبل الإرسال.');
        const draft = Object.fromEntries(Object.keys(fields).map(key => [key, data[key]?.trim() || null]));
        if ((draft.latitude === null) !== (draft.longitude === null)) throw Error('أدخل خطي العرض والطول معًا، أو اترك الاثنين فارغين.');
        for (const key of ['latitude','longitude']) draft[key] = draft[key] === null ? null : Number(draft[key]);
        const proposal={changeType:data.changeType,villageId:data.changeType==='CREATE'?null:Number(data.villageId),evidence:submissionEvidence.read()};
        if(identity){proposal.draft=draft;proposal.baseHash=update?loadedRevision:null;}
        else {
            proposal.fact={category:data.category};
            for(const [key,spec] of Object.entries(definitions[data.category].fields)){const value=data[key]?.trim();proposal.fact[key]=!value?null:spec[1]==='number'?Number(value):value;}
            if(data.changeType==='CORRECT_FACT') {
                if(loadedFactId!==Number(data.targetRecordId))throw Error('اختر السجل وانتظر تحميل نسخته الحالية.');
                proposal.targetRecordId=loadedFactId;proposal.baseHash=loadedFactRevision;
            }
        }
        const result = await api('/api/v1/edit-requests', 'POST', proposal);
        edit.reset(); changeCategory(); pages.mine = 0; await loadRequests('mine');
        msg(`تم إرسال الطلب رقم ${result.id} للمراجعة. لن ينشر قبل الموافقة، ويمكنك متابعة حالته في «طلباتي».`, 'success');
    });
});
function requestSummary(request) {
    const item = node('article'); item.className = 'item';
    const badge = node('span', statuses[request.status] || request.status); badge.className = 'badge status-' + request.status;
    item.append(node('h3', `#${request.id} — ${types[request.changeType] || request.changeType} — ${request.proposedName || categories[request.category]}`), badge,
        node('p', `المرسل: ${request.editorName} — ${date(request.createdAt)}`));
    if (request.villageId) { const line = node('p'); const link = node('a', 'الملف المنشور لهذا التجمع'); link.href = '/village.html?id=' + encodeURIComponent(request.villageId); line.append(link); item.append(line); }
    if (request.reviewedAt) item.append(node('p', `المراجع: ${request.reviewerName} — ${date(request.reviewedAt)}`));
    if (request.reviewComment) item.append(node('p', 'ملاحظة المراجعة: ' + request.reviewComment));
    return item;
}
async function displayDetail(id, container, reviewable) {
    const detail = await api('/api/v1/edit-requests/' + id);
    const request = detail.request;
    container.replaceChildren();
    const table = node('table'); const heading = node('tr');
    for (const text of ['الحقل','المنشور حاليًا','المقترح']) { const th = node('th', text); th.scope = 'col'; heading.append(th); }
    const head = node('thead'); head.append(heading); table.append(head); const body = node('tbody');
    const factDefinition=definitions[request.category];
    const proposedValues=detail.fact || detail.proposed;
    const currentValues=detail.currentFact || detail.current;
    const comparisonFields=factDefinition?Object.fromEntries(Object.entries(factDefinition.fields).map(([key,spec])=>[key,spec[0]])):fields;
    for (const [key, label] of Object.entries(comparisonFields)) {
        const row = node('tr'); const th = node('th', label); th.scope = 'row';
        const currentKey=factDefinition?factDefinition.columns[key]:key;
        const proposed = node('td', proposedValues[key] ?? 'غير متوفر');
        // Only an UPDATE has published values to differ from.
        if (currentValues && String(currentValues[currentKey] ?? '') !== String(proposedValues[key] ?? '')) {
            row.className = 'changed'; const tag = node('span', 'تغيّر في هذا الطلب'); tag.className = 'changed-tag'; proposed.append(tag);
        }
        row.append(th, node('td', currentValues ? currentValues[currentKey] ?? 'غير متوفر' : 'معلومة جديدة'), proposed); body.append(row);
    }
    table.append(body); const wrapper = node('div'); wrapper.className = 'table-scroll'; wrapper.append(table); container.append(wrapper);
    if(detail.evidence){const source=detail.evidence;container.append(node('h4','الدليل المقدم'),node('p',`${source.title} — ${source.publisher || ''} ${source.publishedYear || ''} — مصدر #${source.sourceId}`),node('p',source.note));const url=Qaryati.safeHttpUrl(source.url);if(url){const link=node('a','قراءة المصدر');link.href=url;link.target='_blank';link.rel='noopener noreferrer';container.append(link);}}
    if(request.changeType==='CREATE'){const candidates=node('div');container.append(candidates);await showIdentityCandidates(detail.proposed.nameAr,candidates);}
    if(detail.publication)container.append(node('p',`نُشر السجل #${detail.publication.record_id} بتاريخ ${date(detail.publication.published_at)}. حُفظت نسخة قبل التغيير وبعده في سجل الطلب.`));
    if (detail.conflict) { const warning = node('p', 'تغيرت البيانات المنشورة منذ إرسال الطلب. الموافقة ممنوعة؛ يمكنك رفضه مع بيان السبب.'); warning.className = 'notice'; container.append(warning); }
    if (!reviewable || request.status !== 'PENDING') return;
    if (request.editorId === current?.id) { container.append(node('p', 'لا يمكنك مراجعة طلبك الشخصي.')); return; }
    const label = node('label', 'سبب قرار المراجعة (إلزامي للموافقة والرفض)'); const comment = node('textarea');
    comment.id = 'review-comment-' + id; comment.maxLength = 2000; label.htmlFor = comment.id;
    container.append(label, comment);
    let reviewEvidence;
    if(!detail.evidence){const evidence=node('fieldset');evidence.append(node('legend','دليل مطلوب قبل الموافقة على طلب قديم غير موثق'));container.append(evidence);reviewEvidence=evidenceFields(evidence,'review-'+id);}
    const actions = node('div'); actions.className = 'actions'; actions.style.marginTop = '10px';
    const buttons = [];
    const setDecisionButtons = disabled => { for (const [button, blocked] of buttons) button.disabled = disabled || blocked; };
    for (const decision of ['APPROVED','REJECTED']) {
        const approving = decision === 'APPROVED';
        const button = node('button', approving ? 'موافقة ونشر' : 'رفض مع السبب');
        button.type = 'button';
        if (!approving) button.className = 'danger';
        buttons.push([button, detail.conflict && approving]);
        button.addEventListener('click', async () => {
            // Both buttons stay disabled until this decision finishes, so it cannot be sent twice.
            setDecisionButtons(true);
            try {
                if (!comment.value.trim()) throw Error('اكتب سبب قرار المراجعة أولًا.');
                const confirmed = await Qaryati.confirmAction(approving
                    ? `ستُنشر بيانات الطلب #${id} (${request.proposedName || categories[request.category]}) للجميع مباشرة. هل تريد المتابعة؟`
                    : `سيُرفض الطلب #${id} (${request.proposedName || categories[request.category]}) ولن يمكن التراجع عن القرار. هل تريد المتابعة؟`,
                    approving ? 'نعم، انشر' : 'نعم، ارفض', {danger:!approving});
                if (!confirmed) return;
                await api(`/api/v1/edit-requests/${id}/review`, 'POST', {decision,comment:comment.value.trim(),evidence:approving&&reviewEvidence?reviewEvidence.read():undefined});
                await loadRequests('pending');
                msg(approving ? 'تمت الموافقة ونشر البيانات، وحُفظ اسم المراجع.' : 'تم رفض الطلب، وحُفظ السبب واسم المراجع.', 'success');
            } catch (error) { msg(error.message, 'error'); } finally { setDecisionButtons(false); }
        });
        actions.append(button);
    }
    setDecisionButtons(false);
    container.append(actions);
}
async function loadRequests(kind) {
    const list = $(kind + 'List'); list.textContent = 'جارٍ تحميل الطلبات…';
    $(kind + 'Previous').disabled = true; $(kind + 'Next').disabled = true;
    try {
        const requests = await api(`/api/v1/edit-requests/${kind}?page=${pages[kind]}&size=${pageSize}`);
        if (!current) return;
        list.replaceChildren();
        if (!requests.length) { const empty = node('p', pages[kind] === 0 ? (kind === 'mine' ? 'لم ترسل أي طلب بعد.' : 'لا توجد طلبات بانتظار المراجعة.') : 'لا توجد طلبات في هذه الصفحة.'); empty.className = 'empty'; list.append(empty); }
        for (const request of requests) {
            const item = requestSummary(request); const content = node('div'); const button = node('button', 'عرض التفاصيل والمقارنة');
            button.type = 'button'; button.className = 'outline'; button.style.marginTop = '8px';
            button.addEventListener('click', () => busy(button, () => displayDetail(request.id, content, kind === 'pending')));
            item.append(button, content); list.append(item);
        }
        $(kind + 'Page').textContent = 'صفحة ' + (pages[kind] + 1);
        $(kind + 'Previous').disabled = pages[kind] === 0; $(kind + 'Next').disabled = requests.length < pageSize;
    } catch (error) { list.textContent = 'تعذر تحميل الطلبات.'; msg(error.message, 'error'); }
}
for (const kind of ['mine','pending']) {
    $('reload' + (kind === 'mine' ? 'Mine' : 'Pending')).addEventListener('click', () => { pages[kind] = 0; loadRequests(kind); });
    $(kind + 'Previous').addEventListener('click', () => { if (pages[kind] > 0) { pages[kind]--; loadRequests(kind); } });
    $(kind + 'Next').addEventListener('click', () => { pages[kind]++; loadRequests(kind); });
}
$('roleForm').addEventListener('submit', event => {
    event.preventDefault(); busy(event.submitter, async () => {
        const data = values(event.target);
        if (!await Qaryati.confirmAction(`ستتغير صلاحية المستخدم رقم ${Number(data.userId)} إلى ${roles[data.role]}، وستُلغى جلساته الحالية. هل تريد المتابعة؟`, 'نعم، غيّر الصلاحية')) { msg('لم تتغير الصلاحية.'); return; }
        const user = await api(`/api/v1/admin/users/${Number(data.userId)}/role`, 'PATCH', {role:data.role});
        msg(`تم تغيير صلاحية ${user.displayName} إلى ${roles[user.role]} وحفظ العملية. على المستخدم تسجيل الدخول مجددًا.`, 'success');
        await loadUsers();
    });
});
async function loadUsers() {
    const list = $('userList'); list.textContent = 'جارٍ تحميل المستخدمين…';
    try {
        const page = await api(`/api/v1/admin/users?page=${pages.users}&size=${pageSize}`);
        if (!current) return;
        list.replaceChildren();
        for (const user of page.content) list.append(node('p', `#${user.id} — ${user.displayName} — ${user.email} — ${roles[user.role]}`));
        if (!page.content.length) list.textContent = 'لا يوجد مستخدمون في هذه الصفحة.';
        $('usersPage').textContent = 'صفحة ' + (pages.users + 1);
        $('usersPrevious').disabled = page.first; $('usersNext').disabled = page.last;
    } catch (error) { list.textContent = 'تعذر تحميل المستخدمين.'; msg(error.message, 'error'); }
}
$('reloadUsers').addEventListener('click', () => { pages.users = 0; loadUsers(); });
$('usersPrevious').addEventListener('click', () => { if (pages.users > 0) { pages.users--; loadUsers(); } });
$('usersNext').addEventListener('click', () => { pages.users++; loadUsers(); });
showSections(); changeType();
restoreSession();
