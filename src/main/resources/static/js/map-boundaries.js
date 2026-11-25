'use strict';

window.QaryatiBoundaries = (() => {
    // PCBS census localities, 2017. Query only for a selected, source-backed centre.
    const source = 'https://services8.arcgis.com/x3OYmfTujNHGdoex/ArcGIS/rest/services/Dissmenation_layer/FeatureServer/0';
    const historical = new Set(['HISTORICAL', 'DEPOPULATED', 'DESTROYED']);
    const name = value => typeof value === 'string' ? value.normalize('NFC').trim() : '';

    function isPosition(point) {
        return Array.isArray(point) && point.length === 2
            && Number.isFinite(point[0]) && Math.abs(point[0]) <= 180
            && Number.isFinite(point[1]) && Math.abs(point[1]) <= 90;
    }

    function isPolygon(rings) {
        return Array.isArray(rings) && rings.length > 0 && rings.every(ring =>
            Array.isArray(ring) && ring.length >= 4 && ring.every(isPosition)
            && ring[0][0] === ring.at(-1)[0] && ring[0][1] === ring.at(-1)[1]);
    }

    function validGeometry(geometry) {
        if (geometry?.type === 'Polygon') return isPolygon(geometry.coordinates);
        return geometry?.type === 'MultiPolygon' && Array.isArray(geometry.coordinates)
            && geometry.coordinates.length > 0 && geometry.coordinates.every(isPolygon);
    }

    async function lookup(village, signal) {
        const arabic = name(village.nameAr);
        if (historical.has(village.historicalStatus) || !arabic) return null;
        const point = [Number(village.longitude), Number(village.latitude)];
        if (!isPosition(point)) return null;

        const params = new URLSearchParams({
            f: 'geojson', geometry: point.join(','), geometryType: 'esriGeometryPoint',
            inSR: '4326', outSR: '4326', spatialRel: 'esriSpatialRelIntersects',
            outFields: 'NAMEAR,NAMEEN', resultRecordCount: '8', returnGeometry: 'true'
        });
        const response = await fetch(source + '/query?' + params, {signal, credentials: 'omit'});
        if (!response.ok) return null;
        const data = await response.json();
        if (data.type !== 'FeatureCollection' || !Array.isArray(data.features) || data.features.length >= 8) return null;
        const english = name(village.nameEn).toLowerCase();
        const matches = data.features.filter(feature => name(feature?.properties?.NAMEAR) === arabic
            || (english && name(feature?.properties?.NAMEEN).toLowerCase() === english));
        if (matches.length !== 1 || !validGeometry(matches[0].geometry)) return null;
        return matches[0].geometry;
    }

    return {lookup, source};
})();
