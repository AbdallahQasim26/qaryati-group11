'use strict';
const byId = id => document.getElementById(id);
const {element, formatNumber, governorateLabel} = Qaryati;
const INITIAL_VIEW = {center: [31.9, 35.2], zoom: 8};
const FOCUS_ZOOM = 13;
const PIN_SIZE = [32, 42];
const PAGE_SIZE = 1000;
const FILTERS = ['governorate', 'localityType', 'historicalStatus', 'historicalDistrict', 'geographicRegion'];
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
const mobile = matchMedia('(max-width: 760px)');
const layout = byId('layout');
const mapCanvas = byId('map');
const toolbar = byId('mapToolbar');
const details = byId('details');
const results = byId('mapSide');
const panelToggle = byId('panelToggle');

const map = window.L ? L.map(mapCanvas, {keyboard: true, zoomControl: false, maxZoom: 18})
    .setView(INITIAL_VIEW.center, INITIAL_VIEW.zoom) : null;
if (map) {
    L.control.zoom({position: 'bottomright', zoomInTitle: 'تكبير', zoomOutTitle: 'تصغير'}).addTo(map);
    map.attributionControl.setPosition('bottomleft');
}

const markerLayer = map ? L.markerClusterGroup({
    maxClusterRadius: 45, showCoverageOnHover: false, animate: false, disableClusteringAtZoom: 15,
    removeOutsideVisibleBounds: false,
    iconCreateFunction: cluster => {
        const count = String(cluster.getChildCount());
        const badge = element('span', count, 'locality-cluster');
        badge.dataset.localityCount = count;
        cluster.options.title = count + ' تجمعات متقاربة';
        return L.divIcon({html: badge, className: 'locality-cluster-icon', iconSize: [38, 38], iconAnchor: [19, 19]});
    }
}).addTo(map) : null;

const state = {
    villages: new Map(), markers: new Map(), selectedId: null, boundary: null, pinned: null,
    listRequest: null, selectionRequest: null, nearbyRequest: null, offset: 0,
    governoratesLoaded: false, mapTruncated: false
};

let baseLayer = null;
let baseRequest;

async function addBaseMap() {
    baseRequest?.abort();
    const request = new AbortController();
    baseRequest = request;
    baseLayer?.remove();
    baseLayer = null;
    const layer = byId('mapLayer').value;

    const paint = result => {
        if (baseRequest !== request) return;

        byId('tileNotice').hidden = result === 'loading' || result === 'loaded';
        if (result === 'failed' || result === 'partial') {
            byId('tileMessage').textContent = result === 'failed'
                ? 'تعذّر تحميل طبقة الخريطة.'
                : 'بعض بلاطات الخريطة غير متاحة.';
        }
    };
    paint('loading');
    if (layer !== 'arabic') {
        if (layer === 'satellite' && map.getZoom() > 9) map.setZoom(9);
        baseLayer = QaryatiBasemap.addRaster(map, layer, {onResult: paint});
        return;
    }
    const deadline = setTimeout(() => { request.abort(); paint('failed'); }, 12000);
    request.signal.addEventListener('abort', () => clearTimeout(deadline), {once: true});
    try {
        await QaryatiBasemap.loadVectorAssets();
        request.signal.throwIfAborted();
        const vectorLayer = await QaryatiBasemap.addVector(map, {signal: request.signal,
            onTileError: () => paint('failed'), onIdle: failed => { clearTimeout(deadline); paint(failed ? 'partial' : 'loaded'); }});
        if (baseRequest === request) baseLayer = vectorLayer;
        else vectorLayer.remove();
    } catch {
        clearTimeout(deadline);
        paint('failed');
    }
}


function visibleBounds(node) {
    const rect = node.getBoundingClientRect();
    return rect.width && rect.height ? rect : null;
}

function updateOverlayOffsets() {
    const rect = layout.getBoundingClientRect();
    const top = Math.ceil(toolbar.getBoundingClientRect().bottom - rect.top) + 9;
    const sheet = mobile.matches ? Math.ceil(visibleBounds(details)?.height || 0) : 0;
    layout.style.setProperty('--overlay-top', top + 'px');
    layout.style.setProperty('--sheet-height', sheet + 'px');
    return [rect.width, rect.height, top, sheet, results.hidden].join('|');
}

