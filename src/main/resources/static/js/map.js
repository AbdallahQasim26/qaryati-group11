'use strict';
const byId = id => document.getElementById(id);
const element = (tag, text, className) => {
    const node = document.createElement(tag);
    node.textContent = text ?? '';
    if (className) node.className = className;
    return node;
};
const {governorateLabel} = Qaryati;
// Western digits, matching the coordinates and the radius options.
const distanceFormat = new Intl.NumberFormat('ar-u-nu-latn', {maximumFractionDigits: 1});
const SEARCH_DELAY_MS = 250;
// Only frames the region before markers exist. It is never presented as a village location.
const INITIAL_VIEW = {center: [31.9, 35.2], zoom: 8};
const FOCUS_ZOOM = 12;
const mapCanvas = byId('map');

const state = {villages: new Map(), markers: new Map(), selectedId: null, nearbyIds: [], listRequest: null, nearbyRequest: null, governoratesLoaded: false, pendingFit: false};
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)').matches;
const layout = byId('layout');
const status = byId('status');

const map = window.L ? L.map(mapCanvas, {keyboard: true, maxZoom: 18}).setView(INITIAL_VIEW.center, INITIAL_VIEW.zoom) : null;
const markerLayer = map ? L.markerClusterGroup({maxClusterRadius:48,showCoverageOnHover:false,
    removeOutsideVisibleBounds:false,animate:false,chunkedLoading:true,spiderfyDistanceMultiplier:1.5,
    iconCreateFunction:cluster=>{
        const count=cluster.getChildCount();
        const badge=element('span',String(count),'locality-cluster');
        badge.dataset.localityCount=String(count);
        badge.setAttribute('aria-label',count+' تجمعات متقاربة، تكبير الخريطة');
        cluster.options.title=count+' تجمعات متقاربة، تكبير الخريطة';
        return L.divIcon({html:badge,className:'locality-cluster-icon',iconSize:[44,44],iconAnchor:[22,22]});
    }}).addTo(map) : null;
// Clustering recreates marker DOM after zooming; restore selection on the new elements.
map?.on('zoomend',()=>requestAnimationFrame(markSelection));
markerLayer?.on('animationend spiderfied',()=>requestAnimationFrame(markSelection));
map?.on('resize', () => {
    const popup = state.markers.get(state.selectedId)?.getPopup();
    if (popup?.isOpen()) popup.update();
});
// Filters/legend can wrap after fonts load. Size the desktop map from its actual
// position so source attribution stays visible instead of relying on a fixed offset.
function sizeMapToViewport() {
    if (matchMedia('(min-width: 961px)').matches) {
        const top = layout.getBoundingClientRect().top + scrollY;
        layout.style.setProperty('--map-available-height', Math.max(380, Math.floor(innerHeight - top - 12)) + 'px');
    } else layout.style.removeProperty('--map-available-height');
}
const shellSizing = new ResizeObserver(sizeMapToViewport);
for (const node of [byId('filters'), byId('mapPages'), document.querySelector('.map-status'), document.querySelector('.site-header')]) {
    if (node) shellSizing.observe(node);
}
new ResizeObserver(() => {
    // The tools and notices can change the canvas height without changing its geographic centre.
    if (hasVisibleMap()) requestAnimationFrame(() => map?.invalidateSize({animate: false}));
}).observe(mapCanvas);
addEventListener('resize', sizeMapToViewport);
document.fonts.ready.then(sizeMapToViewport);
let radiusCircle = null;
let baseLayer = null;
let baseRequest;

