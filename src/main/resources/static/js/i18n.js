'use strict';

window.QaryatiI18n = (() => {
    const root = document.documentElement;
    const dictionaries = {ar: window.QaryatiMessagesAr, en: window.QaryatiMessagesEn};
    const preference = 'qaryati.language';
    const supported = value => value === 'ar' || value === 'en';
    let language = 'ar';
    try {
        const saved = localStorage.getItem(preference);
        if (supported(saved)) language = saved;
    } catch { /* The current tab still supports switching when storage is blocked. */ }

    const normalize = value => value.trim().replace(/\s+/gu, ' ');
    const escape = value => value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const slots = /\{(\w+)\}/g;
    const arabic = /\p{Script=Arabic}/u;
    const exact = new Map();
    const patterns = [];
    // Only known interface labels may be looked up inside a message. Record text and names stay verbatim.
    const translatedFields = {
        'shared.governorate': ['0'],
        'directory.governorate_3': ['0'],
        'home.governorate_registered_localities': ['0'],
        'shared.historical_district': ['0'],
        'admin.confirm_for_their_current_sessions_will_end': ['0'],
        'directory.remove_filter_2': ['0'],
        'contribution.edit_2': ['0'],
        'contribution.proposed_2': ['0'],
        'account.check_the_value_of_this_field': ['0']
    };
    for (const [key, message] of Object.entries(dictionaries.ar)) {
        if (typeof message !== 'string') continue;
        const source = normalize(message);
        if (!/\{\w+\}/.test(source)) {
            exact.set(source, key);
            continue;
        }
        const fields = [];
        let index = 0, expression = '^';
        for (const slot of source.matchAll(slots)) {
            const capture = source === '{0} من {1}' ? '([\\p{N}.,٬]+)' : '(.+?)';
            expression += escape(source.slice(index, slot.index)) + capture;
            fields.push(slot[1]);
            index = slot.index + slot[0].length;
        }
        patterns.push({key, fields, expression: new RegExp(expression + escape(source.slice(index)) + '$', 'u'),
            specificity: source.length - fields.length * 3});
    }
    patterns.sort((a, b) => b.specificity - a.specificity);

    function t(key, values = {}, fallback = '') {
        const entry = dictionaries[language][key] ?? dictionaries.ar[key] ?? fallback;
        const message = typeof entry === 'string' ? entry
            : entry[new Intl.PluralRules(language).select(values.count)] ?? entry.other;
        return (message ?? fallback).replace(slots, (slot, field) => Object.hasOwn(values, field) ? String(values[field]) : '');
    }

    function translate(value) {
        if (language === 'ar' || !value || !arabic.test(value)) return value;
        const normalized = normalize(value);
        const key = exact.get(normalized);
        let result = key ? t(key, {}, normalized) : normalized;
        if (!key) for (const {key: patternKey, fields, expression} of patterns) {
            const match = expression.exec(normalized);
            if (!match) continue;
            const values = Object.fromEntries(fields.map((field, index) => {
                const original = match[index + 1];
                const nested = translatedFields[patternKey]?.includes(field) ? exact.get(original) : null;
                return [field, nested ? t(nested, {}, original) : original];
            }));
            result = t(patternKey, values, normalized);
            break;
        }
        if (!key && result === normalized && normalized.includes(' · ')) {
            result = normalized.split(' · ').map(part => translate(part)).join(' · ');
        }
        if (result === normalized) return value;
        return value.match(/^\s*/)[0] + result + value.match(/\s*$/)[0];
    }

    const textSources = new WeakMap();
    const attributeSources = new WeakMap();
    const protectedContent = 'script,style,textarea,[translate="no"],[data-locality-name],[data-i18n-editorial]';
    const attributes = ['aria-label', 'aria-description', 'placeholder', 'title', 'alt', 'content'];
    function sourceFor(current, previous) {
        return previous?.display === current ? previous.source : current;
    }
    function paintText(node) {
        const parent = node.parentElement;
        if (!parent || parent.closest(protectedContent) || (!arabic.test(node.data) && !textSources.has(node))) return;
        const source = sourceFor(node.data, textSources.get(node));
        const display = translate(source);
        if (display === source && display === node.data && !textSources.has(node)) return;
        // An implicit option value follows its text. Capture it before localizing the label.
        if (parent.tagName === 'OPTION' && !parent.hasAttribute('value') && display !== source) parent.value = parent.value;
        textSources.set(node, {source, display});
        if (node.data !== display) node.data = display;
    }
    function paintAttributes(node) {
        if (node.closest('script,style,[translate="no"],[data-i18n-editorial],[data-locality-name]')) return;
        let records = attributeSources.get(node);
        for (const attribute of attributes) {
            if (attribute === 'alt' && node.hasAttribute('data-i18n-original-alt')) continue;
            if (attribute === 'content' && !node.matches('meta[name="description"]')) continue;
            const current = node.getAttribute(attribute);
            if (current === null) { records?.delete(attribute); continue; }
            if (!arabic.test(current) && !records?.has(attribute)) continue;
            const source = sourceFor(current, records?.get(attribute));
            const display = translate(source);
            if (display === source && display === current && !records?.has(attribute)) continue;
            if (!records) attributeSources.set(node, records = new Map());
            records.set(attribute, {source, display});
            if (current !== display) node.setAttribute(attribute, display);
        }
    }
    function paint(node) {
        if (node.nodeType === Node.TEXT_NODE) { paintText(node); return; }
        if (node.nodeType !== Node.ELEMENT_NODE) return;
        if (node.hasAttribute('data-i18n-editorial')) {
            const label = editorialLabels.get(node);
            if (label && node.isConnected) {
                if (language === 'ar') label.remove();
                else if (label.nextSibling !== node) node.before(label);
            }
            return;
        }
        if (node.matches(protectedContent)) return;
        paintAttributes(node);
        for (const child of node.childNodes) paint(child);
    }
    const pending = new Set();
    let queued = false;
    const observer = new MutationObserver(records => {
        for (const record of records) {
            if (record.type === 'characterData' || record.type === 'attributes') pending.add(record.target);
            else for (const node of record.addedNodes) pending.add(node);
        }
        if (!queued) queueMicrotask(() => {
            queued = false;
            for (const node of pending) if (node.isConnected) paint(node);
            pending.clear();
        });
        queued = true;
    });

    const bindings = new Map();
    function bind(node, render) {
        const key = node instanceof Element ? 'data-i18n-bound' : null;
        if (key) node.setAttribute(key, '');
        bindings.set(node, render);
        render();
        return node;
    }
    function unbind(node) { bindings.delete(node); }
    function refreshBindings() {
        for (const [node, render] of bindings) {
            if (node.isConnected) render();
            else bindings.delete(node);
        }
    }
    // Release bindings after a dynamic panel removes its contents, even if the language stays unchanged.
    const cleanup = new MutationObserver(records => {
        if (records.some(record => record.removedNodes.length > 0)) {
            for (const node of bindings.keys()) if (!node.isConnected) bindings.delete(node);
        }
    });

    const name = (locality, secondary = false) => {
        if (!locality) return '';
        return (language === 'en') !== secondary
            ? (secondary ? locality.nameEn : locality.nameEn || locality.nameAr || '')
            : (secondary ? locality.nameAr : locality.nameAr || locality.nameEn || '');
    };
    function nameNode(node, locality, {secondary = false, attribute, hideIfMissing = false} = {}) {
        if (!attribute) node.setAttribute('data-locality-name', '');
        return bind(node, () => {
            const value = name(locality, secondary);
            if (attribute) node.setAttribute(attribute, value);
            else {
                node.textContent = value;
                node.dir = 'auto';
                node.lang = value && arabic.test(value) ? 'ar' : 'en';
            }
            if (hideIfMissing) node.hidden = !value;
        });
    }
    const editorialLabels = new WeakMap();
    function authored(node, {label = true} = {}) {
        editorialLabels.get(node)?.remove();
        editorialLabels.delete(node);
        node.setAttribute('data-i18n-editorial', '');
        node.dir = 'auto';
        const hasArabic = arabic.test(node.textContent ?? '');
        if (hasArabic) node.lang = 'ar';
        if (label) {
            if (hasArabic) {
                const badge = document.createElement('span');
                badge.className = 'arabic-original-label';
                badge.lang = 'en';
                badge.textContent = dictionaries.en['shared.arabic_original'];
                editorialLabels.set(node, badge);
                if (language === 'en' && node.isConnected) node.before(badge);
            }
        }
        return node;
    }
    function setLanguage(value, persist = true) {
        if (!supported(value) || value === language) return;
        document.dispatchEvent(new CustomEvent('qaryati:languagewillchange', {detail: {language: value}}));
        language = value;
        root.lang = value;
        root.dir = value === 'ar' ? 'rtl' : 'ltr';
        if (persist) try { localStorage.setItem(preference, value); } catch { /* Use the in-memory setting. */ }
        refreshBindings();
        paint(root);
        document.dispatchEvent(new CustomEvent('qaryati:languagechange', {detail: {language}}));
    }
    root.lang = language;
    root.dir = language === 'ar' ? 'rtl' : 'ltr';
    observer.observe(root, {subtree: true, childList: true, characterData: true, attributes: true, attributeFilter: attributes});
    cleanup.observe(root, {subtree: true, childList: true});
    document.addEventListener('DOMContentLoaded', () => paint(root), {once: true});
    addEventListener('storage', event => {
        if (event.key === preference || event.key === null) setLanguage(supported(event.newValue) ? event.newValue : 'ar', false);
    });
    const locale = () => language === 'ar' ? 'ar-u-nu-latn' : 'en';
    const number = (value, options = {maximumFractionDigits: 1}) => new Intl.NumberFormat(locale(), options).format(value);
    const date = (value, options = {}) => {
        if (!value) return '';
        const instant = new Date(value);
        return Number.isNaN(instant.getTime()) ? value : new Intl.DateTimeFormat(locale(), options).format(instant);
    };
    const sourceText = node => [...node.childNodes].map(child => child.nodeType === Node.TEXT_NODE
        ? (textSources.get(child)?.source ?? child.data) : child.textContent).join('');
    const count = (key, value) => t(key, {count: value, number: number(value)});
    return {t, translate, get language() { return language; }, setLanguage, bind, unbind, name, nameNode, authored, number, date, sourceText, count};
})();