let overlaySignature;
function cameraPadding() {
    overlaySignature = updateOverlayOffsets();
    const stage = mapCanvas.getBoundingClientRect();
    const side = mobile.matches ? null : visibleBounds(results);
    const card = visibleBounds(details);
    const top = Math.ceil(toolbar.getBoundingClientRect().bottom - stage.top) + PIN_SIZE[1] + 8;
    return {
        paddingTopLeft: [side ? Math.ceil(side.right - stage.left) + 15 : 18, top],
        paddingBottomRight: [!mobile.matches && card ? Math.ceil(stage.right - card.left) + 15 : 40,
            mobile.matches && card ? Math.ceil(card.height) + 54 : 46]
    };
}

function fitMap(bounds, {animate = false, maxZoom = FOCUS_ZOOM} = {}) {
    if (!map || !bounds?.isValid()) return;
    const options = {...cameraPadding(), maxZoom};
    if (animate && !reducedMotion.matches) map.flyToBounds(bounds, {...options, duration: .65});
    else map.fitBounds(bounds, {...options, animate: false, reset: true});
}

function fitSelection(animate) {
    const marker = state.markers.get(state.selectedId);
    if (!marker) {
        if (state.selectedId !== null) fitResults();
        return;
    }
    if (state.boundary) {
        const bounds = state.boundary.getBounds().extend(marker.getLatLng());
        fitMap(bounds, {animate, maxZoom: 14});
        return;
    }
    const point = marker.getLatLng();
    fitMap(L.latLngBounds(point, point), {animate});
}

function fitResults() {
    if (!map || !state.markers.size) return;
    fitMap(L.latLngBounds([...state.markers.values()].map(marker => marker.getLatLng())), {maxZoom: 12});
}

let resizeFrame;
const resize = new ResizeObserver(() => {
    if (resizeFrame) return;
    resizeFrame = requestAnimationFrame(() => {
        resizeFrame = 0;
        map?.invalidateSize({animate: false});
        const signature = updateOverlayOffsets();
        if (signature === overlaySignature) return;
        overlaySignature = signature;
        if (state.selectedId !== null) fitSelection(true);
        else if (state.markers.size) fitResults();
    });
});
for (const node of [mapCanvas, toolbar, details]) resize.observe(node);

function setResults(open) {
    results.hidden = !open;
    layout.dataset.results = open ? 'open' : 'closed';
    panelToggle.setAttribute('aria-expanded', String(open));
    updateOverlayOffsets();
}

function verifiedLocation(village) {
    return Boolean(village?.locationAvailable && Qaryati.locationVerified(village));
}

function markerIcon() {
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    svg.setAttribute('viewBox', '0 0 32 42');
    svg.setAttribute('aria-hidden', 'true');
    const pin = document.createElementNS(svg.namespaceURI, 'path');
    pin.setAttribute('d', 'M16 40C13 36 2 24 2 16a14 14 0 1 1 28 0c0 8-11 20-14 24Z');
    pin.setAttribute('fill', 'currentColor');
    pin.setAttribute('stroke', '#fffdf7');
    pin.setAttribute('stroke-width', '2.5');
    const centre = document.createElementNS(svg.namespaceURI, 'circle');
    centre.setAttribute('cx', '16');
    centre.setAttribute('cy', '15.5');
    centre.setAttribute('r', '4.2');
    centre.setAttribute('fill', '#fffdf7');
    svg.append(pin, centre);
    svg.dataset.localityCount = '1';
    return L.divIcon({html: svg, className: 'locality-marker-icon', iconSize: PIN_SIZE, iconAnchor: [16, 41]});
}

function markSelection() {
    document.querySelectorAll('#villageList .village-item[aria-current]').forEach(button => button.removeAttribute('aria-current'));
    const id = state.selectedId;
    const button = byId('villageList').querySelector('[data-id="' + id + '"]');
    button?.setAttribute('aria-current', 'true');
    if (!map) return;
    if (state.pinned) {
        state.pinned.getElement()?.classList.remove('is-selected');
        map.removeLayer(state.pinned);
        state.pinned.setZIndexOffset(0);
        markerLayer.addLayer(state.pinned);
    }
    state.pinned = state.markers.get(id);
    if (state.pinned) {
        markerLayer.removeLayer(state.pinned);
        state.pinned.setZIndexOffset(1000);
        state.pinned.addTo(map).getElement()?.classList.add('is-selected');
    }
}

