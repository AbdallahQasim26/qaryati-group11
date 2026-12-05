'use strict';
// The login is an HttpOnly cookie, so this page never holds a token. `current` is what the server last confirmed.
let current = null;
const pages = {mine: 0, pending: 0, users: 0};
const pageSize = 10;
const $ = id => document.getElementById(id);
const msg = (text, kind = '') => { $('message').hidden = !text; $('message').textContent = text; $('message').className = 'sticky-message' + (kind ? ' is-' + kind : ''); };
const roles = {VISITOR:'زائر',EDITOR:'محرر',VERIFIER:'مدقق',ADMIN:'مسؤول'};
const statuses = {PENDING:'قيد المراجعة',APPROVED:'معتمد',REJECTED:'مرفوض'};
const types = {CREATE:'إضافة',UPDATE:'تعديل',ADD_FACT:'إضافة معلومة',CORRECT_FACT:'تصحيح معلومة'};
const categories = {VILLAGE:'بيانات التجمع',POPULATION:'السكان',HISTORY:'حدث تاريخي',LANDMARK:'معلم',ALTERNATIVE_NAME:'اسم بديل',AGRICULTURE:'الزراعة والأنشطة',FACILITY:'المرافق والخدمات'};
const fields = {nameAr:'الاسم العربي',nameEn:'الاسم الإنجليزي',governorate:'المحافظة',latitude:'خط العرض',longitude:'خط الطول',locationDescription:'وصف الموقع',nameOrigin:'أصل التسمية',localityType:'نوع التجمع',historicalStatus:'الحالة التاريخية',historicalDistrict:'القضاء التاريخي'};
const node = (tag, text) => { const item = document.createElement(tag); item.textContent = text ?? ''; return item; };
const values = form => Object.fromEntries(new FormData(form).entries());
const date = value => QaryatiI18n.date(value, {dateStyle: 'medium', timeStyle: 'short'});
const REVIEWERS = ['VERIFIER','ADMIN'];
const EDITORS = ['VISITOR','EDITOR','VERIFIER','ADMIN'];
const {definitions,evidenceFields} = QaryatiContributions;
const requestedVillage = /^[1-9]\d*$/.test(new URLSearchParams(location.search).get('village') ?? '') ? new URLSearchParams(location.search).get('village') : null;
const initialQuery = new URLSearchParams(location.search);
const requestedCategory = initialQuery.get('category') ?? (initialQuery.has('communityContent') ? 'HISTORY' : null);
const sectionRoles = {'edit-request':EDITORS,'review-queue':REVIEWERS,permissions:['ADMIN']};
const sectionTabs = new QaryatiSectionTabs($('main'), {
    defaultTab:'account',
    isAvailable(key) {
        if (key === 'account') return true;
        const {known,user} = Qaryati.auth.snapshot();
        return known && !!user && (key === 'my-requests' || sectionRoles[key]?.includes(user.role));
    },
    onUnavailable: revealRequestedSection
});

const wizard = QaryatiContributionWizard({api, onSubmitted() { pages.mine = 0; void loadRequests('mine'); }});

for (const form of document.forms) {
    if (['loginForm', 'registerForm', 'editForm'].includes(form.id)) continue;
    Qaryati.arabicValidation(form);
    for (const label of form.querySelectorAll('label')) {
        const input = label.nextElementSibling;
        if (input?.matches('input,select,textarea')) {
            input.id ||= form.id + '-' + input.name; label.htmlFor = input.id;
        }
    }
    form.addEventListener('submit', () => { msg('جارٍ تنفيذ الطلب…'); });
}
for (const option of $('roleForm').elements.role.options) option.textContent = roles[option.value];

