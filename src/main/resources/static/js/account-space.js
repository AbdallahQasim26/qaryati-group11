(() => {
    'use strict';

    const links = [
        ['accountOverview', '/identity.html?tab=overview', 'overview', 'M3 3h7v7H3z m11 0h7v7h-7z M3 14h7v7H3z m11 0h7v7h-7z'],
        ['accountProfile', '/identity.html?tab=identity', 'identity', 'M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8z M4 21v-2a5 5 0 0 1 5-5h6a5 5 0 0 1 5 5v2'],
        ['accountContributions', '/review.html#my-requests', 'activity', 'M6 3h9l4 4v14H6z M9 11h7m-7 4h7'],
        ['joined', '/identity.html?tab=joined', 'joined', 'M9 11a3 3 0 1 0 0-6 3 3 0 0 0 0 6z m6-6a3 3 0 0 1 0 6 M3 20v-2a4 4 0 0 1 4-4h4a4 4 0 0 1 4 4v2 m2-6a4 4 0 0 1 4 4v2'],
        ['myMemories', '/identity.html?tab=myMemories', 'myMemories', 'M5 5h14v14H5z m0 10 4-4 4 4 3-3 3 3 M8 8h1'],
        ['accountFavorites', '/identity.html?tab=favoritePlaces', 'favoritePlaces', 'M12 20 4 12a4.5 4.5 0 0 1 8-4 4.5 4.5 0 0 1 8 4z'],
        ['achievements', '/identity.html?tab=achievements', 'achievements', 'M12 14a5 5 0 1 0 0-10 5 5 0 0 0 0 10z m-3-1-2 8 5-3 5 3-2-8'],
        ['messages', '/identity.html?view=messages', 'messages', 'M3 5h18v14H3z m0 2 9 7 9-7'],
        ['accountSettings', '/identity.html?tab=settings', 'settings', 'M12 3v4m0 10v4M3 12h4m10 0h4 m-3-6-3 3m-6 6-3 3m0-12 3 3m6 6 3 3 M12 16a4 4 0 1 0 0-8 4 4 0 0 0 0 8z']
    ];
    const work = [
        ['accountReview', '/review.html#review-queue', 'review-queue'],
        ['accountAdmin', '/admin.html', 'admin'],
        ['accountPhotos', '/photos.html?manage=1', 'photos'],
        ['accountModeration', '/admin.html#communityModeration', 'moderation'],
        ['accountUsers', '/admin.html#users', 'users']
    ];
    const create = (tag, css) => {
        const node = document.createElement(tag);
        if (css) node.className = css;
        return node;
    };
    function label(key, tag = 'span', css) {
        const node = create(tag, css);
        QaryatiI18n.bind(node, () => { node.textContent = QaryatiI18n.t('community.' + key); });
        return node;
    }
    function icon(path) {
        const ns = 'http://www.w3.org/2000/svg';
        const svg = document.createElementNS(ns, 'svg');
        svg.setAttribute('viewBox', '0 0 24 24');
        svg.setAttribute('aria-hidden', 'true');
        const line = document.createElementNS(ns, 'path');
        line.setAttribute('d', path);
        svg.append(line);
        return svg;
    }
    function mount(nav, active, user, {contributionPage = false} = {}) {
        nav.replaceChildren();
        nav.hidden = !user;
        if (!user) return;
        QaryatiI18n.bind(nav, () => nav.setAttribute('aria-label', QaryatiI18n.t('community.accountNavigation')));
        const drawer = create('details', 'account-drawer');
        const summary = label('accountNavigation', 'summary');
        drawer.append(summary);
        const content = create('div', 'account-drawer-content');
        const add = ([key, href, id, drawing]) => {
            const link = create('a', 'account-nav-link');
            link.href = href;
            if (id === active) link.setAttribute('aria-current', 'page');
            link.append(icon(drawing || 'M12 3 4 7v5c0 4 3 7 8 9 5-2 8-5 8-9V7z m-3 9 2 2 4-4'), label(key));
            content.append(link);
        };
        links.filter(item => !contributionPage || item[2] !== 'activity').forEach(add);
        const tools = work.slice(contributionPage ? 1 : 0, user.role === 'ADMIN' ? work.length : user.role === 'VERIFIER' ? 1 : 0);
        if (tools.length) {
            content.append(label('accountWork', 'p', 'account-nav-heading'));
            tools.forEach(add);
        }
        drawer.append(content);
        nav.append(drawer);
        const desktop = matchMedia('(min-width: 801px)');
        const update = () => { drawer.open = desktop.matches; };
        update();
        desktop.addEventListener('change', update);
        const cleanup = new MutationObserver(() => {
            if (!drawer.isConnected) {
                desktop.removeEventListener('change', update);
                cleanup.disconnect();
            }
        });
        cleanup.observe(nav, {childList: true});
    }
    window.QaryatiAccount = {mount, label, icon};
})();

