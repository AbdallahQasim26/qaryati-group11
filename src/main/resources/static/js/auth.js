'use strict';

/** Account-page presentation; Qaryati.auth remains the single shared session owner. */
(() => {
    const auth = Qaryati.auth;
    const byId = id => document.getElementById(id);
    const experience = byId('authExperience');
    if (!experience) return;
    const forms = {login: byId('loginForm'), register: byId('registerForm')};
    const labels = {VISITOR: 'زائر', EDITOR: 'محرر', VERIFIER: 'مدقق', ADMIN: 'مسؤول'};
    const descriptions = {
        VISITOR: 'يمكنك إرسال معلومات موثقة ومتابعة مراجعتها. لا يمنحك الحساب صلاحية النشر أو مراجعة الطلبات.',
        EDITOR: 'يمكنك إرسال المقترحات ومتابعة قرارات مراجعتها. تبقى المساهمات قيد المراجعة حتى اعتمادها.',
        VERIFIER: 'يمكنك مقارنة المقترحات بالمعلومات المنشورة ومراجعة الأدلة واتخاذ قرار موثق.',
        ADMIN: 'يمكنك إدارة الصلاحيات وإرسال المساهمات ومراجعتها، مع منع مراجعة طلباتك الشخصية.'
    };
    const initialLabels = new WeakMap();
    let mode = requestedMode();
    let pendingAction = null;

    function snapshot() { return auth.snapshot(); }
    function requestedMode() {
        if (location.hash === '#registerForm') return 'register';
        if (location.hash === '#loginForm') return 'login';
        return new URLSearchParams(location.search).get('mode') === 'register' ? 'register' : 'login';
    }
    function text(id, value) { const element = byId(id); if (element) element.textContent = value; }
    function show(id, visible) { const element = byId(id); if (element) element.hidden = !visible; }
    function focus(element) { element?.focus(); }

    function feedback(message = '', kind = '', moveFocus = false) {
        const element = byId('authFeedback');
        element.textContent = message;
        element.hidden = !message;
        element.classList.toggle('is-error', kind === 'error');
        element.classList.toggle('is-success', kind === 'success');
        element.setAttribute('aria-live', kind === 'error' ? 'assertive' : 'polite');
        if (message && moveFocus) focus(element);
    }

    function fieldError(input, message = '') {
        const errorId = input.id + 'Error';
        const error = byId(errorId);
        if (message) QaryatiI18n.bind(input, () => input.setCustomValidity(QaryatiI18n.translate(message)));
        else { QaryatiI18n.unbind(input); input.setCustomValidity(''); }
        input.classList.toggle('has-error', Boolean(message));
        if (message) input.setAttribute('aria-invalid', 'true');
        else input.removeAttribute('aria-invalid');
        const described = (input.getAttribute('aria-describedby') || '').split(/\s+/)
            .filter(id => id && id !== errorId);
        if (message && error) described.push(errorId);
        if (described.length) input.setAttribute('aria-describedby', [...new Set(described)].join(' '));
        else input.removeAttribute('aria-describedby');
        if (error) { error.textContent = message; error.hidden = !message; }
    }

    function clearErrors(form) {
        for (const input of form.querySelectorAll('input')) fieldError(input);
    }
    function clearPasswords() {
        for (const input of [byId('loginPassword'), byId('registerPassword')]) {
            input.value = '';
            input.type = 'password';
            fieldError(input);
        }
        for (const button of experience.querySelectorAll('[data-password-toggle]')) {
            button.setAttribute('aria-pressed', 'false');
            button.setAttribute('aria-label', 'إظهار كلمة المرور');
            button.textContent = 'إظهار';
        }
    }

    function validate(form, action) {
        clearErrors(form);
        const email = form.elements.email;
        const password = form.elements.password;
        if (!email.value.trim()) fieldError(email, 'أدخل بريدك الإلكتروني.');
        else if (email.value.trim().length > 254 || email.validity.typeMismatch) {
            fieldError(email, 'أدخل بريدًا إلكترونيًا صحيحًا، مثل name@example.com.');
        }
        if (!password.value.trim()) fieldError(password, 'أدخل كلمة المرور.');
        else if (action === 'register' && password.value.length < 12) {
            // Java String.length and JavaScript String.length both count UTF-16 code units.
            fieldError(password, 'استخدم كلمة مرور من 12 حرفًا على الأقل.');
        } else if (new TextEncoder().encode(password.value).length > 72) {
            fieldError(password, 'كلمة المرور تتجاوز الحد المسموح: 72 بايت. الأحرف العربية والرموز قد تستخدم أكثر من بايت.');
        }
        if (action === 'register') {
            const name = form.elements.displayName;
            if (!name.value.trim()) fieldError(name, 'أدخل الاسم الذي تود ظهوره في حسابك.');
            else if (name.value.trim().length > 120) fieldError(name, 'يجب ألا يتجاوز الاسم 120 حرفًا.');
        }
        const invalid = form.querySelector('[aria-invalid="true"]');
        if (invalid) {
            feedback('تحقق من الحقول الموضحة أدناه ثم حاول مجددًا.', 'error');
            focus(invalid);
            return false;
        }
        return true;
    }

    function updateModeUrl(next) {
        const url = new URL(location.href);
        url.searchParams.set('mode', next);
        // Keep a requested contribution/review section and the village query intact.
        if (!url.hash || ['#loginForm', '#registerForm', '#accountSection', '#account'].includes(url.hash)) {
            url.hash = next === 'register' ? 'registerForm' : 'loginForm';
        }
        history.replaceState(history.state, '', url);
    }
    function setMode(next, {updateUrl = true, moveFocus = true, keepFeedback = false} = {}) {
        if (!['login', 'register'].includes(next) || snapshot().pending) return;
        if (mode !== next) {
            clearPasswords();
            clearErrors(forms.login);
            clearErrors(forms.register);
        }
        mode = next;
        if (updateUrl) updateModeUrl(next);
        if (!keepFeedback) feedback();
        render(snapshot());
        if (moveFocus && snapshot().status === 'anonymous') focus(byId('authHeading'));
    }

    function setButtonLabel(button, label) {
        if (!button) return;
        if (!initialLabels.has(button)) initialLabels.set(button, QaryatiI18n.sourceText(button));
        button.textContent = label || initialLabels.get(button);
    }
    function render(state) {
        const known = state.known;
        const signedIn = known && state.status === 'authenticated' && Boolean(state.user);
        const guest = known && state.status === 'anonymous';
        const pending = Boolean(state.pending);
        show('authLoading', !known);
        show('authGuest', guest);
        show('authAccount', signedIn);
        show('accountSummary', signedIn);
        // The editorial side panel belongs to signing in, not to the signed-in account card.
        document.body.classList.toggle('is-signed-in', signedIn);
        show('authRetry', !known && state.status === 'error');
        text('authLoadingText', state.status === 'error'
            ? 'تعذر التحقق من جلستك. تحقق من اتصالك ثم أعد المحاولة.' : 'نتحقق من جلستك بأمان…');
        experience.setAttribute('aria-busy', String(pending || state.status === 'loading'));
        show('loginPanel', mode === 'login');
        show('registerPanel', mode === 'register');
        forms.login.hidden = mode !== 'login';
        forms.register.hidden = mode !== 'register';
        for (const [name, id] of [['login', 'authModeLogin'], ['register', 'authModeRegister']]) {
            byId(id).setAttribute('aria-pressed', String(mode === name));
        }
        for (const control of experience.querySelectorAll('input, button')) {
            control.disabled = pending || (control.id === 'authRetry' && state.status === 'loading');
        }
        forms.login.setAttribute('aria-busy', String(pendingAction === 'login'));
        forms.register.setAttribute('aria-busy', String(pendingAction === 'register'));
        forms.login.querySelector('[type="submit"]').setAttribute('aria-busy', String(pendingAction === 'login'));
        forms.register.querySelector('[type="submit"]').setAttribute('aria-busy', String(pendingAction === 'register'));
        setButtonLabel(forms.login.querySelector('[type="submit"]'), pendingAction === 'login' ? 'جارٍ تسجيل الدخول…' : null);
        setButtonLabel(forms.register.querySelector('[type="submit"]'), pendingAction === 'register' ? 'جارٍ إنشاء الحساب…' : null);
        setButtonLabel(byId('logout'), pendingAction === 'logout' ? 'جارٍ تسجيل الخروج…' : null);
        if (signedIn) {
            const user = state.user;
            text('authHeading', 'حسابي ومساهماتي');
            text('authDescription', 'مساحتك لمتابعة المعرفة التي تساهم في توثيقها.');
            text('accountName', user.displayName);
            QaryatiI18n.authored(byId('accountName'), {label: false});
            text('accountEmail', user.email || '');
            text('accountRole', labels[user.role] || user.role);
            text('accountId', String(user.id));
            text('accountInitial', [...String(user.displayName).trim()][0] || 'ق');
            QaryatiI18n.authored(byId('accountInitial'), {label: false});
            const compactName = QaryatiI18n.authored(Qaryati.element('bdi', user.displayName), {label: false});
            byId('currentUser').replaceChildren(compactName, ' — ', Qaryati.element('span', labels[user.role] || user.role));
            text('roleDescription', descriptions[user.role] || 'تعكس الصلاحيات المعروضة بيانات حسابك المؤكدة من الخادم.');
            show('accountContributionLink', ['VISITOR', 'EDITOR', 'VERIFIER', 'ADMIN'].includes(user.role));
            show('accountReviewLink', ['VERIFIER', 'ADMIN'].includes(user.role));
            show('accountAdminLink', user.role === 'ADMIN');
        } else {
            text('authHeading', mode === 'register' ? 'انضم إلى قريتي' : 'أهلًا بعودتك');
            text('authDescription', mode === 'register'
                ? 'أنشئ حسابًا لتتابع مساهمتك في توثيق المعرفة الفلسطينية.'
                : 'سجّل دخولك لمتابعة مساهماتك في توثيق المعرفة الفلسطينية.');
        }
    }

    async function request(action, body) {
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), 15000);
        const timeoutMessage = 'استغرق الطلب وقتًا أطول من المتوقع. تحقق من اتصالك ثم حاول مجددًا.';
        try {
            let response;
            try {
                response = await fetch('/api/v1/auth/' + action, {method: 'POST', credentials: 'same-origin',
                    cache: 'no-store', signal: controller.signal, headers: {Accept: 'application/json', 'Content-Type': 'application/json', ...auth.csrfHeaders},
                    body: JSON.stringify(body)});
            } catch {
                if (controller.signal.aborted) throw Error(timeoutMessage);
                throw Error('تعذر الاتصال بالخادم. تحقق من اتصالك ثم حاول مجددًا.');
            }
            const data = await response.json().catch(() => {
                if (controller.signal.aborted) throw Error(timeoutMessage);
                return null;
            });
            if (action === 'register' && response.status === 201 && Number.isSafeInteger(data?.id)
                    && data.id > 0 && data.role === 'VISITOR' && typeof data.email === 'string'
                    && typeof data.displayName === 'string') return data;
            if (action === 'login' && response.ok && data?.user?.id && labels[data.user.role]) return data;
            if (response.ok) throw Error('تعذر تأكيد نتيجة الطلب. أعد المحاولة بعد التحقق من اتصالك.');
            if (action === 'login' && [400, 401].includes(response.status)) {
                throw Error('تعذر تسجيل الدخول. تحقق من البريد الإلكتروني وكلمة المرور ثم حاول مجددًا.');
            }
            if (action === 'register' && response.status === 409) {
                throw Error('تعذر إكمال إنشاء الحساب بهذه البيانات. يمكنك محاولة تسجيل الدخول أو استخدام بيانات أخرى.');
            }
            if (response.status === 400) throw Error('تعذر قبول البيانات. راجع الاسم والبريد ومتطلبات كلمة المرور ثم حاول مجددًا.');
            if (response.status === 403) throw Error('تعذر التحقق من هذا الطلب. حدّث الصفحة ثم حاول مجددًا.');
            if (response.status === 429) throw Error('توجد محاولات كثيرة حاليًا. انتظر قليلًا ثم حاول مجددًا.');
            throw Error('الخدمة غير متاحة مؤقتًا. احتفظ ببياناتك وحاول بعد قليل.');
        } finally { clearTimeout(timer); }
    }

    async function submit(event, action) {
        event.preventDefault();
        if (snapshot().pending || snapshot().status !== 'anonymous' || mode !== action) return;
        const form = forms[action];
        if (!validate(form, action)) return;
        // Collect before disabling the controls; send only the actual backend contract.
        const body = {email: form.elements.email.value.trim(), password: form.elements.password.value};
        if (action === 'register') body.displayName = form.elements.displayName.value.trim();
        const release = auth.acquireMutation();
        if (!release) return;
        pendingAction = action;
        feedback();
        render(snapshot());
        try {
            const result = await request(action, body);
            if (action === 'login') {
                clearPasswords();
                auth.set(result.user, {reason: 'login'});
                feedback('تم تسجيل الدخول بنجاح. أهلًا بك في قريتي.', 'success', !byId('accountSection').hidden);
            } else {
                form.reset();
                clearPasswords();
                forms.login.elements.email.value = body.email;
                // Registration creates a VISITOR account; it deliberately does not issue a session.
                mode = 'login';
                updateModeUrl('login');
                feedback('تم إنشاء حسابك بنجاح. سجّل الدخول الآن بالبريد وكلمة المرور اللذين اخترتهما.', 'success', true);
            }
        } catch (error) {
            feedback(error.message, 'error', true);
        } finally {
            pendingAction = null;
            release();
            render(snapshot());
        }
    }

    for (const [action, form] of Object.entries(forms)) {
        form.noValidate = true;
        form.addEventListener('submit', event => { void submit(event, action); });
        for (const input of form.querySelectorAll('input')) {
            input.addEventListener('input', () => fieldError(input));
        }
    }
    experience.addEventListener('click', event => {
        const modeButton = event.target.closest('[data-auth-mode]');
        if (modeButton && experience.contains(modeButton)) {
            setMode(modeButton.dataset.authMode);
            return;
        }
        const toggle = event.target.closest('[data-password-toggle]');
        if (!toggle || snapshot().pending) return;
        const input = byId(toggle.dataset.passwordToggle);
        if (!input || !['loginPassword', 'registerPassword'].includes(input.id)) return;
        const visible = input.type === 'password';
        input.type = visible ? 'text' : 'password';
        toggle.setAttribute('aria-pressed', String(visible));
        toggle.setAttribute('aria-label', visible ? 'إخفاء كلمة المرور' : 'إظهار كلمة المرور');
        toggle.textContent = visible ? 'إخفاء' : 'إظهار';
    });
    byId('authRetry').addEventListener('click', async () => {
        if (snapshot().pending) return;
        feedback();
        await auth.refresh();
        if (snapshot().status === 'error') feedback('ما زال الاتصال غير متاح. حاول مجددًا بعد قليل.', 'error', true);
    });
    byId('logout').addEventListener('click', async () => {
        if (snapshot().pending) return;
        pendingAction = 'logout';
        render(snapshot());
        try {
            await auth.logout();
            clearPasswords();
            feedback('تم تسجيل الخروج بأمان.', 'success', true);
        } catch {
            feedback('تعذر تأكيد تسجيل الخروج. لم نغيّر حالة حسابك؛ تحقق من اتصالك وحاول مجددًا.', 'error', true);
        } finally { pendingAction = null; render(snapshot()); }
    });
    addEventListener('hashchange', () => {
        const state = snapshot();
        if (state.pending) return;
        if (['#loginForm', '#registerForm', '#accountSection', '#account'].includes(location.hash)) {
            setMode(requestedMode(), {updateUrl: false, moveFocus: false});
            focus(state.status === 'authenticated' ? byId('accountSection') : byId('authHeading'));
        }
    });
    document.addEventListener('qaryati:auth-state', event => render(event.detail));
    document.addEventListener('qaryati:auth', event => {
        render(event.detail);
        if (event.detail.reason === 'expired') {
            clearPasswords();
            feedback('انتهت جلستك أو تغيّرت صلاحيات حسابك. سجّل الدخول مجددًا للمتابعة.', 'error', true);
        } else if (event.detail.reason === 'logout') {
            clearPasswords();
            mode = 'login';
            render(event.detail);
            feedback('تم تسجيل الخروج بأمان.', 'success');
        }
    });
    render(snapshot());
    Promise.resolve(auth.ready).then(() => render(snapshot())).catch(() => {
        feedback('تعذر التحقق من الجلسة. أعد المحاولة بعد التحقق من اتصالك.', 'error');
    });
})();
