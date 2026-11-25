'use strict';

window.QaryatiMapTools = (() => {
    function mount(map, {fit, reset}) {
        const get = id => document.getElementById(id);
        const frame = get('mapFrame');
        const status = get('toolStatus');
        const message = text => { status.textContent = text; status.hidden = !text; };
        get('fitMap').addEventListener('click', fit);
        get('resetView').addEventListener('click', reset);

        const fullscreen = get('fullscreenMap');
        const expanded = () => document.fullscreenElement === frame || frame.classList.contains('is-expanded');
        const updateFullscreen = () => {
            fullscreen.setAttribute('aria-pressed', String(expanded()));
            fullscreen.textContent = expanded() ? 'إنهاء ملء الشاشة' : 'ملء الشاشة';
            requestAnimationFrame(() => map.invalidateSize({animate: false}));
        };
        fullscreen.addEventListener('click', async () => {
            if (document.fullscreenElement === frame) await document.exitFullscreen();
            else if (frame.classList.contains('is-expanded')) frame.classList.remove('is-expanded');
            else {
                try { await frame.requestFullscreen(); }
                catch { frame.classList.add('is-expanded'); }
            }
            updateFullscreen();
        });
        document.addEventListener('fullscreenchange', updateFullscreen);
        document.addEventListener('keydown', event => {
            if (!frame.classList.contains('is-expanded')) return;
            if (event.key === 'Escape') {
                frame.classList.remove('is-expanded');
                updateFullscreen();
                fullscreen.focus();
            }
            if (event.key !== 'Tab') return;
            const focusable = [...frame.querySelectorAll('a[href], button:not(:disabled), select, summary, [tabindex="0"]')]
                .filter(node => node.getClientRects().length && node.tabIndex >= 0);
            const first = focusable[0], last = focusable.at(-1);
            if (document.activeElement !== (event.shiftKey ? first : last)) return;
            event.preventDefault();
            (event.shiftKey ? last : first)?.focus();
        });

        const measure = get('measureMap');
        const measurePanel = get('measurePanel');
        const measureStatus = get('measureStatus');
        const distance = new Intl.NumberFormat('ar-u-nu-latn', {maximumFractionDigits: 2});
        const drawing = L.layerGroup().addTo(map);
        const points = [];
        const colors = getComputedStyle(frame);
        const clay = colors.getPropertyValue('--terracotta').trim();
        const olive = colors.getPropertyValue('--forest').trim();
        const firstPoint = 'اختر نقطة البداية من الخريطة، أو اعتمد مركزها.';
        function addPoint(point) {
            if (measurePanel.hidden) return;
            if (points.length === 2) { points.length = 0; drawing.clearLayers(); }
            points.push(point);
            L.circleMarker(point, {radius: 6, fillColor: clay, fillOpacity: 1, color: '#fff', weight: 2, interactive: false}).addTo(drawing);
            if (points.length === 1) {
                measureStatus.textContent = 'اختر نقطة النهاية.';
                return;
            }
            L.polyline(points, {color: clay, weight: 3, dashArray: '7 5', interactive: false}).addTo(drawing);
            const metres = map.distance(points[0], points[1]);
            const formatted = metres >= 1000 ? distance.format(metres / 1000) + ' كم' : distance.format(metres) + ' م';
            measureStatus.textContent = `المسافة بخط مستقيم: ${formatted}. اختر نقطة لبدء قياس جديد.`;
        }
        measure.addEventListener('click', () => {
            const active = measurePanel.hidden;
            measurePanel.hidden = !active;
            measure.setAttribute('aria-pressed', String(active));
            frame.classList.toggle('is-measuring', active);
            points.length = 0;
            drawing.clearLayers();
            measureStatus.textContent = active ? firstPoint : '';
        });
        map.on('click', event => addPoint(event.latlng));
        get('measurePoint').addEventListener('click', () => addPoint(map.getCenter()));

        const locate = get('locateMap');
        let userPosition;
        locate.addEventListener('click', () => {
            if (userPosition) {
                userPosition.remove();
                userPosition = null;
                locate.setAttribute('aria-pressed', 'false');
                locate.textContent = 'موقعي';
                message('أُخفي موقعك من الخريطة.');
                return;
            }
            if (!isSecureContext || !navigator.geolocation) {
                message('تحديد الموقع يحتاج إلى متصفح يدعمه واتصال آمن.');
                return;
            }
            locate.disabled = true;
            message('بانتظار إذن المتصفح لتحديد موقعك…');
            navigator.geolocation.getCurrentPosition(({coords}) => {
                locate.disabled = false;
                const point = [coords.latitude, coords.longitude];
                const marker = L.circleMarker(point, {radius: 8, color: '#fff', weight: 3, fillColor: olive, fillOpacity: 1});
                marker.bindTooltip('موقعي');
                const accuracy = L.circle(point, {radius: coords.accuracy, color: olive, fillOpacity: .1, interactive: false});
                userPosition = L.layerGroup([accuracy, marker]).addTo(map);
                map.setView(point, 12, {animate: false});
                locate.setAttribute('aria-pressed', 'true');
                locate.textContent = 'إخفاء موقعي';
                message('ظهر موقعك التقريبي على الخريطة. يمكنك إخفاؤه من زر موقعي.');
            }, error => {
                locate.disabled = false;
                message(error.code === 1 ? 'لم يُمنح إذن الموقع.' : 'تعذر تحديد موقعك. حاول مرة أخرى.');
            }, {timeout: 10000});
        });
    }

    return {mount};
})();