function resetSession() {
    current = null;
    Qaryati.auth.set(null, {reason: 'expired'});
    clearAccountData();
    showSections(false);
}
function clearAccountData() {
    wizard.reset(); $('roleForm').reset();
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
        throw Error('تعذر الاتصال بالخادم. حاول مجددًا.');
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
            'Village no longer exists':'هذا التجمع لم يعد متاحًا.','Village not found':'لم يُعثر على التجمع.','Request not found':'الطلب غير موجود.',
            'Village changed after the request was submitted':'تغيّر السجل. ارفض الطلب مع ذكر السبب واطلب نسخة محدّثة.',
            'Village changed before the proposal was submitted':'تغيّر السجل أثناء التعديل. أعد تحميله وحاول مجددًا.',
            'Cannot remove your own admin role':'لا يمكنك إزالة صلاحية المسؤول عن حسابك.',
            'An identical contribution is already pending':'هناك مساهمة مطابقة قيد المراجعة بالفعل.',
            'Proposal does not change the village':'لم تغيّر المساهمة أيًّا من البيانات المنشورة.',
            'Correction does not change the published fact':'لم يتغير السجل المنشور.',
            'An identical village is already published; use its villageId':'التجمع موجود بالفعل. افتح ملفه لاقتراح تعديل.'};

        throw Error(errors[data.message] || (response.status === 400 ? 'تحقق من الحقول المطلوبة وحدود القيم المدخلة.' : response.status === 404 ? 'السجل غير موجود.' : response.status === 409 ? 'يتعارض اقتراحك مع سجل أو طلب سابق. راجعه قبل الإرسال.' : 'تعذر تنفيذ الطلب. حاول مجددًا.'));
    }
    return data;
}
async function busy(button, operation) {
    button.disabled = true;
    try { await operation(); } catch (error) { msg(error.message, 'error'); } finally { button.disabled = false; }
}
/** Explains a navigation link whose section this account cannot see. The backend enforces it either way. */
function revealRequestedSection(key) {
    const notice = $('accessNotice');
    const needs = {'edit-request':{login:'سجل الدخول لإرسال مساهمة موثقة للمراجعة.',denied:'سجل الدخول لإرسال مساهمة موثقة.'},
        'my-requests':{login:'سجل الدخول لمتابعة طلباتك وقرارات المراجعة.'},
        'review-queue':{login:'سجل الدخول بحساب يسمح بالمراجعة.',denied:'مراجعة الطلبات متاحة للمراجعين والمسؤولين.'},
        permissions:{login:'سجل الدخول بحساب مسؤول لإدارة الصلاحيات.',denied:'إدارة الصلاحيات متاحة للمسؤول فقط.'}}[key];
    notice.hidden = !needs;
    if (needs) notice.textContent = Qaryati.auth.snapshot().user ? needs.denied : needs.login;
}
const accountMain = $('main');
let accountNavigationKey;
function renderAccountNavigation() {
    const user = Qaryati.auth.snapshot().user;
    const tab = accountMain.dataset.activeTab;
    const key = [user?.id, user?.role, tab].join('|');
    if (key === accountNavigationKey) return;
    accountNavigationKey = key;
    accountMain.classList.toggle('account-space', Boolean(user));
    QaryatiAccount.mount($('accountSidebar'), tab, user, {contributionPage:true});
}
accountMain.addEventListener('qaryati:tabchange', renderAccountNavigation);
document.addEventListener('qaryati:auth-state', renderAccountNavigation);
function showSections(navigate = true) {
    sectionTabs.refresh({focus:navigate});
}
async function enterSession() {
    showSections();
    await loadRequests('mine');
    if (REVIEWERS.includes(current?.role)) await loadRequests('pending');
    if (EDITORS.includes(current?.role)) await wizard.preselect(requestedVillage, requestedCategory);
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
async function showIdentityCandidates(name, container) {
    const result = await api('/api/v1/villages/identity-candidates?' + new URLSearchParams({name}));
    container.replaceChildren(node('p', result.candidates.length
        ? 'راجع التجمعات المتشابهة ومصادرها قبل الموافقة.'
        : 'لا يوجد اسم مطابق. تحقّق من المصادر.'));
    for (const candidate of result.candidates) {
        const line = node('p');
        const link = QaryatiI18n.nameNode(node('a'), candidate);
        link.href = '/village.html?id=' + candidate.id;
        line.append(link, ' — ' + Qaryati.regionLabel(candidate), ' ',
            (candidate.externalIds || []).map(id => id.provider + ': ' + id.value).join('، '));
        container.append(line);
    }
    if (result.hasMore) container.append(node('p', 'توجد نتائج إضافية في دليل التجمعات.'));
}
function requestSummary(request) {
    const item = node('article'); item.className = 'item';
    const badge = node('span', statuses[request.status] || request.status); badge.className = 'badge status-' + request.status;
    item.append(node('h3', `#${request.id} — ${types[request.changeType] || request.changeType} — ${request.proposedName || categories[request.category]}`), badge,
        node('p', `المرسل: ${request.editorName} — ${date(request.createdAt)}`));
    if (request.villageId) { const line = node('p'); const link = node('a', 'الملف المنشور لهذا التجمع'); link.href = '/village.html?id=' + encodeURIComponent(request.villageId); line.append(link); item.append(line); }
    if (request.reviewedAt) item.append(node('p', `المراجع: ${request.reviewerName} — ${date(request.reviewedAt)}`));
    if (request.reviewComment) {
        const note = node('p', 'ملاحظة المراجعة: ');
        note.append(QaryatiI18n.authored(node('span', request.reviewComment)));
        item.append(note);
    }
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
        const proposed = node('td');
        proposed.append(QaryatiContributions.displayField(node('span'), key, proposedValues[key]));
        // Only an UPDATE has published values to differ from.
        if (currentValues && String(currentValues[currentKey] ?? '') !== String(proposedValues[key] ?? '')) {
            row.className = 'changed'; const tag = node('span', 'تغيّر في هذا الطلب'); tag.className = 'changed-tag'; proposed.append(tag);
        }
        const current = node('td');
        current.append(currentValues ? QaryatiContributions.displayField(node('span'), key, currentValues[currentKey]) : 'معلومة جديدة');
        row.append(th, current, proposed); body.append(row);
    }
    table.append(body); const wrapper = node('div'); wrapper.className = 'table-scroll'; wrapper.append(table); container.append(wrapper);
    if (detail.evidence) {
        const source = detail.evidence;
        const reference = node('p');
        reference.append(QaryatiI18n.authored(node('bdi', source.title)), ' — ',
            QaryatiI18n.authored(node('bdi', [source.publisher, source.publishedYear].filter(Boolean).join(' '))),
            ' — ', node('span', 'مصدر #' + source.sourceId));
        container.append(node('h4', 'الدليل المقدم'), reference, QaryatiI18n.authored(node('p', source.note)));
        const url = Qaryati.safeHttpUrl(source.url);
        if (url) {
            const link = node('a', 'قراءة المصدر');
            link.href = url; link.target = '_blank'; link.rel = 'noopener noreferrer'; container.append(link);
        }
    }
    if(request.changeType==='CREATE'){const candidates=node('div');container.append(candidates);await showIdentityCandidates(detail.proposed.nameAr,candidates);}
    if(detail.publication)container.append(node('p',`نُشر السجل #${detail.publication.record_id} في ${date(detail.publication.published_at)}.`));
    if (detail.conflict) { const warning = node('p', 'تغيّر السجل بعد إرسال الطلب. يمكنك رفضه فقط مع ذكر السبب.'); warning.className = 'notice'; container.append(warning); }
    if (!reviewable || request.status !== 'PENDING') return;
    if (request.editorId === current?.id) { container.append(node('p', 'لا يمكنك مراجعة طلبك الشخصي.')); return; }
    const label = node('label', 'سبب القرار (مطلوب)'); const comment = node('textarea');
    comment.id = 'review-comment-' + id; comment.maxLength = 2000; label.htmlFor = comment.id;
    container.append(label, comment);
    let reviewEvidence;
    if(!detail.evidence){const evidence=node('fieldset');evidence.append(node('legend','أضف مصدرًا قبل الموافقة'));container.append(evidence);reviewEvidence=evidenceFields(evidence,'review-'+id);}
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
                    ? `هل تريد نشر الطلب #${id} (${request.proposedName || categories[request.category]})؟`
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
        msg(`أصبح دور ${user.displayName} هو ${roles[user.role]}. سيحتاج إلى تسجيل الدخول مجددًا.`, 'success');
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
showSections();
restoreSession();
