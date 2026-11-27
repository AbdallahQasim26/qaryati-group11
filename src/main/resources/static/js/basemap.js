'use strict';
/**
 * Leaflet basemaps shared by the explorer and village profiles. WebGL is loaded
 * only when the Arabic vector layer is requested.
 */
window.QaryatiBasemap = (() => {
    const STYLE_URL = 'https://tiles.openfreemap.org/styles/liberty';
    const OSM_CREDIT = '&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener noreferrer">OpenStreetMap contributors</a>';
    const rasterSources = {
        streets: {url: 'https://tile.openstreetmap.org/{z}/{x}/{y}.png', nativeZoom: 19, attribution: OSM_CREDIT},
        terrain: {url: 'https://tile.openmaps.fr/opentopomap/{z}/{x}/{y}.png', nativeZoom: 17,
            attribution: OSM_CREDIT + ' · SRTM · <a href="https://openmaps.fr/about-openmaps.fr.html" target="_blank" rel="noopener noreferrer">OpenTopoMap / Openmaps.fr</a> (CC BY-SA)'},
        satellite: {url: 'https://gibs.earthdata.nasa.gov/wmts/epsg3857/best/BlueMarble_ShadedRelief_Bathymetry/default/GoogleMapsCompatible_Level8/{z}/{y}/{x}.jpeg',
            nativeZoom: 8, attribution: '<a href="https://earthdata.nasa.gov/gibs" target="_blank" rel="noopener noreferrer">NASA EOSDIS GIBS / Blue Marble</a>'}
    };
    const ATTRIBUTION = '<a href="https://openfreemap.org" target="_blank" rel="noopener noreferrer">OpenFreeMap</a> <a href="https://www.openmaptiles.org/" target="_blank" rel="noopener noreferrer">&copy; OpenMapTiles</a> Data from <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener noreferrer">OpenStreetMap</a>';
    // label_state: OSM's region label here is a contested political name.
    // POIs and minor streets: tiles cannot tell which ones lie inside a settlement, and a village map does not need them.
    const HIDDEN_LABEL_LAYERS = ['label_state', 'poi_r20', 'poi_r7', 'poi_r1', 'poi_transit', 'highway-name-path', 'highway-name-minor'];
    let rtlPlugin;
    let vectorAssets;

    function addRaster(map, key, {onResult = () => {}} = {}) {
        const source = rasterSources[key];
        const layer = L.tileLayer(source.url, {maxNativeZoom: source.nativeZoom, maxZoom: 18,
            attribution: source.attribution, referrerPolicy: 'strict-origin-when-cross-origin'});
        let successes = 0, failures = 0, timer;
        layer.on('loading', () => {
            successes = failures = 0;
            clearTimeout(timer);
            timer = setTimeout(() => onResult(successes > 0 ? 'partial' : 'failed'), 10000);
        });
        layer.on('tileload', () => { successes++; });
        layer.on('tileerror', () => { failures++; });
        layer.on('load', () => {
            clearTimeout(timer);
            onResult(failures ? (successes || layer.getContainer()?.querySelector('.leaflet-tile-loaded') ? 'partial' : 'failed') : 'loaded');
        });
        layer.on('remove', () => clearTimeout(timer));
        return layer.addTo(map);
    }

    function loadAsset(tag, attributes) {
        return new Promise((resolve, reject) => {
            const node = Object.assign(document.createElement(tag), attributes);
            node.onload = resolve;
            node.onerror = reject;
            document.head.append(node);
        });
    }

    function loadVectorAssets() {
        vectorAssets ??= (async () => {
            await Promise.all([
                loadAsset('link', {rel: 'stylesheet', href: '/css/vendor/maplibre/maplibre-gl.css'}),
                loadAsset('script', {src: '/js/vendor/maplibre/maplibre-gl.js'})
            ]);
            await Promise.all([
                loadAsset('script', {src: '/js/vendor/maplibre/leaflet-maplibre-gl.js'}),
                loadAsset('script', {src: '/js/map-hidden-places.js'})
            ]);
        })();
        return vectorAssets;
    }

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

    /**
     * Adds the base map under a Leaflet map. Rejects when the style is unreachable or WebGL is
     * missing; onTileError and onIdle report tile problems afterwards. Markers never depend on it.
     */
    async function addVector(map, {signal, onTileError = () => {}, onIdle = () => {}} = {}) {
        const response = await fetch(STYLE_URL, {signal});
        if (!response.ok) throw Error('Base map style unavailable');
        const style = useArabicLabels(await response.json());
        // The plugin may be registered once per page.
        rtlPlugin ??= maplibregl.setRTLTextPlugin(new URL('/js/vendor/maplibre/mapbox-gl-rtl-text.js', location.href).href, true);
        await rtlPlugin;
        signal?.throwIfAborted();
        const layer = L.maplibreGL({style, attribution: ATTRIBUTION}).addTo(map);
        let failed = false;
        const baseMap = layer.getMaplibreMap();
        baseMap.on('error', () => { failed = true; onTileError(); });
        baseMap.on('movestart', () => { failed = false; });
        baseMap.on('idle', () => onIdle(failed));
        return layer;
    }

    return {addRaster, loadVectorAssets, addVector};
})();