async function addBaseMap() {
    baseRequest?.abort();
    const request = new AbortController();
    baseRequest = request;
    baseLayer?.remove();
    baseLayer = null;
    const layer = byId('mapLayer').value;
    byId('layerNote').hidden = layer !== 'satellite';
    const paint = result => {
        if (baseRequest !== request) return;
        byId('mapLoading').hidden = result !== 'loading';
        byId('tileNotice').hidden = result === 'loading' || result === 'loaded';
        if (result === 'failed' || result === 'partial') {
            byId('tileMessage').textContent = result === 'failed'
                ? 'تعذّر تحميل الطبقة. ما زالت العلامات والقائمة تعملان.'
                : 'تعذّر تحميل بعض البلاطات. يمكنك إعادة المحاولة أو تبديل الطبقة.';
        }
    };
    paint('loading');
    if (layer !== 'arabic') {
        if (layer === 'satellite' && map.getZoom() > 9) map.setZoom(9);
        // Keep the error banner stable while panning. Hiding it for each tile batch would resize
        // the canvas and trigger another batch.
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

if (map) {
    byId('mapLayer').addEventListener('change', addBaseMap);
    byId('retryTiles').addEventListener('click', addBaseMap);
    QaryatiMapTools.mount(map, {fit: fitMarkers, reset: () => {
        state.pendingFit = false;
        map.closePopup();
        map.setView(INITIAL_VIEW.center, INITIAL_VIEW.zoom, {animate: false});
    }});
    addBaseMap();
} else {
    mapCanvas.append(element('p', 'تعذر تشغيل الخريطة. يمكنك استخدام قائمة التجمعات.', 'tile-notice'));
    byId('mapLoading').hidden = true;
    setView('list');
}

async function fetchJson(url, signal) {
    let response;
    try {
        response = await fetch(url, {signal});
    } catch (error) {
        if (error.name === 'AbortError') throw error;
        throw Error('تعذر الاتصال بالخادم. تحقق من اتصالك ثم حاول مرة أخرى.');
    }
    if (!response.ok) throw Error('حدث خطأ في الخادم أثناء جلب البيانات. حاول مرة أخرى.');
    return response.json();
}

function setStatus(text, isError = false) {
    status.textContent = text;
    status.classList.remove('visually-hidden');
    status.classList.toggle('error', isError);
    byId('retry').hidden = !isError;
}

function hasVisibleMap() {
    return Boolean(map) && byId('map').clientWidth > 0;
}

function fitMarkers() {
    if (!map || !state.markers.size) return;
    if (!hasVisibleMap()) { state.pendingFit = true; return; }
    state.pendingFit = false;
    const bounds = L.latLngBounds([...state.markers.values()].map(marker => marker.getLatLng()));
    map.fitBounds(bounds, {padding: [40, 40], maxZoom: FOCUS_ZOOM, animate:false});
}

function setView(view) {
    layout.dataset.view = view;
    byId('viewMap').setAttribute('aria-pressed', String(view === 'map'));
    byId('viewList').setAttribute('aria-pressed', String(view === 'list'));
    if (view === 'map' && map) {
        map.invalidateSize({animate: false});
        if (state.pendingFit) fitMarkers();
    }
}

function popupContent(village) {
    const node = element('div', '', 'map-popup');
    node.append(element('h2', village.nameAr));
    if (village.nameEn) {
        const english = element('p');
        const name = element('bdi', village.nameEn);
        name.lang = 'en';
        english.append(name);
        node.append(english);
    }
    const photo = Qaryati.localityPhoto(village);
    if (photo) {
        const picture = element('figure');
        const img = Object.assign(element('img'), {src: photo.src, alt: photo.alt, width: 1280, height: 850});
        const credit = element('a', 'CC BY 2.0');
        Object.assign(credit, {href: photo.creditUrl, target: '_blank', rel: 'noopener noreferrer'});
        const caption = element('figcaption', photo.attribution + ' · ');
        caption.append(credit);
        picture.append(img, caption);
        node.append(picture);
    }
    node.append(element('p', Qaryati.regionLabel(village)));
    node.append(element('p', Qaryati.localityTypeLabel(village.localityType) + ' · ' + Qaryati.historicalStatusLabel(village.historicalStatus)));
    node.append(element('span', 'موقع موثّق', 'pill verified'));
    const actions = element('div', '', 'actions');
    const link = element('a', 'الملف الكامل للتجمع', 'action-link');
    link.href = '/village.html?id=' + encodeURIComponent(village.id);
    const share = element('button', 'نسخ الرابط', 'outline');
    share.type = 'button';
    share.addEventListener('click', () => copyVillageLink(village.id, share));
    actions.append(link, share);
    node.append(actions);
    return node;
}

const localityGlyphs = {CITY: 'م', TOWN: 'ب', VILLAGE: 'ق', HAMLET: 'ص'};
const historicalStatuses = new Set(['HISTORICAL', 'DEPOPULATED', 'DESTROYED']);

function renderMarkers(villages) {
    state.markers.clear();
    if (!map) return;
    markerLayer.clearLayers();
    const points=[];
    for (const village of villages) {
        if (!verifiedLocation(village)) continue;
        const historical = historicalStatuses.has(village.historicalStatus);
        const hasGlyph = Object.hasOwn(localityGlyphs, village.localityType);
        const badge = element('span', hasGlyph ? localityGlyphs[village.localityType] : '؟', historical ? 'locality-marker historical' : 'locality-marker');
        badge.dataset.localityCount='1';
        if (hasGlyph) badge.dataset.type = village.localityType.toLowerCase();
        const icon=L.divIcon({html:badge,className:'locality-marker-icon',iconSize:[30,36],iconAnchor:[15,36],popupAnchor:[0,-36]});
        const marker = L.marker([village.latitude, village.longitude], {icon, title: village.nameAr + ' — ' +
            Qaryati.localityTypeLabel(village.localityType) + ' · ' + Qaryati.historicalStatusLabel(village.historicalStatus), alt: 'موقع ' + village.nameAr});
        // A DOM node keeps names out of Leaflet's HTML popup path.
        let preview;
        marker.bindPopup(source => {
            // Reserve room below the card for the popup tip and the selected pin.
            source.getPopup().options.maxHeight = Math.max(90, mapCanvas.clientHeight - 95);
            preview ??= popupContent(village);
            return preview;
        });
        // popupopen also covers opening a marker with the Enter key, which is not a click.
        marker.on('popupopen', () => { if (state.selectedId !== village.id) selectVillage(village.id, {focus: false}); });
        points.push(marker);
        state.markers.set(village.id, marker);
    }
    markerLayer.addLayers(points);
}

function verifiedLocation(village) { return Boolean(village?.locationAvailable && Qaryati.locationVerified(village)); }

function villageMapPath(id) {
    return '/map.html?village=' + encodeURIComponent(id);
}

async function copyVillageLink(id, button) {
    const url = new URL(villageMapPath(id), location.origin).href;
    try {
        await navigator.clipboard.writeText(url);
        Qaryati.toast('نُسخ رابط التجمع.');
    } catch {
        if (!button.isConnected || (button.id === 'shareVillage' && state.selectedId !== id)) return;
        let input = button.parentElement.querySelector('.map-share-url');
        if (!input) {
            input = element('input', '', 'map-share-url');
            input.dir = 'ltr';
            input.readOnly = true;
            input.setAttribute('aria-label', 'رابط التجمع للنسخ');
            button.parentElement.append(input);
        }
        input.value = url;
        input.focus();
        input.select();
    }
}

function renderList(villages) {
    const list = byId('villageList');
    list.replaceChildren();
    for (const village of villages) {
        const button = element('button', '', 'village-item');
        button.type = 'button';
        button.dataset.id = village.id;
        button.append(element('span', village.nameAr));
        const hint = verifiedLocation(village)
            ? element('small', Qaryati.regionLabel(village))
            : element('small', 'الموقع غير متوفر', 'no-location');
        button.append(hint);
        button.addEventListener('click', () => selectVillage(village.id));
        const item = element('li');
        item.append(button);
        list.append(item);
    }
}

function renderGovernorates(governorates) {
    if (state.governoratesLoaded) return;
    state.governoratesLoaded = true;
    const select = byId('governorate');
    for (const name of governorates) {
        const option = element('option', governorateLabel(name));
        option.value = name;
        select.append(option);
    }
}

function statusSummary(data) {
    if (!data.total) return 'لا توجد تجمعات مطابقة لبحثك.';
    const shown=data.villages.filter(verifiedLocation).length;
    const missing=data.villages.length-shown;
    if (!missing) return `عدد التجمعات بمواقع موثقة على الخريطة: ${shown}.`;
    if (!shown) return `عدد التجمعات: ${data.total}، ولا يتوفر موقع موثق لأي منها في الصفحة بعد.`;
    return `عدد التجمعات: ${data.total}، منها ${shown} بمواقع موثقة و${missing} بلا موقع موثق في هذه الصفحة (في القائمة فقط).`;
}

let mapOffset=0;
const MAP_PAGE_SIZE=1000;
async function loadVillages() {
    state.listRequest?.abort();
    const request = new AbortController();
    state.listRequest = request;
    const list = byId('villageList');
    list.setAttribute('aria-busy', 'true');
    setStatus('جارٍ تحميل التجمعات…');
    const params = new URLSearchParams({name: byId('search').value.trim(), governorate: byId('governorate').value});
    for (const key of ['localityType','historicalStatus']) params.set(key,byId(key).value);
    params.set('offset',String(mapOffset)); params.set('limit',String(MAP_PAGE_SIZE));
    try {
        const data = await fetchJson('/api/v1/villages/map?' + params, request.signal);
        renderGovernorates(data.governorates);
        state.mapTruncated=data.truncated || mapOffset>0;
        byId('mapPages').hidden=data.total<=MAP_PAGE_SIZE;
        byId('mapPrevious').disabled=mapOffset===0; byId('mapNext').disabled=!data.truncated;
        byId('mapPageInfo').textContent='صفحة '+(Math.floor(mapOffset/MAP_PAGE_SIZE)+1)+' من '+Math.max(1,Math.ceil(data.total/MAP_PAGE_SIZE));
        state.villages = new Map(data.villages.map(village => [village.id, village]));
        renderMarkers(data.villages);
        renderList(data.villages);
        const mapped = state.markers.size;
        byId('fitMap').disabled = mapped === 0;
        byId('statTotal').textContent = Qaryati.formatNumber(data.total);
        byId('statMapped').textContent = Qaryati.formatNumber(mapped);
        byId('statListOnly').textContent = Qaryati.formatNumber(data.villages.length - mapped);
        byId('mapStats').hidden = false;
        setStatus(statusSummary(data)+(data.truncated?' تعرض الخريطة '+data.limit+' نتيجة في الصفحة؛ استخدم التالي أو ضيّق البحث.':''));
        if (data.total && !data.truncated) status.classList.add('visually-hidden');
        fitMarkers();
        if (state.selectedId !== null) {
            if (state.villages.has(state.selectedId)) markSelection();
            else clearSelection();
        }
        return true;
    } catch (error) {
        if (error.name === 'AbortError') return false;
        // Previous results stay usable; the message and retry button explain the failure.
        setStatus(error.message, true);
        return false;
    } finally {
        if (state.listRequest === request) list.setAttribute('aria-busy', 'false');
    }
}

function setMarkerClass(className, ids) {
    for (const [id, marker] of state.markers) {
        marker.getElement()?.classList.toggle(className, ids.includes(id));
    }
}

function markSelection() {
    document.querySelectorAll('#villageList .village-item').forEach(button => {
        if (Number(button.dataset.id) === state.selectedId) button.setAttribute('aria-current', 'true');
        else button.removeAttribute('aria-current');
    });
    setMarkerClass('is-selected', [state.selectedId]);
    setMarkerClass('is-nearby', state.nearbyIds);
    state.markers.forEach((marker, id) => marker.setZIndexOffset(id === state.selectedId ? 1000 : 0));
}

function clearNearbyDrawing() {
    if (radiusCircle) radiusCircle.remove();
    radiusCircle = null;
    state.nearbyIds = [];
    setMarkerClass('is-nearby', []);
}

function clearSelection() {
    state.selectedId = null;
    state.nearbyRequest?.abort();
    clearNearbyDrawing();
    byId('details').hidden = true;
    markSelection();
    map?.closePopup();
    history.replaceState(null, '', '/map.html');
}

function safeHttpUrl(url) {
    try {
        const parsed = new URL(url);
        return ['https:', 'http:'].includes(parsed.protocol) ? parsed.href : null;
    } catch {
        return null;
    }
}

function renderLocation(village) {
    const location = byId('detailLocation');
    location.replaceChildren();
    if (!village.locationAvailable) {
        location.textContent = 'لم يتوفر موقع موثق لهذا التجمع بعد، لذلك لا تظهر على الخريطة ولا يمكن حساب التجمعات القريبة منها.';
        return;
    }
    const facts = byId('detailFacts');
    const coordinate = value => {
        const node = element('dd');
        node.append(element('span', Number(value).toFixed(6), 'ltr-value'));
        return node;
    };
    facts.append(element('dt', 'خط العرض'), coordinate(village.latitude), element('dt', 'خط الطول'), coordinate(village.longitude));
    location.className = 'location-note';
    const source = village.locationSource;
    if (!source) {
        location.textContent = 'لم يُسجَّل مصدر لهذه الإحداثيات.';
        return;
    }
    location.append('مصدر الموقع: ');
    const url = safeHttpUrl(source.url);
    if (url) {
        const link = element('a', source.title);
        link.dir = 'auto';
        link.href = url;
        link.target = '_blank';
        link.rel = 'noopener noreferrer';
        location.append(link);
    } else {
        location.append(source.title);
    }
    if (source.retrievedOn) {
        location.append(element('br'), 'تاريخ الاسترجاع: ', element('span', source.retrievedOn, 'ltr-value'));
    }
    location.append(element('br'), 'تمثل الإحداثيات نقطة مركز التجمع، لا حدودها.');
}

function renderDetails(village) {
    byId('detailName').textContent = village.nameAr;
    const facts = byId('detailFacts');
    facts.replaceChildren();
    if (village.nameEn) {
        const english = element('dd');
        english.append(element('span', village.nameEn, 'ltr-value'));
        facts.append(element('dt', 'الاسم الإنجليزي'), english);
    }
    facts.append(element('dt', 'المنطقة'), element('dd', Qaryati.regionLabel(village)),
        element('dt','نوع التجمع'),element('dd',Qaryati.localityTypeLabel(village.localityType)),
        element('dt','الحالة التاريخية'),element('dd',Qaryati.historicalStatusLabel(village.historicalStatus)));
    byId('detailLocation').className = '';
    renderLocation(village);
    byId('detailProfile').href = '/village.html?id=' + encodeURIComponent(village.id);
    byId('detailCompare').href = '/compare.html?a=' + encodeURIComponent(village.id);
    byId('detailFavorite').replaceChildren(Qaryati.favoriteButton(village));
    byId('detailProfile').parentElement.querySelector('.map-share-url')?.remove();
    byId('nearbySection').hidden = !verifiedLocation(village);
    byId('details').hidden = false;
}

function selectVillage(id, {focus = true} = {}) {
    const village = state.villages.get(id);
    if (!village) return;
    state.selectedId = id;
    state.nearbyRequest?.abort();
    clearNearbyDrawing();
    renderDetails(village);
    markSelection();
    history.replaceState(null, '', villageMapPath(id));
    if (verifiedLocation(village)) {
        if (focus) {
            // Settle the zoom before opening: clustering recreates marker DOM during zoom.
            setView('map');
            const marker = state.markers.get(id);
            if (marker) {
                map.setView(marker.getLatLng(), Math.max(map.getZoom(), FOCUS_ZOOM), {animate:false});
                // Reveal a clustered selection synchronously. A pending zoomToShowLayer
                // could otherwise restore an obsolete view after a filter changed.
                const visible=markerLayer.getVisibleParent(marker);
                if(visible && visible!==marker) visible.spiderfy();
                markSelection();marker.openPopup();
            }
        }
        loadNearby(village);
    } else {
        map?.closePopup();
    }
}

/** Opens a village that the active search may be hiding, such as a nearby result. */
async function openVillage(id) {
    if (!state.villages.has(id)) {
        // Search by the record's canonical name, so direct/nearby links also work beyond page 1.
        const profile=await Qaryati.fetchJson('/api/v1/villages/'+encodeURIComponent(id));
        byId('search').value = profile.nameAr;
        byId('governorate').value = '';
        for (const key of ['localityType','historicalStatus']) byId(key).value='';
        mapOffset=0;
        if (!await loadVillages()) return;
    }
    selectVillage(id);
    byId('details').scrollIntoView({block: 'nearest', behavior: reducedMotion ? 'auto' : 'smooth'});
}

function drawRadius(village, radiusKm, fit) {
    if (!map) return;
    if (radiusCircle) radiusCircle.remove();
    const olive = getComputedStyle(layout).getPropertyValue('--forest').trim();
    radiusCircle = L.circle([village.latitude, village.longitude], {radius: radiusKm * 1000, interactive: false, color: olive, weight: 1.5, fillOpacity: .06}).addTo(map);
    if (fit && hasVisibleMap()) map.fitBounds(radiusCircle.getBounds(), {animate: !reducedMotion});
}

async function loadNearby(village, {fit = false} = {}) {
    state.nearbyRequest?.abort();
    const request = new AbortController();
    state.nearbyRequest = request;
    const list = byId('nearbyList');
    const message = byId('nearbyStatus');
    const radiusKm = Number(byId('radius').value);
    list.replaceChildren();
    byId('nearbyRetry').hidden = true;
    message.textContent = 'جارٍ البحث عن التجمعات القريبة…';
    drawRadius(village, radiusKm, fit);
    try {
        const url = `/api/v1/villages/${encodeURIComponent(village.id)}/nearby?radiusKm=${radiusKm}`;
        const data = await fetchJson(url, request.signal);
        if (state.nearbyRequest !== request || state.selectedId !== village.id) return;
        message.textContent = data.villages.length
            ? 'مرتبة من الأقرب إلى الأبعد (مسافة خط مستقيم).'
            : `لا توجد تجمعات بمواقع موثقة ضمن ${distanceFormat.format(radiusKm)} كم.`;
        for (const nearby of data.villages) {
            const button = element('button', '', 'village-item');
            button.type = 'button';
            button.append(element('span', nearby.nameAr), element('small', distanceFormat.format(nearby.distanceKm) + ' كم'));
            button.addEventListener('click', () => openVillage(nearby.id));
            const item = element('li');
            item.append(button);
            list.append(item);
        }
        state.nearbyIds = data.villages.map(nearby => nearby.id);
        setMarkerClass('is-nearby', state.nearbyIds);
    } catch (error) {
        if (error.name === 'AbortError') return;
        message.textContent = error.message;
        byId('nearbyRetry').hidden = false;
    }
}

let searchTimer;
byId('toggleMapFilters').addEventListener('click', ({currentTarget}) => {
    const expanded = currentTarget.getAttribute('aria-expanded') !== 'true';
    currentTarget.setAttribute('aria-expanded', String(expanded));
    byId('mapAdvancedFilters').dataset.expanded = String(expanded);
});
byId('search').addEventListener('input', () => {
    mapOffset=0;
    clearTimeout(searchTimer);
    searchTimer = setTimeout(loadVillages, SEARCH_DELAY_MS);
});
byId('filters').addEventListener('submit', event => {
    event.preventDefault();
    clearTimeout(searchTimer);
    mapOffset=0;
    loadVillages();
});
for (const key of ['governorate','localityType','historicalStatus']) byId(key).addEventListener('change',()=>{mapOffset=0;loadVillages();});
byId('mapPrevious').addEventListener('click',()=>{mapOffset=Math.max(0,mapOffset-MAP_PAGE_SIZE);loadVillages();});
byId('mapNext').addEventListener('click',()=>{mapOffset+=MAP_PAGE_SIZE;loadVillages();});
byId('resetFilters').addEventListener('click', () => {
    clearTimeout(searchTimer);
    mapOffset=0;
    byId('search').value = '';
    byId('governorate').value = '';
    for (const key of ['localityType','historicalStatus']) byId(key).value='';
    loadVillages();
});
byId('retry').addEventListener('click', loadVillages);
byId('viewMap').addEventListener('click', () => setView('map'));
// Desktop only: gives the map the whole width. Selection, list and details keep their state.
byId('panelToggle').addEventListener('click', event => {
    const collapsed = layout.classList.toggle('panel-collapsed');
    event.currentTarget.setAttribute('aria-expanded', String(!collapsed));
    event.currentTarget.textContent = collapsed ? 'إظهار لوحة النتائج' : 'إخفاء لوحة النتائج';
    requestAnimationFrame(() => map?.invalidateSize({animate: false}));
});
byId('viewList').addEventListener('click', () => setView('list'));
byId('shareVillage').addEventListener('click', event => {
    if (state.selectedId !== null) copyVillageLink(state.selectedId, event.currentTarget);
});
byId('radius').addEventListener('change', () => {
    const village = state.villages.get(state.selectedId);
    if (verifiedLocation(village)) loadNearby(village, {fit: true});
});
byId('nearbyRetry').addEventListener('click', () => {
    const village = state.villages.get(state.selectedId);
    if (verifiedLocation(village)) loadNearby(village);
});

async function start() {
    const requested = new URLSearchParams(location.search).get('village');
    if (!await loadVillages() || requested === null) return;
    const id = /^[1-9]\d*$/.test(requested) ? Number(requested) : null;
    if (id !== null && state.villages.has(id)) selectVillage(id);
    else if (id!==null && state.mapTruncated) {
        try { await openVillage(id); } catch { setStatus('التجمع المطلوب غير موجود. يمكنك اختيار تجمع من القائمة.'); }
    } else if(id!==null) setStatus('التجمع المطلوب غير موجود. يمكنك اختيار تجمع من القائمة.');
    else setStatus('رقم التجمع غير صالح.');
}
start();
