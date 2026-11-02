'use strict';
// The login is an HttpOnly cookie, so this page never holds a token. `current` is what the server last confirmed.
let current = null;
let loadedVillageId = null;
let loadedRevision = null;
const pages = {mine: 0, pending: 0, users: 0};
const pageSize = 10;
const $ = id => document.getElementById(id);
const msg = (text, kind = '') => { $('message').textContent = text; $('message').className = 'sticky-message' + (kind ? ' is-' + kind : ''); };
const roles = {VISITOR:'زائر',EDITOR:'محرر',VERIFIER:'مدقق',ADMIN:'مسؤول'};
const statuses = {PENDING:'قيد المراجعة',APPROVED:'مقبول',REJECTED:'مرفوض'};
const types = {CREATE:'إضافة',UPDATE:'تعديل'};
const fields = {nameAr:'الاسم العربي',nameEn:'الاسم الإنجليزي',governorate:'المحافظة',latitude:'خط العرض',longitude:'خط الطول',locationDescription:'وصف الموقع',nameOrigin:'أصل التسمية'};
const node = (tag, text) => { const item = document.createElement(tag); item.textContent = text ?? ''; return item; };
const values = form => Object.fromEntries(new FormData(form).entries());
const date = value => value ? new Date(value).toLocaleString('ar') : '';
const REVIEWERS = ['VERIFIER','ADMIN'];
const EDITORS = ['EDITOR','ADMIN'];
const requestedVillage = /^[1-9]\d*$/.test(new URLSearchParams(location.search).get('village') ?? '') ? new URLSearchParams(location.search).get('village') : null;

for (const form of document.forms) {
    Qaryati.arabicValidation(form);
    for (const label of form.querySelectorAll('label')) {
        const input = label.nextElementSibling;
        if (input?.matches('input,select,textarea')) {
            input.id ||= form.id + '-' + input.name; label.htmlFor = input.id;
        }
    }
    form.addEventListener('submit', () => { msg('جارٍ تنفيذ الطلب…'); });
}
for (const input of document.querySelectorAll('input[type=email]')) { input.maxLength = 254; input.autocomplete = 'email'; }
for (const input of document.querySelectorAll('input[type=password]')) { input.maxLength = 72; input.autocomplete = input.form.id === 'registerForm' ? 'new-password' : 'current-password'; }
for (const input of document.querySelectorAll('textarea')) input.maxLength = 10000;
for (const option of $('roleForm').elements.role.options) option.textContent = roles[option.value];

