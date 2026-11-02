'use strict';
let accessToken = null; // In memory only; refreshing the page requires another login.
let current = null;
let loadedVillageId = null;
let loadedRevision = null;
const pages = {mine: 0, pending: 0, users: 0};
const pageSize = 10;
const $ = id => document.getElementById(id);
const msg = text => { $('message').textContent = text; };
const roles = {VISITOR:'زائر',EDITOR:'محرر',VERIFIER:'مدقق',ADMIN:'مسؤول'};
const statuses = {PENDING:'قيد المراجعة',APPROVED:'مقبول',REJECTED:'مرفوض'};
const types = {CREATE:'إضافة',UPDATE:'تعديل'};
const fields = {nameAr:'الاسم العربي',nameEn:'الاسم الإنجليزي',governorate:'المحافظة',latitude:'خط العرض',longitude:'خط الطول',locationDescription:'وصف الموقع',nameOrigin:'أصل التسمية'};
const node = (tag, text) => { const item = document.createElement(tag); item.textContent = text ?? ''; return item; };
const values = form => Object.fromEntries(new FormData(form).entries());
const date = value => value ? new Date(value).toLocaleString('ar') : '';

for (const form of document.forms) {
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
    accessToken = null; current = null;
    $('editForm').reset(); $('roleForm').reset(); changeType();
    for (const key of Object.keys(pages)) pages[key] = 0;
    for (const id of ['mineList','pendingList','userList']) $(id).replaceChildren();
    showSections();
}
async function api(path, method = 'GET', body = null) {
    const requestToken = accessToken;
    const headers = {Accept:'application/json'};
    if (body !== null) headers['Content-Type'] = 'application/json';
    if (accessToken) headers.Authorization = 'Bearer ' + accessToken;
    const response = await fetch(path, {method, headers, cache:'no-store', body:body === null ? undefined : JSON.stringify(body)});
    const data = response.status === 204 ? {} : await response.json();
    if (requestToken && requestToken !== accessToken) throw Error('تغيرت الجلسة. أعد تنفيذ الإجراء بعد تسجيل الدخول.');
    if (!response.ok) {
        if (response.status === 401 && accessToken) { resetSession(); throw Error('انتهت الجلسة أو تغيرت صلاحياتك. سجل الدخول مجددًا.'); }
        if (response.status === 403) throw Error('لا تملك صلاحية تنفيذ هذا الإجراء.');
        const errors = {'Rejection requires a reason':'يجب كتابة سبب الرفض.','Request already reviewed':'تمت مراجعة هذا الطلب سابقًا.',
            'Village changed after the request was submitted':'تغيرت بيانات القرية بعد إرسال الطلب. ارفض الطلب مع توضيح السبب واطلب اقتراحًا محدثًا.',
            'Village changed before the proposal was submitted':'تغيرت بيانات القرية أثناء التحرير. حمّل البيانات الحالية ثم أعد التعديل.',
            'Invalid email or password':'البريد الإلكتروني أو كلمة المرور غير صحيحة.','Email already registered':'هذا البريد مسجل مسبقًا.',
            'Cannot remove your own admin role':'لا يمكنك إزالة صلاحية المسؤول عن حسابك.',
            'Password must have at least 12 characters and at most 72 UTF-8 bytes':'كلمة المرور يجب أن تحتوي على 12 حرفًا على الأقل وألا تتجاوز 72 بايت.'};
        throw Error(errors[data.message] || (response.status === 400 ? 'تحقق من الحقول المطلوبة وحدود القيم المدخلة.' : response.status === 404 ? 'السجل غير موجود.' : 'تعذر تنفيذ الطلب. حاول مجددًا.'));
    }
    return data;
}
async function busy(button, operation) {
    button.disabled = true;
    try { await operation(); } catch (error) { msg(error.message); } finally { button.disabled = false; }
}
function showSections() {
    const role = current?.role;
    Qaryati.setUser(current);
    $('currentUser').textContent = current ? `${current.displayName} — ${roles[role]} — رقم الحساب: ${current.id}` : 'غير مسجل الدخول';
    $('roleDescription').textContent = ({VISITOR:'يمكنك تصفح القرى. تحتاج إلى صلاحية محرر لإرسال المساهمات.',EDITOR:'يمكنك إرسال مقترحات ومتابعة نتائج مراجعتها.',VERIFIER:'يمكنك مقارنة المقترحات بالمعلومات المنشورة واتخاذ قرار موثق.',ADMIN:'يمكنك إدارة الصلاحيات ومراجعة المساهمات، مع منع مراجعة طلباتك الشخصية.'})[role] || '';
    $('registerForm').hidden = !!current; $('loginForm').hidden = !!current; $('logout').hidden = !current;
    $('editorSection').hidden = !['EDITOR','ADMIN'].includes(role);
    $('mineSection').hidden = !current;
    $('reviewSection').hidden = !['VERIFIER','ADMIN'].includes(role);
    $('adminSection').hidden = role !== 'ADMIN';
    const target = document.getElementById(location.hash.slice(1));
    if (target?.hidden) {
        $('roleDescription').textContent += ' سجل الدخول بحساب يملك الصلاحية المناسبة للوصول إلى القسم المطلوب.';
    } else if (target) target.scrollIntoView();
}
$('registerForm').addEventListener('submit', event => {
    event.preventDefault(); busy(event.submitter, async () => {
        await api('/api/v1/auth/register', 'POST', values(event.target));
        event.target.reset(); msg('تم إنشاء حساب زائر. سجل الدخول الآن.');
    });
});
$('loginForm').addEventListener('submit', event => {
    event.preventDefault(); busy(event.submitter, async () => {
        const result = await api('/api/v1/auth/login', 'POST', values(event.target));
        accessToken = result.accessToken; current = result.user;
        event.target.reset(); showSections(); msg('تم تسجيل الدخول بنجاح.');
        await loadRequests('mine');
        if (['VERIFIER','ADMIN'].includes(current?.role)) await loadRequests('pending');
    });
});
$('logout').addEventListener('click', event => busy(event.target, async () => {
    try {
        if (accessToken) await api('/api/v1/auth/logout', 'POST');
    } catch {
        resetSession(); msg('تم مسح الجلسة من هذه الصفحة. تعذر الاتصال بالخادم لإلغائها؛ ستنتهي صلاحيتها تلقائيًا.'); return;
    }
    resetSession(); msg('تم تسجيل الخروج.');
}));
const edit = $('editForm');
function changeType() {
    loadedVillageId = null; loadedRevision = null;
    const update = edit.elements.changeType.value === 'UPDATE';
    edit.elements.villageId.disabled = !update; edit.elements.villageId.required = update;
    $('loadVillage').hidden = !update;
}
edit.elements.changeType.addEventListener('change', changeType);
edit.elements.villageId.addEventListener('input', () => { loadedVillageId = null; loadedRevision = null; });
$('loadVillage').addEventListener('click', event => busy(event.target, async () => {
    const id = Number(edit.elements.villageId.value);
    if (!Number.isSafeInteger(id) || id < 1) throw Error('أدخل رقم قرية صالحًا.');
    const profile = await api(`/api/v1/villages/${id}/profile`);
    for (const field of Object.keys(fields)) edit.elements[field].value = profile[field] ?? '';
    loadedVillageId = id; loadedRevision = profile.revision;
    msg('تم تحميل البيانات الحالية. عدل الحقول ثم أرسل الطلب.');
}));
edit.addEventListener('submit', event => {
    event.preventDefault(); busy(event.submitter, async () => {
        const data = values(edit); const update = data.changeType === 'UPDATE';
        if (update && loadedVillageId !== Number(data.villageId)) throw Error('حمّل بيانات القرية الحالية قبل إرسال التعديل.');
        const draft = Object.fromEntries(Object.keys(fields).map(key => [key, data[key]?.trim() || null]));
        for (const key of ['latitude','longitude']) draft[key] = draft[key] === null ? null : Number(draft[key]);
        const result = await api('/api/v1/edit-requests', 'POST', {changeType:data.changeType,villageId:update ? Number(data.villageId) : null,draft,baseHash:update ? loadedRevision : null});
        edit.reset(); changeType(); pages.mine = 0; await loadRequests('mine');
        msg(`تم إرسال الطلب رقم ${result.id} للمراجعة. لن ينشر قبل الموافقة.`);
    });
});
function requestSummary(request) {
    const item = node('article'); item.className = 'item';
    item.append(node('h3', `#${request.id} — ${types[request.changeType] || request.changeType} — ${request.proposedName}`),
        node('p', `${statuses[request.status] || request.status} — المرسل: ${request.editorName} — ${date(request.createdAt)}`));
    if (request.reviewedAt) item.append(node('p', `المراجع: ${request.reviewerName} — ${date(request.reviewedAt)}`), node('p', request.reviewComment));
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
        row.append(th, node('td', detail.current?.[key] ?? 'غير متوفر'), node('td', detail.proposed[key] ?? 'غير متوفر')); body.append(row);
    }
    table.append(body); const wrapper = node('div'); wrapper.className = 'table-scroll'; wrapper.append(table); container.append(wrapper);
    if (detail.conflict) container.append(node('p', 'تغيرت البيانات المنشورة منذ إرسال الطلب. الموافقة ممنوعة؛ يمكنك رفضه مع بيان السبب.'));
    if (!reviewable || request.status !== 'PENDING') return;
    if (request.editorId === current?.id) { container.append(node('p', 'لا يمكنك مراجعة طلبك الشخصي.')); return; }
    const label = node('label', 'ملاحظة المراجعة (سبب الرفض إلزامي)'); const comment = node('textarea');
    comment.id = 'review-comment-' + id; comment.maxLength = 2000; label.htmlFor = comment.id;
    container.append(label, comment);
    for (const decision of ['APPROVED','REJECTED']) {
        const button = node('button', decision === 'APPROVED' ? 'موافقة ونشر' : 'رفض مع السبب');
        if (decision === 'REJECTED') button.className = 'danger';
        button.disabled = detail.conflict && decision === 'APPROVED';
        button.addEventListener('click', () => busy(button, async () => {
            if (decision === 'REJECTED' && !comment.value.trim()) throw Error('اكتب سبب الرفض أولًا.');
            await api(`/api/v1/edit-requests/${id}/review`, 'POST', {decision,comment:comment.value.trim()});
            await loadRequests('pending'); msg('تم تسجيل القرار وحفظ بيانات المراجع.');
        }));
        container.append(button, document.createTextNode(' '));
    }
}
async function loadRequests(kind) {
    const list = $(kind + 'List'); list.textContent = 'جارٍ تحميل الطلبات…';
    $(kind + 'Previous').disabled = true; $(kind + 'Next').disabled = true;
    try {
        const requests = await api(`/api/v1/edit-requests/${kind}?page=${pages[kind]}&size=${pageSize}`);
        if (!current) return;
        list.replaceChildren();
        if (!requests.length) list.append(node('p', 'لا توجد طلبات في هذه الصفحة.'));
        for (const request of requests) {
            const item = requestSummary(request); const content = node('div'); const button = node('button', 'عرض التفاصيل والمقارنة');
            button.addEventListener('click', () => busy(button, () => displayDetail(request.id, content, kind === 'pending')));
            item.append(button, content); list.append(item);
        }
        $(kind + 'Page').textContent = 'صفحة ' + (pages[kind] + 1);
        $(kind + 'Previous').disabled = pages[kind] === 0; $(kind + 'Next').disabled = requests.length < pageSize;
    } catch (error) { list.textContent = 'تعذر تحميل الطلبات.'; msg(error.message); }
}
for (const kind of ['mine','pending']) {
    $('reload' + (kind === 'mine' ? 'Mine' : 'Pending')).addEventListener('click', () => { pages[kind] = 0; loadRequests(kind); });
    $(kind + 'Previous').addEventListener('click', () => { if (pages[kind] > 0) { pages[kind]--; loadRequests(kind); } });
    $(kind + 'Next').addEventListener('click', () => { pages[kind]++; loadRequests(kind); });
}
$('roleForm').addEventListener('submit', event => {
    event.preventDefault(); busy(event.submitter, async () => {
        const data = values(event.target);
        const user = await api(`/api/v1/admin/users/${Number(data.userId)}/role`, 'PATCH', {role:data.role});
        msg(`تم تغيير صلاحية ${user.displayName} إلى ${roles[user.role]} وحفظ العملية. على المستخدم تسجيل الدخول مجددًا.`);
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
    } catch (error) { list.textContent = 'تعذر تحميل المستخدمين.'; msg(error.message); }
}
$('reloadUsers').addEventListener('click', () => { pages.users = 0; loadUsers(); });
$('usersPrevious').addEventListener('click', () => { if (pages.users > 0) { pages.users--; loadUsers(); } });
$('usersNext').addEventListener('click', () => { pages.users++; loadUsers(); });
showSections(); changeType();