function renderMarkers(villages) {
    if (!map) return;
    state.pinned?.remove();
    state.pinned = null;
    state.markers.clear();
    markerLayer.clearLayers();
    for (const village of villages) {
        if (!verifiedLocation(village)) continue;
        const marker = L.marker([village.latitude, village.longitude], {
            icon: markerIcon(), title: village.nameAr, alt: 'موقع ' + village.nameAr
        });
        marker.on('click', () => selectVillage(village.id));
        marker.on('keydown', ({originalEvent: event}) => {
            if (event.key !== 'Enter' && event.key !== ' ') return;
            L.DomEvent.stop(event);
            selectVillage(village.id, {keyboard: true});
        });
        state.markers.set(village.id, marker);
    }
    markerLayer.addLayers([...state.markers.values()]);
}

function resultButton(village, hint, select) {
    const button = element('button', '', 'village-item');
    button.type = 'button';
    button.dataset.id = village.id;
    button.append(element('span', village.nameAr), element('small', hint));
    button.addEventListener('click', event => select(village.id, {keyboard: event.detail === 0}));
    const row = element('li');
    row.append(button);
    return row;
}

function setStatus(text = '', isError = false) {
    byId('status').textContent = text;
    byId('status').hidden = !text;
    byId('retry').hidden = !isError;
}

function resetFilters() {
    byId('search').value = '';
    for (const id of FILTERS) byId(id).value = '';
    void mapCoverageOptions();
}

let mapCoverageRequest;
async function mapCoverageOptions() {
    mapCoverageRequest?.abort();
    const request = mapCoverageRequest = new AbortController();
    try {
        await Qaryati.applyCoverageOptions(byId('geographicRegion').value, byId('governorate'), byId('historicalDistrict'), request.signal);
        if (!request.signal.aborted) state.governoratesLoaded = true;
    } catch {
        if (!request.signal.aborted) byId('geographicRegion').title = 'تعذر تحميل خيارات المنطقة';
    }
}

async function loadVillages() {
    state.listRequest?.abort();
    const request = new AbortController();
    state.listRequest = request;
    const list = byId('villageList');
    list.setAttribute('aria-busy', 'true');
    setStatus();
    const params = new URLSearchParams({name: byId('search').value.trim(), offset: state.offset, limit: PAGE_SIZE});
    for (const id of FILTERS) params.set(id, byId(id).value);
    try {
        const data = await Qaryati.fetchJson('/api/v1/villages/map?' + params, {signal: request.signal});
        if (state.listRequest !== request) return false;
        if (!state.governoratesLoaded) {
            const select = byId('governorate');
            for (const name of data.governorates) {
                const option = element('option', governorateLabel(name));
                option.value = name;
                select.append(option);
            }
            state.governoratesLoaded = true;
        }
        state.mapTruncated = data.truncated || state.offset > 0;
        byId('mapPages').hidden = data.total <= PAGE_SIZE;
        byId('mapPrevious').disabled = state.offset === 0;
        byId('mapNext').disabled = !data.truncated;
        byId('mapPageInfo').textContent = 'صفحة ' + (Math.floor(state.offset / PAGE_SIZE) + 1) + ' من ' + Math.ceil(data.total / PAGE_SIZE);
        byId('statTotal').textContent = formatNumber(data.total);
        state.villages = new Map(data.villages.map(village => [village.id, village]));
        renderMarkers(data.villages);
        list.replaceChildren(...data.villages.map(village => resultButton(village,
            verifiedLocation(village) ? Qaryati.regionLabel(village) : 'الموقع غير موثّق', selectVillage)));
        if (state.selectedId !== null && !state.villages.has(state.selectedId)) clearSelection();
        markSelection();
        if (state.selectedId === null) fitResults();
        else fitSelection(false);
        if (!data.total) setStatus('لا توجد تجمعات مطابقة لبحثك.');
        return true;
    } catch (error) {
        if (error.name !== 'AbortError') setStatus(error.message, true);
        return false;
    } finally {
        if (state.listRequest === request) list.setAttribute('aria-busy', 'false');
    }
}

function clearBoundary() {
    state.boundary?.remove();
    state.boundary = null;
    byId('boundarySource').hidden = true;
}