function resetSession() {
    current = null;
    Qaryati.auth.set(null);
    clearAccountData();
    showSections();
}
function clearAccountData() {
    $('editForm').reset(); $('roleForm').reset(); changeType();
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
            'Invalid email or password':'البريد الإلكتروني أو كلمة المرور غير صحيحة.','Email already registered':'هذا البريد مسجل مسبقًا.',
            'Cannot remove your own admin role':'لا يمكنك إزالة صلاحية المسؤول عن حسابك.',
            'Password must have at least 12 characters and at most 72 UTF-8 bytes':'كلمة المرور يجب أن تحتوي على 12 حرفًا على الأقل وألا تتجاوز 72 بايت.'};
        throw Error(errors[data.message] || (response.status === 400 ? 'تحقق من الحقول المطلوبة وحدود القيم المدخلة.' : response.status === 404 ? 'السجل غير موجود.' : 'تعذر تنفيذ الطلب. حاول مجددًا.'));
    }
    return data;
}
async function busy(button, operation) {
    button.disabled = true;
    try { await operation(); } catch (error) { msg(error.message, 'error'); } finally { button.disabled = false; }
}
/** Explains a navigation link whose section this account cannot see. The backend enforces it either way. */
function revealRequestedSection() {
    const notice = $('accessNotice');
    const id = location.hash.slice(1);
    const needs = {editorSection:{roles:EDITORS, login:'سجل الدخول بحساب محرر أو مسؤول لاقتراح تعديل.', denied:'اقتراح التعديلات متاح للمحرر والمسؤول. اطلب من مسؤول المنصة منحك صلاحية محرر.'},
        reviewSection:{roles:REVIEWERS, login:'سجل الدخول بحساب مدقق أو مسؤول لمراجعة الطلبات.', denied:'مراجعة الطلبات متاحة للمدقق والمسؤول فقط.'},
        adminSection:{roles:['ADMIN'], login:'سجل الدخول بحساب مسؤول لإدارة الصلاحيات.', denied:'إدارة الصلاحيات متاحة للمسؤول فقط.'}}[id];
    const allowed = !needs || needs.roles.includes(current?.role);
    notice.hidden = allowed;
    if (!allowed) notice.textContent = current ? needs.denied : needs.login;
    const target = allowed ? document.getElementById(id) : $('accountSection');
    if (target && !target.hidden && (id || location.hash)) { target.scrollIntoView({block:'start'}); target.focus({preventScroll:true}); }
}
addEventListener('hashchange', revealRequestedSection);
async function loadVillageChoices() {
    const select = edit.elements.villageId;
    const villages = await api('/api/v1/villages');
    const chosen = select.value;
    select.replaceChildren(select.options[0]);
    villages.sort((a, b) => a.nameAr.localeCompare(b.nameAr, 'ar'));
    for (const village of villages) {
        const option = node('option', village.nameEn ? `${village.nameAr} — ${village.nameEn}` : village.nameAr);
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
    for (const field of Object.keys(fields)) edit.elements[field].value = profile[field] ?? '';
    const historical=profile.governorate==null && ['HISTORICAL','DEPOPULATED','DESTROYED'].includes(profile.historicalStatus);
    edit.elements.governorate.required=!historical;
    edit.elements.governorate.placeholder=historical?'لا تُنسب لهذا التجمع محافظة حالية؛ يُعرض قضاؤه التاريخي في الملف.':'';
    loadedVillageId = id; loadedRevision = profile.revision;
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
function showSections() {
    const role = current?.role;
    $('currentUser').textContent = current ? `${current.displayName} — ${roles[role]} — رقم الحساب: ${current.id}` : '';
    $('roleDescription').textContent = ({VISITOR:'يمكنك تصفح التجمعات. تحتاج إلى صلاحية محرر لإرسال المساهمات.',EDITOR:'يمكنك إرسال مقترحات ومتابعة نتائج مراجعتها.',VERIFIER:'يمكنك مقارنة المقترحات بالمعلومات المنشورة واتخاذ قرار موثق.',ADMIN:'يمكنك إدارة الصلاحيات ومراجعة المساهمات، مع منع مراجعة طلباتك الشخصية.'})[role] || '';
    // The cached account avoids a flash of the login forms while the server is being asked.
    const loggedIn = Boolean(current || Qaryati.auth.cached());
    $('registerForm').hidden = loggedIn; $('loginForm').hidden = loggedIn;
    $('accountSummary').hidden = !current;
    $('editorSection').hidden = !EDITORS.includes(role);
    $('mineSection').hidden = !current;
    $('reviewSection').hidden = !REVIEWERS.includes(role);
    $('adminSection').hidden = role !== 'ADMIN';
    const tabs = [['accountSection','حسابي'],['editorSection','اقتراح تعديل'],['mineSection','طلباتي'],['reviewSection','مراجعة الطلبات'],['adminSection','الصلاحيات']].filter(([id]) => !$(id).hidden);
    $('accountTabs').hidden = !current;
    $('accountTabs').replaceChildren(...tabs.map(([id, label]) => { const row = node('li'); const link = node('a', label); link.href = '#' + id; row.append(link); return row; }));
    revealRequestedSection();
}
$('registerForm').addEventListener('submit', event => {
    event.preventDefault(); busy(event.submitter, async () => {
        await api('/api/v1/auth/register', 'POST', values(event.target));
        event.target.reset(); msg('تم إنشاء حساب زائر. سجل الدخول الآن.', 'success');
    });
});
$('loginForm').addEventListener('submit', event => {
    event.preventDefault(); busy(event.submitter, async () => {
        const result = await api('/api/v1/auth/login', 'POST', values(event.target));
        current = result.user;
        Qaryati.auth.set(current);
        event.target.reset(); msg('تم تسجيل الدخول بنجاح.', 'success');
        await enterSession();
    });
});
async function enterSession() {
    showSections();
    await loadRequests('mine');
    if (REVIEWERS.includes(current?.role)) await loadRequests('pending');
    if (EDITORS.includes(current?.role)) { await loadVillageChoices(); await openRequestedVillage(); }
}
/** Follows the server's view of the session, including a logout from the header or another tab. */
async function syncSession(user) {
    if (!user && current) {
        current = null; clearAccountData(); showSections();
        msg('تم تسجيل الخروج.');
    } else if (user && (user.id !== current?.id || user.role !== current?.role)) {
        current = user;
        msg('أنت مسجل الدخول.', 'success');
        try { await enterSession(); } catch (error) { msg(error.message, 'error'); }
    } else if (!user) {
        showSections();
    }
}
document.addEventListener('qaryati:auth', event => syncSession(event.detail.user));
async function restoreSession() {
    const {known, user} = await Qaryati.auth.ready;
    if (!known) { showSections(); msg('تعذر الاتصال بالخادم للتحقق من جلستك. أعد تحميل الصفحة للمحاولة مجددًا.', 'error'); return; }
    await syncSession(user);
    if (!user) msg('سجّل الدخول أو أنشئ حسابًا للبدء.');
}
// The cookie can only be removed by the server, so a failed request must not claim a logout.
$('logout').addEventListener('click', event => busy(event.target, () => Qaryati.auth.logout()));
const edit = $('editForm');
function changeType() {
    loadedVillageId = null; loadedRevision = null;
    edit.elements.governorate.required=true; edit.elements.governorate.placeholder='';
    const update = edit.elements.changeType.value === 'UPDATE';
    edit.elements.villageId.disabled = !update; edit.elements.villageId.required = update;
    $('loadVillage').hidden = !update;
}
edit.elements.changeType.addEventListener('change', () => {
    changeType();
    // Picks up villages published since the list was last fetched.
    if (edit.elements.changeType.value === 'UPDATE') loadVillageChoices().catch(error => msg(error.message, 'error'));
});
edit.elements.villageId.addEventListener('change', () => {
    loadedVillageId = null; loadedRevision = null;
    if (edit.elements.villageId.value) busy($('loadVillage'), loadSelectedVillage);
});
$('loadVillage').addEventListener('click', event => busy(event.target, loadSelectedVillage));
edit.addEventListener('submit', event => {
    event.preventDefault(); busy(event.submitter, async () => {
        const data = values(edit); const update = data.changeType === 'UPDATE';
        if (update && loadedVillageId !== Number(data.villageId)) throw Error('اختر التجمع وانتظر تحميل بياناتها الحالية قبل إرسال التعديل.');
        const draft = Object.fromEntries(Object.keys(fields).map(key => [key, data[key]?.trim() || null]));
        if ((draft.latitude === null) !== (draft.longitude === null)) throw Error('أدخل خطي العرض والطول معًا، أو اترك الاثنين فارغين.');
        for (const key of ['latitude','longitude']) draft[key] = draft[key] === null ? null : Number(draft[key]);
        const result = await api('/api/v1/edit-requests', 'POST', {changeType:data.changeType,villageId:update ? Number(data.villageId) : null,draft,baseHash:update ? loadedRevision : null});
        edit.reset(); changeType(); pages.mine = 0; await loadRequests('mine');
        msg(`تم إرسال الطلب رقم ${result.id} للمراجعة. لن ينشر قبل الموافقة، ويمكنك متابعة حالته في «طلباتي».`, 'success');
    });
});
function requestSummary(request) {
    const item = node('article'); item.className = 'item';
    const badge = node('span', statuses[request.status] || request.status); badge.className = 'badge status-' + request.status;
    item.append(node('h3', `#${request.id} — ${types[request.changeType] || request.changeType} — ${request.proposedName}`), badge,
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
    for (const [key, label] of Object.entries(fields)) {
        const row = node('tr'); const th = node('th', label); th.scope = 'row';
        const proposed = node('td', detail.proposed[key] ?? 'غير متوفر');
        // Only an UPDATE has published values to differ from.
        if (detail.current && String(detail.current[key] ?? '') !== String(detail.proposed[key] ?? '')) {
            row.className = 'changed'; const tag = node('span', 'تغيّر في هذا الطلب'); tag.className = 'changed-tag'; proposed.append(tag);
        }
        row.append(th, node('td', detail.current ? detail.current[key] ?? 'غير متوفر' : 'تجمع جديدة'), proposed); body.append(row);
    }
    table.append(body); const wrapper = node('div'); wrapper.className = 'table-scroll'; wrapper.append(table); container.append(wrapper);
    if (detail.conflict) { const warning = node('p', 'تغيرت البيانات المنشورة منذ إرسال الطلب. الموافقة ممنوعة؛ يمكنك رفضه مع بيان السبب.'); warning.className = 'notice'; container.append(warning); }
    if (!reviewable || request.status !== 'PENDING') return;
    if (request.editorId === current?.id) { container.append(node('p', 'لا يمكنك مراجعة طلبك الشخصي.')); return; }
    const label = node('label', 'ملاحظة المراجعة (سبب الرفض إلزامي)'); const comment = node('textarea');
    comment.id = 'review-comment-' + id; comment.maxLength = 2000; label.htmlFor = comment.id;
    container.append(label, comment);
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
                if (!approving && !comment.value.trim()) throw Error('اكتب سبب الرفض أولًا.');
                const confirmed = await Qaryati.confirmAction(approving
                    ? `ستُنشر بيانات الطلب #${id} (${request.proposedName}) للجميع مباشرة. هل تريد المتابعة؟`
                    : `سيُرفض الطلب #${id} (${request.proposedName}) ولن يمكن التراجع عن القرار. هل تريد المتابعة؟`,
                    approving ? 'نعم، انشر' : 'نعم، ارفض', {danger:!approving});
                if (!confirmed) return;
                await api(`/api/v1/edit-requests/${id}/review`, 'POST', {decision,comment:comment.value.trim()});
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
