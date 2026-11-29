'use strict';
const {element, formatNumber, governorateLabel, fetchJson, showState, villageCard} = Qaryati;
const $ = id => document.getElementById(id);
const PAGE_SIZE = 6;
const SEARCH_DELAY_MS = 300;
let page = 0;
let searchController;
let searchTimer;

function addGovernorate(name) {
    if ([...$('governorate').options].some(option => option.value === name)) return;
    const option = element('option', governorateLabel(name));
    option.value = name;
    $('governorate').append(option);
}

/** Keeps the search in the address, so the back button and shared links return to the same results. */
function rememberSearch() {
    const params = new URLSearchParams();
    if ($('name').value.trim()) params.set('name', $('name').value.trim());
    if ($('governorate').value) params.set('governorate', $('governorate').value);
    for (const key of ['localityType','historicalStatus','historicalDistrict','geographicRegion']) if ($(key).value) params.set(key,$(key).value);
    if ($('sortBy').value !== 'nameAr') params.set('sortBy', $('sortBy').value);
    if (page > 0) params.set('page', String(page + 1));
    const query = params.toString();
    const address = '/villages.html' + (query ? '?' + query : '');
    history.replaceState(null, '', address);
    // Lets a village profile offer a way back to these results.
    try { sessionStorage.setItem('qaryati.lastSearch', address); } catch { /* The link then opens the full directory. */ }
    renderActiveFilters();
}

function renderActiveFilters() {
    const chip = (text, clear) => {
        const button = element('button', text, 'chip');
        button.type = 'button';
        button.setAttribute('aria-label', 'إزالة عامل التصفية: ' + text);
        button.append(element('span', '×'));
        button.addEventListener('click', () => { clear(); restart(); $('name').focus(); });
        const row = element('li');
        row.append(button);
        return row;
    };
    const chips = [];
    if ($('name').value.trim()) chips.push(chip('الاسم: ' + $('name').value.trim(), () => { $('name').value = ''; }));
    if ($('governorate').value) chips.push(chip('المحافظة: ' + governorateLabel($('governorate').value), () => { $('governorate').value = ''; }));
    if ($('geographicRegion').value) chips.push(chip($('geographicRegion').selectedOptions[0].textContent, () => {
        $('geographicRegion').value = '';
        void refreshCoverageOptions();
    }));
    for (const [key,label] of [['localityType','النوع'],['historicalStatus','الحالة'],['historicalDistrict','القضاء التاريخي']]) if ($(key).value) chips.push(chip(label+': '+$(key).selectedOptions[0].textContent,()=>{$(key).value='';}));
    $('activeFilters').replaceChildren(...chips);
    $('activeFilters').hidden = !chips.length;
}

async function markVerifiedLocations(params, data, cards, signal) {
    if (!cards.length) return;
    const sortedByArabic = params.get('sortBy') === 'nameAr';
    const query = new URLSearchParams(params);
    for (const key of ['sortBy', 'page', 'size']) query.delete(key);
    query.set('limit', sortedByArabic ? String(PAGE_SIZE) : '1000');
    query.set('offset', sortedByArabic ? String(data.page * PAGE_SIZE) : '0');
    try {
        const locations = await fetchJson('/api/v1/villages/map?' + query, {signal});
        const verified = new Set(locations.villages.filter(Qaryati.locationVerified).map(item => item.id));
        data.villages.forEach((village, index) => {
            if (verified.has(village.id)) {
                cards[index].querySelector('.governorate-tag').after(element('span', 'موقع موثّق', 'location-badge'));
            }
        });
    } catch { /* A map lookup failure gives us no verification to display. */ }
}

async function loadVillages({moveFocus = false} = {}) {
    clearTimeout(searchTimer);
    searchController?.abort();
    const controller = new AbortController();
    searchController = controller;
    $('previous').disabled = true;
    $('next').disabled = true;
    $('cards').setAttribute('aria-busy', 'true');
    QaryatiI18n.unbind($('count'));
    $('count').textContent = '';
    showState($('state'), 'loading', 'جارٍ تحميل التجمعات…');
    rememberSearch();
    const params = new URLSearchParams({name: $('name').value.trim(), governorate: $('governorate').value, sortBy: $('sortBy').value, page: String(page), size: String(PAGE_SIZE)});
    for (const key of ['localityType','historicalStatus','historicalDistrict','geographicRegion']) params.set(key,$(key).value);
    try {
        const data = await fetchJson('/api/v1/villages/search?' + params, {signal: controller.signal});
        // A page number from an old link can lie beyond the results.
        if (!data.villages.length && data.totalElements > 0) { page = 0; return loadVillages(); }
        $('state').replaceChildren();
        const cards = data.villages.map(villageCard);
        $('cards').replaceChildren(...cards);
        void markVerifiedLocations(params, data, cards, controller.signal);
        QaryatiI18n.bind($('count'), () => {
            $('count').textContent = !data.totalElements ? 'لا توجد نتائج' : QaryatiI18n.language === 'ar'
                ? (data.totalElements === 1 ? 'تجمع واحد' : formatNumber(data.totalElements) + ' تجمعات')
                : QaryatiI18n.count('shared.locality_count', data.totalElements);
        });
        if (!data.totalElements) {
            showState($('state'), 'empty', 'لا توجد تجمعات مطابقة لبحثك. جرّب اسمًا آخر أو امسح عوامل التصفية.');
        }
        $('pages').hidden = data.totalPages < 2;
        $('pageInfo').textContent = `صفحة ${formatNumber(data.page + 1)} من ${formatNumber(Math.max(data.totalPages, 1))}`;
        $('previous').disabled = data.page === 0;
        $('next').disabled = data.page + 1 >= data.totalPages;
        if (moveFocus) $('resultsHeading').focus();
    } catch (error) {
        if (error.name === 'AbortError') return;
        $('cards').replaceChildren();
        $('pages').hidden = true;
        showState($('state'), 'error', error.message, () => loadVillages());
    } finally {
        if (searchController === controller) $('cards').setAttribute('aria-busy', 'false');
    }
}