function clearSelection() {
    if (map) map.setView(map.getCenter(), map.getZoom(), {animate: false, reset: true});
    const restoreFocus = details.contains(document.activeElement);
    const oldId = state.selectedId;
    const marker = state.markers.get(oldId);
    state.selectedId = null;
    state.selectionRequest?.abort();
    state.nearbyRequest?.abort();
    clearBoundary();
    details.hidden = true;
    byId('nearbySection').hidden = true;
    markSelection();
    if (restoreFocus) (marker?.getElement() || panelToggle).focus({preventScroll: true});
    history.replaceState(null, '', '/map.html');
}

function renderDetails(village) {
    byId('detailName').textContent = village.nameAr;
    byId('detailEnglish').firstElementChild.textContent = village.nameEn || '';
    byId('detailEnglish').hidden = !village.nameEn;
    byId('detailRegion').textContent = Qaryati.regionLabel(village);
    const verified = verifiedLocation(village);
    byId('detailVerified').textContent = verified ? 'موقع موثّق' : 'الموقع غير موثّق';
    byId('detailVerified').classList.toggle('is-verified', verified);
    byId('detailDescription').hidden = true;
    byId('detailProfile').href = '/village.html?id=' + encodeURIComponent(village.id);

    const cover = byId('detailCover');
    const picture = byId('detailImage');
    cover.hidden = true;
    picture.removeAttribute('src');
    const show = photo => {
        if (!photo || state.selectedId !== village.id) return;
        picture.onerror = () => { cover.hidden = true; };
        Qaryati.renderLocalityPhoto(cover, photo);
    };
    show(Qaryati.localityPhoto(village));
    void Qaryati.loadLocalityCover(village).then(show);

    byId('nearbySection').hidden = !verified;
    details.hidden = false;
}

async function loadDescription(village, signal) {
    try {
        const profile = await Qaryati.fetchJson('/api/v1/villages/' + encodeURIComponent(village.id) + '/profile', {signal});
        if (signal.aborted) return;
        const text = (profile.locationDescription || profile.history?.find(event => event.sourceTitle && event.description)?.description || '').trim();
        if (!text) return;
        const excerpt = text.length > 160 ? text.slice(0, 160).replace(/\s+\S*$/, '') + '…' : text;
        byId('detailDescription').textContent = excerpt;
        byId('detailDescription').hidden = false;
    } catch { /* The compact identity card stays available when the profile request fails. */ }
}

async function loadBoundary(village, signal) {
    try {
        const geometry = await QaryatiBoundaries.lookup(village, AbortSignal.any([signal, AbortSignal.timeout(6500)]));
        if (signal.aborted || !geometry) return;
        const clay = getComputedStyle(layout).getPropertyValue('--terracotta').trim();
        state.boundary = L.geoJSON(geometry, {interactive: false,
            style: {color: clay, weight: 2.5, opacity: .95, fillColor: clay, fillOpacity: .21, className: 'locality-boundary'}
        }).addTo(map);
        byId('boundarySource').href = QaryatiBoundaries.source;
        byId('boundarySource').hidden = false;
        fitSelection(true);
    } catch { /* The verified centre remains the only geographic feature on a failed lookup. */ }
}

function selectVillage(id, {keyboard = false} = {}) {
    const village = state.villages.get(id);
    if (!village) return;
    state.selectionRequest?.abort();
    state.nearbyRequest?.abort();
    clearBoundary();
    state.selectedId = id;
    if (mobile.matches) setResults(false);
    renderDetails(village);
    markSelection();
    fitSelection(true);
    if (keyboard) byId('detailName').focus({preventScroll: true});
    history.replaceState(null, '', '/map.html?village=' + encodeURIComponent(id));

    const request = new AbortController();
    state.selectionRequest = request;
    void loadDescription(village, request.signal);
    if (state.markers.has(id)) void loadBoundary(village, request.signal);
    if (byId('nearbySection').open && verifiedLocation(village)) void loadNearby(village);
}

async function openVillage(id, options) {
    if (!state.villages.has(id)) {
        const village = await Qaryati.fetchJson('/api/v1/villages/' + encodeURIComponent(id));
        resetFilters();
        byId('search').value = village.nameAr;
        state.offset = 0;
        if (!await loadVillages()) return;
    }
    selectVillage(id, options);
}

