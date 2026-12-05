'use strict';
/** The vector basemap shared by all Leaflet maps. */
window.QaryatiBasemap = (() => {
    const STYLE_URL = 'https://tiles.openfreemap.org/styles/liberty';
    const ATTRIBUTION = '<a href="https://openfreemap.org" target="_blank" rel="noopener noreferrer">OpenFreeMap</a> <a href="https://www.openmaptiles.org/" target="_blank" rel="noopener noreferrer">&copy; OpenMapTiles</a> Data from <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener noreferrer">OpenStreetMap</a>';
    // label_state: OSM's region label here is a contested political name.
    // POIs and minor streets: tiles cannot tell which ones lie inside a settlement, and a village map does not need them.
    const HIDDEN_LABEL_LAYERS = ['label_state', 'poi_r20', 'poi_r7', 'poi_r1', 'poi_transit', 'highway-name-path', 'highway-name-minor'];
    let rtlPlugin;
    const assets = new Map();

    function loadAsset(tag, attributes) {
        const url = attributes.src ?? attributes.href;
        if (!assets.has(url)) assets.set(url, new Promise((resolve, reject) => {
            const node = Object.assign(document.createElement(tag), attributes);
            node.onload = resolve;
            node.onerror = () => {
                assets.delete(url);
                node.remove();
                reject(new Error('Basemap asset unavailable'));
            };
            document.head.append(node);
        }));
        return assets.get(url);
    }

    async function loadVectorAssets() {
        await Promise.all([
            loadAsset('link', {rel: 'stylesheet', href: Qaryati.assetUrl('/css/vendor/maplibre/maplibre-gl.css')}),
            loadAsset('script', {src: Qaryati.assetUrl('/js/vendor/maplibre/maplibre-gl.js')})
        ]);
        await Promise.all([
            loadAsset('script', {src: Qaryati.assetUrl('/js/vendor/maplibre/leaflet-maplibre-gl.js')}),
            loadAsset('script', {src: Qaryati.assetUrl('/js/map-hidden-places.js')})
        ]);
    }

    /** Labels come from OSM's Arabic names. name:latin is the fallback, so raw local names never show. */
    const labelField = () => ['coalesce', ['get', 'name:' + QaryatiI18n.language], ['get', 'name:latin']];
    function useLocalizedLabels(style) {
        for (const layer of style.layers) {
            // HIDDEN_PLACE_NAMES comes from js/map-hidden-places.js. Tiles have no settlement tag to filter on.
            if (layer['source-layer'] === 'place') {
                layer.filter = ['all', layer.filter ?? true, ['match', ['get', 'name'], HIDDEN_PLACE_NAMES, false, true]];
            }
            const text = layer.layout?.['text-field'];
            if (!text || !JSON.stringify(text).includes('name')) continue;
            layer.layout['text-field'] = labelField();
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
        const style = useLocalizedLabels(await response.json());
        const names = style.layers.filter(layer => JSON.stringify(layer.layout?.['text-field'])?.includes('name:latin')).map(layer => layer.id);
        // The plugin may be registered once per page.
        rtlPlugin ??= maplibregl.setRTLTextPlugin(new URL(Qaryati.assetUrl('/js/vendor/maplibre/mapbox-gl-rtl-text.js'), location.href).href, true);
        await rtlPlugin;
        signal?.throwIfAborted();
        const layer = L.maplibreGL({style, attributionControl:false}).addTo(map);
        let failed = false;
        const baseMap = layer.getMaplibreMap();
        const updateLanguage = () => {
            if (!baseMap.getStyle()) return;
            for (const id of names) {
                if (baseMap.getLayer(id)) baseMap.setLayoutProperty(id, 'text-field', labelField());
            }
        };
        // Refresh labels in the active style. Replacing the Leaflet map would discard the viewport and selection.
        document.addEventListener('qaryati:languagechange', updateLanguage);
        baseMap.on('load', updateLanguage);
        baseMap.once('remove', () => document.removeEventListener('qaryati:languagechange', updateLanguage));
        baseMap.on('error', () => { failed = true; onTileError(); });
        baseMap.on('movestart', () => { failed = false; });
        baseMap.on('idle', () => onIdle(failed));
        return layer;
    }

    function attach(map, {notice, message, retry, loadedMessage = ''}) {
        let current, layer;
        map.attributionControl.addAttribution(ATTRIBUTION);
        function paint(result) {
            message.textContent = {
                loading: 'جارٍ تحميل الخريطة العربية…', loaded: loadedMessage,
                failed: 'تعذّر تحميل الخريطة العربية.', partial: 'تعذّر تحميل بعض تفاصيل الخريطة العربية.'
            }[result];
            notice.hidden = !message.textContent;
            retry.hidden = result === 'loading' || result === 'loaded';
        }
        async function load() {
            current?.abort();
            const request = current = new AbortController();
            layer?.remove();
            layer = null;
            paint('loading');
            const deadline = setTimeout(() => {
                if (current !== request) return;
                request.abort();
                paint('failed');
            }, 12000);
            request.signal.addEventListener('abort', () => clearTimeout(deadline), {once:true});
            function display(result) {
                if (current === request && !request.signal.aborted) paint(result);
            }
            try {
                await loadVectorAssets();
                request.signal.throwIfAborted();
                const next = await addVector(map, {signal:request.signal,
                    onTileError: () => display('partial'),
                    onIdle: failed => { clearTimeout(deadline); display(failed ? 'partial' : 'loaded'); }});
                if (current === request && !request.signal.aborted) layer = next;
                else next.remove();
            } catch {
                clearTimeout(deadline);
                display('failed');
            }
        }
        retry.addEventListener('click', () => void load());
        map.once('unload', () => current?.abort());
        void load();
        return {get layer() { return layer; }};
    }

    return {attach};
})();
