'use strict';

/** Presentation only: page owners supply availability; the server still authorizes every operation. */
window.QaryatiSectionTabs = class {
    constructor(root, {defaultTab, isAvailable = () => true, onUnavailable = () => {}} = {}) {
        this.root = root;
        this.defaultTab = defaultTab;
        this.isAvailable = isAvailable;
        this.onUnavailable = onUnavailable;
        this.active = null;
        this.tabs = [...root.querySelectorAll('[data-tab-target]')];
        this.panels = new Map([...root.querySelectorAll('[data-tab-panel]')].map(panel => [panel.dataset.tabPanel, panel]));
        this.aliases = new Map();
        for (const [key, panel] of this.panels) {
            for (const alias of [key, panel.id, ...(panel.dataset.tabAliases || '').split(/\s+/)].filter(Boolean)) this.aliases.set(alias, key);
            const tab = this.tabs.find(item => item.dataset.tabTarget === key);
            if (!tab) throw Error('Every section requires a matching tab');
            tab.id ||= `${root.id || 'sections'}-tab-${key}`;
            tab.setAttribute('role', 'tab');
            tab.setAttribute('aria-controls', panel.id);
            panel.setAttribute('role', 'tabpanel');
            panel.setAttribute('aria-labelledby', tab.id);
            panel.tabIndex = 0;
        }
        root.querySelector('[data-tab-list]').setAttribute('role', 'tablist');
        root.addEventListener('click', event => this.click(event));
        root.addEventListener('keydown', event => this.keydown(event));
        // Hash history also covers browser Back/Forward. State changes never reload the page.
        addEventListener('hashchange', () => this.refresh({focus: true}));
        this.refresh();
    }

    resolve(hash = location.hash) {
        let value;
        try { value = decodeURIComponent(hash.replace(/^#/, '')); } catch { return null; }
        return this.aliases.get(value) || null;
    }

    refresh({focus = false} = {}) {
        const requested = this.resolve();
        const available = this.tabs.filter(tab => this.isAvailable(tab.dataset.tabTarget));
        const key = available.some(tab => tab.dataset.tabTarget === requested) ? requested
            : available.some(tab => tab.dataset.tabTarget === this.defaultTab) ? this.defaultTab
            : available[0]?.dataset.tabTarget || null;
        this.onUnavailable(requested && requested !== key ? requested : null);
        // Keep a restricted deep link while showing the login/account fallback. Login can then honor it.
        if (!requested && key) this.writeHash(key, true);
        this.render(key, available, focus);
    }

    render(key, available, focus) {
        const changed = key !== this.active;
        const hidFocusedContent = changed && this.panels.get(this.active)?.contains(document.activeElement);
        this.active = key;
        for (const tab of this.tabs) {
            const selected = tab.dataset.tabTarget === key;
            tab.hidden = !available.includes(tab);
            tab.setAttribute('aria-selected', String(selected));
            tab.tabIndex = selected ? 0 : -1;
        }
        for (const [name, panel] of this.panels) panel.hidden = name !== key;
        this.root.dataset.activeTab = key || '';
        if ((focus || hidFocusedContent) && changed && key) this.panels.get(key).focus({preventScroll: true});
        this.root.dispatchEvent(new CustomEvent('qaryati:tabchange', {bubbles: true, detail: {key}}));
    }

    select(key, {focus = 'tab'} = {}) {
        if (!this.panels.has(key) || !this.isAvailable(key)) return;
        const previousURL = location.href;
        this.writeHash(key, false);
        this.refresh();
        if (focus === 'panel') this.panels.get(key).focus({preventScroll: true});
        else this.tabs.find(tab => tab.dataset.tabTarget === key).focus({preventScroll: true});
        this.root.querySelector('[data-tab-list]').scrollIntoView({block: 'nearest', inline: 'nearest'});
        // Existing account-mode and site-navigation listeners still receive hash changes.
        if (location.href !== previousURL) dispatchEvent(new HashChangeEvent('hashchange', {oldURL: previousURL, newURL: location.href}));
    }

    writeHash(key, replace) {
        if (location.hash === '#' + key) return;
        const url = new URL(location.href); url.hash = key;
        history[replace ? 'replaceState' : 'pushState'](history.state, '', url);
    }

    click(event) {
        if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
        const link = event.target.closest('a[href^="#"], [data-tab-target]');
        if (!link || !this.root.contains(link)) return;
        const key = link.dataset.tabTarget || this.resolve(link.getAttribute('href'));
        if (!key || !this.isAvailable(key)) return;
        event.preventDefault();
        this.select(key, {focus: link.hasAttribute('data-tab-target') ? 'tab' : 'panel'});
    }

    keydown(event) {
        const tab = event.target.closest('[data-tab-target]');
        if (!tab || !this.tabs.includes(tab) || tab.hidden) return;
        const available = this.tabs.filter(item => !item.hidden);
        const index = available.indexOf(tab);
        const rtl = getComputedStyle(this.root).direction === 'rtl';
        let next;
        switch (event.key) {
            case 'ArrowLeft': next = index + (rtl ? 1 : -1); break;
            case 'ArrowRight': next = index + (rtl ? -1 : 1); break;
            case 'Home': next = 0; break;
            case 'End': next = available.length - 1; break;
            case ' ': case 'Enter': next = index; break;
            default: return;
        }
        event.preventDefault();
        this.select(available[(next + available.length) % available.length].dataset.tabTarget);
    }
};
