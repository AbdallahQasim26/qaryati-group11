'use strict';
/**
 * The Arabic base map shared by the map page and village profiles. Needs Leaflet, MapLibre,
 * leaflet-maplibre-gl and js/map-hidden-places.js loaded first.
 */
window.QaryatiBasemap = (() => {
    const STYLE_URL = 'https://tiles.openfreemap.org/styles/liberty';
    const ATTRIBUTION = '<a href="https://openfreemap.org" target="_blank" rel="noopener noreferrer">OpenFreeMap</a> <a href="https://www.openmaptiles.org/" target="_blank" rel="noopener noreferrer">&copy; OpenMapTiles</a> Data from <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener noreferrer">OpenStreetMap</a>';
    // label_state: OSM's region label here is a contested political name.
    // POIs and minor streets: tiles cannot tell which ones lie inside a settlement, and a village map does not need them.
    const HIDDEN_LABEL_LAYERS = ['label_state', 'poi_r20', 'poi_r7', 'poi_r1', 'poi_transit', 'highway-name-path', 'highway-name-minor'];
    let rtlPlugin;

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
    async function add(map, {onTileError = () => {}, onIdle = () => {}} = {}) {
        const response = await fetch(STYLE_URL);
        if (!response.ok) throw Error('Base map style unavailable');
        const style = useArabicLabels(await response.json());
        // The plugin may be registered once per page.
        rtlPlugin ??= maplibregl.setRTLTextPlugin(new URL('/js/vendor/maplibre/mapbox-gl-rtl-text.js', location.href).href, true);
        await rtlPlugin;
        const layer = L.maplibreGL({style, attribution: ATTRIBUTION}).addTo(map);
        let failed = false;
        const baseMap = layer.getMaplibreMap();
        baseMap.on('error', () => { failed = true; onTileError(); });
        baseMap.on('movestart', () => { failed = false; });
        baseMap.on('idle', () => onIdle(failed));
        return layer;
    }

    return {add, useArabicLabels};
})();