function restart() { page = 0; loadVillages(); }

let coverageRequest;
async function refreshCoverageOptions() {
    coverageRequest?.abort();
    const request = coverageRequest = new AbortController();
    try {
        await Qaryati.applyCoverageOptions($('geographicRegion').value, $('governorate'), $('historicalDistrict'), request.signal);
        if (!request.signal.aborted) $('filterMessage').textContent = '';
    } catch {
        if (!request.signal.aborted) $('filterMessage').textContent = 'تعذر تحميل خيارات المنطقة الجغرافية.';
    }
}
function changeRegion() {
    for (const key of ['governorate','historicalDistrict']) {
        const select = $(key);
        select.replaceChildren(select.options[0]);
    }
    void refreshCoverageOptions();
    restart();
}

$('searchForm').addEventListener('submit', event => { event.preventDefault(); restart(); });
$('name').addEventListener('input', () => { clearTimeout(searchTimer); searchTimer = setTimeout(restart, SEARCH_DELAY_MS); });
$('governorate').addEventListener('change', restart);
$('geographicRegion').addEventListener('change', changeRegion);
$('sortBy').addEventListener('change', restart);
for (const key of ['localityType','historicalStatus','historicalDistrict']) $(key).addEventListener('change',restart);
/* Cards or compact rows; the choice is a per-browser convenience only. */
const VIEW_KEY = 'qaryati.directoryView';
function savedView() { try { return localStorage.getItem(VIEW_KEY) === 'rows' ? 'rows' : 'cards'; } catch { return 'cards'; } }
function setView(view) {
    $('cards').classList.toggle('is-list', view === 'rows');
    $('viewCards').setAttribute('aria-pressed', String(view === 'cards'));
    $('viewRows').setAttribute('aria-pressed', String(view === 'rows'));
    try { localStorage.setItem(VIEW_KEY, view); } catch { /* The view still changes for this page. */ }
}
$('viewCards').addEventListener('click', () => setView('cards'));
$('viewRows').addEventListener('click', () => setView('rows'));
$('clear').addEventListener('click', () => {
    $('name').value = '';
    $('governorate').value = '';
    $('sortBy').value = 'nameAr';
    for (const key of ['localityType','historicalStatus','historicalDistrict']) $(key).value='';
    if ($('geographicRegion').value) {
        $('geographicRegion').value = '';
        changeRegion();
    } else restart();
    $('name').focus();
});
$('previous').addEventListener('click', () => { if (page > 0) { page--; loadVillages({moveFocus: true}); } });
$('next').addEventListener('click', () => { page++; loadVillages({moveFocus: true}); });

(async () => {
    const url = new URLSearchParams(location.search);
    $('name').value = url.get('name') ?? '';
    const sort = url.get('sortBy');
    if ([...$('sortBy').options].some(option => option.value === sort)) $('sortBy').value = sort;
    const requestedPage = Number(url.get('page'));
    if (Number.isSafeInteger(requestedPage) && requestedPage > 0) page = requestedPage - 1;
    const governorate = url.get('governorate');
    for (const key of ['localityType','historicalStatus','geographicRegion']) if ([...$(key).options].some(o=>o.value===url.get(key))) $(key).value=url.get(key);
    const district=url.get('historicalDistrict');
    if (district) { const option=element('option',governorateLabel(district)); option.value=district; $('historicalDistrict').append(option); $('historicalDistrict').value=district; }
    if (governorate) { addGovernorate(governorate); $('governorate').value = governorate; }
    // The list of options is not worth blocking results for, so these two run side by side.
    if ($('geographicRegion').value) void refreshCoverageOptions();
    else fetchJson('/api/v1/statistics/overview').then(data => {
        if (coverageRequest) return;
        data.governorates.map(item => item.governorate).filter(Boolean).sort().forEach(addGovernorate);
        for (const item of data.historicalDistricts || []) if (![...$('historicalDistrict').options].some(o=>o.value===item.governorate)) {
            const option=element('option',governorateLabel(item.governorate)); option.value=item.governorate; $('historicalDistrict').append(option);
        }
    })
        .catch(() => { $('filterMessage').textContent = 'تعذر تحميل خيارات المحافظات. يمكنك البحث بالاسم أو إعادة تحميل الصفحة.'; });
    Qaryati.attachSuggestions($('name'));
    setView(savedView());
    Qaryati.renderRecent($('recent'));
    loadVillages();
})();