async function loadNearby(village) {
    state.nearbyRequest?.abort();
    const request = new AbortController();
    state.nearbyRequest = request;
    const radius = byId('radius').value;
    const list = byId('nearbyList');
    list.replaceChildren();
    byId('nearbyStatus').textContent = 'جارٍ التحميل…';
    byId('nearbyRetry').hidden = true;
    try {
        const data = await Qaryati.fetchJson('/api/v1/villages/' + encodeURIComponent(village.id)
            + '/nearby?radiusKm=' + encodeURIComponent(radius), {signal: request.signal});
        if (request.signal.aborted) return;
        byId('nearbyStatus').textContent = data.villages.length ? 'المسافات بخط مستقيم.' : 'لا توجد تجمعات قريبة ضمن النطاق.';
        list.replaceChildren(...data.villages.map(item => resultButton(item, formatNumber(item.distanceKm) + ' كم',
            (id, options) => openVillage(id, options).catch(error => setStatus(error.message)))));
    } catch (error) {
        if (request.signal.aborted) return;
        byId('nearbyStatus').textContent = error.message;
        byId('nearbyRetry').hidden = false;
    }
}

function refreshNearby() {
    const village = state.villages.get(state.selectedId);
    if (byId('nearbySection').open && verifiedLocation(village)) void loadNearby(village);
}

let searchTimer;
function restartSearch() {
    clearTimeout(searchTimer);
    state.offset = 0;
    void loadVillages();
}
byId('search').addEventListener('input', () => {
    clearTimeout(searchTimer);
    searchTimer = setTimeout(restartSearch, 250);
});
byId('filters').addEventListener('submit', event => { event.preventDefault(); restartSearch(); });
for (const id of FILTERS.filter(key => key !== 'geographicRegion')) byId(id).addEventListener('change', restartSearch);
byId('geographicRegion').addEventListener('change', () => {
    for (const key of ['governorate','historicalDistrict']) {
        const select = byId(key);
        select.replaceChildren(select.options[0]);
    }
    void mapCoverageOptions();
    restartSearch();
});
const requestedRegion = new URLSearchParams(location.search).get('geographicRegion');
if ([...byId('geographicRegion').options].some(option => option.value === requestedRegion)) byId('geographicRegion').value = requestedRegion;
void mapCoverageOptions();
byId('resetFilters').addEventListener('click', () => { resetFilters(); restartSearch(); });
byId('mapPrevious').addEventListener('click', () => { state.offset = Math.max(0, state.offset - PAGE_SIZE); void loadVillages(); });
byId('mapNext').addEventListener('click', () => { state.offset += PAGE_SIZE; void loadVillages(); });
byId('closeDetails').addEventListener('click', clearSelection);
byId('closeResults').addEventListener('click', () => { setResults(false); fitSelection(false); panelToggle.focus(); });
panelToggle.addEventListener('click', () => { setResults(results.hidden); fitSelection(false); });
mobile.addEventListener('change', () => { setResults(!mobile.matches); });
byId('mapAdvancedFilters').addEventListener('keydown', event => {
    if (event.key === 'Escape') {
        event.currentTarget.open = false;
        event.currentTarget.querySelector('summary').focus();
    }
});
byId('nearbySection').addEventListener('toggle', refreshNearby);
byId('radius').addEventListener('change', refreshNearby);
byId('nearbyRetry').addEventListener('click', refreshNearby);
byId('retry').addEventListener('click', loadVillages);
byId('resetView').addEventListener('click', () => {
    if (state.selectedId !== null) clearSelection();
    overlaySignature = updateOverlayOffsets();
    map?.setView(INITIAL_VIEW.center, INITIAL_VIEW.zoom, {animate: false});
});
if (map) {
    byId('mapLayer').addEventListener('change', addBaseMap);
    byId('retryTiles').addEventListener('click', addBaseMap);
    void addBaseMap();
}

async function start() {
    setResults(!mobile.matches || !map);
    const requested = new URLSearchParams(location.search).get('village');
    if (!await loadVillages() || requested === null) return;
    if (!/^[1-9]\d*$/.test(requested)) { setStatus('رقم التجمع غير صالح.'); return; }
    const id = Number(requested);
    if (state.villages.has(id)) selectVillage(id);
    else if (state.mapTruncated && Number.isSafeInteger(id)) {
        try { await openVillage(id); }
        catch { setStatus('التجمع المطلوب غير موجود.'); }
    } else setStatus('التجمع المطلوب غير موجود.');
}
void start();
