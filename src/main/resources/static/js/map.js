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
const BASEMAP_STYLE_URL = 'https://tiles.openfreemap.org/styles/liberty';
const BASEMAP_ATTRIBUTION = '<a href="https://openfreemap.org" target="_blank" rel="noopener noreferrer">OpenFreeMap</a> <a href="https://www.openmaptiles.org/" target="_blank" rel="noopener noreferrer">&copy; OpenMapTiles</a> Data from <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener noreferrer">OpenStreetMap</a>';
// label_state: OSM's region label here is a contested political name.
// POIs and minor streets: tiles cannot tell which ones lie inside a settlement, and a village map does not need them.
const HIDDEN_LABEL_LAYERS = ['label_state', 'poi_r20', 'poi_r7', 'poi_r1', 'poi_transit', 'highway-name-path', 'highway-name-minor'];

const state = {villages: new Map(), markers: new Map(), selectedId: null, nearbyIds: [], listRequest: null, nearbyRequest: null, governoratesLoaded: false, pendingFit: false};
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)').matches;
const layout = byId('layout');
const status = byId('status');

const map = window.L ? L.map('map', {keyboard: true,maxZoom:18}).setView(INITIAL_VIEW.center, INITIAL_VIEW.zoom) : null;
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
// Filters/legend can wrap after fonts load. Size the desktop map from its actual
// position so source attribution stays visible instead of relying on a fixed offset.
function sizeMapToViewport() {
    if (matchMedia('(min-width: 961px)').matches) {
        const top=byId('map').getBoundingClientRect().top+scrollY;
        layout.style.setProperty('--map-available-height',Math.max(280,Math.floor(innerHeight-top-20))+'px');
    } else layout.style.removeProperty('--map-available-height');
    requestAnimationFrame(()=>map?.invalidateSize({pan:false}));
}
const mapSizing=new ResizeObserver(sizeMapToViewport);
for(const node of [byId('filters'),byId('localityLegend'),byId('mapPages'),document.querySelector('.map-status')]) if(node) mapSizing.observe(node);
addEventListener('resize',sizeMapToViewport);
document.fonts.ready.then(sizeMapToViewport);
let radiusCircle = null;
let baseLayer = null;

/** Labels come from OSM's Arabic names. name:latin is the fallback, so raw local names never show. */
function useArabicLabels(style) {
    for (const layer of style.layers) {
        // HIDDEN_PLACE_NAMES comes from js/map-hidden-places.js. Tiles have no settlement tag to filter on.
        if (layer['source-layer'] === 'place') {
            layer.filter = ['all', layer.filter ?? true, ['match', ['get', 'name'], HIDDEN_PLACE_NAMES, false, true]];
        }
        const text = layer.layout?.['text-field'];
        if (!text || !JSON.stringify(text).includes('name')) continue;
        layer.layout['text-field'] = ['coalesce', ['get', 'name:ar'], ['get', 'name:latin']];
        // Letter spacing would break the joined Arabic letters apart.
        layer.layout['text-letter-spacing'] = 0;
        if (HIDDEN_LABEL_LAYERS.includes(layer.id)) layer.layout.visibility = 'none';
    }
    return style;
}

async function addBaseMap() {
    const notice = byId('tileNotice');
    try {
        const response = await fetch(BASEMAP_STYLE_URL);
        if (!response.ok) throw Error('Base map style unavailable');
        const style = useArabicLabels(await response.json());
        await maplibregl.setRTLTextPlugin(new URL('/js/vendor/maplibre/mapbox-gl-rtl-text.js', location.href).href, true);
        baseLayer = L.maplibreGL({style, attribution: BASEMAP_ATTRIBUTION}).addTo(map);
        let failed = false;
        const baseMap = baseLayer.getMaplibreMap();
        baseMap.on('error', () => { failed = true; notice.hidden = false; byId('mapLoading').hidden = true; });
        baseMap.on('movestart', () => { failed = false; });
        baseMap.on('idle', () => { notice.hidden = !failed; byId('mapLoading').hidden = true; });
    } catch {
        // Covers an unreachable style and browsers without WebGL. Markers and the list keep working.
        notice.hidden = false;
        byId('mapLoading').hidden = true;
    }
}

if (map) addBaseMap();
else { byId('map').append(element('p', 'تعذر تشغيل الخريطة. يمكنك استخدام قائمة التجمعات.', 'tile-notice')); byId('mapLoading').hidden = true; }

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
        map.invalidateSize({pan: false});
        if (state.pendingFit) fitMarkers();
    }
}

function popupContent(village) {
    const node = element('div');
    node.append(element('h2', village.nameAr));
    if (village.nameEn) {
        const english = element('p', village.nameEn);
        english.dir = 'ltr';
        english.style.textAlign = 'right';
        node.append(english);
    }
    node.append(element('p', Qaryati.regionLabel(village)));
    node.append(element('p',Qaryati.localityTypeLabel(village.localityType)+' · '+Qaryati.historicalStatusLabel(village.historicalStatus)));
    const link = element('a', 'الملف الكامل للتجمع', 'action-link');
    link.href = village.profileUrl;
    node.append(link);
    return node;
}

function renderMarkers(villages) {
    state.markers.clear();
    if (!map) return;
    markerLayer.clearLayers();
    const points=[];
    for (const village of villages) {
        if (!verifiedLocation(village)) continue;
        const historical=['HISTORICAL','DEPOPULATED','DESTROYED'].includes(village.historicalStatus);
        const glyph=historical?'ت':({CITY:'م',TOWN:'ب',VILLAGE:'ق',HAMLET:'ص'}[village.localityType] || '؟');
        const badge=element('span',glyph,'locality-marker '+(historical?'historical':''));
        badge.dataset.localityCount='1';
        const icon=L.divIcon({html:badge,className:'locality-marker-icon',iconSize:[30,36],iconAnchor:[15,36],popupAnchor:[0,-36]});
        const marker = L.marker([village.latitude, village.longitude], {icon,title: village.nameAr+' — '+Qaryati.localityTypeLabel(village.localityType), alt: 'موقع ' + village.nameAr});
        // A DOM node keeps names out of Leaflet's HTML popup path.
        marker.bindPopup(() => popupContent(village));
        // popupopen also covers opening a marker with the Enter key, which is not a click.
        marker.on('popupopen', () => { if (state.selectedId !== village.id) selectVillage(village.id, {focus: false}); });
        points.push(marker);
        state.markers.set(village.id, marker);
    }
    markerLayer.addLayers(points);
}

function verifiedLocation(village) { return Boolean(village?.locationAvailable && Qaryati.locationVerified(village)); }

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
        setStatus(statusSummary(data)+(data.truncated?' تعرض الخريطة '+data.limit+' نتيجة في الصفحة؛ استخدم التالي أو ضيّق البحث.':''));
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
    byId('detailProfile').href = village.profileUrl;
    byId('detailCompare').href = '/compare.html?a=' + encodeURIComponent(village.id);
    byId('detailFavorite').replaceChildren(Qaryati.favoriteButton(village));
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
    history.replaceState(null, '', '/map.html?village=' + encodeURIComponent(id));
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
    radiusCircle = L.circle([village.latitude, village.longitude], {radius: radiusKm * 1000, interactive: false, color: '#125a47', weight: 1.5, fillOpacity: .06}).addTo(map);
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
        if (state.selectedId !== village.id) return;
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
byId('viewList').addEventListener('click', () => setView('list'));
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
