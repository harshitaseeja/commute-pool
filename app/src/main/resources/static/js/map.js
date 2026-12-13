// The map: where the rider starts and is going, the selected ride (walk, car, walk), a hovered
// ride's preview, and the car during a live trip. MapLibre GL (global maplibregl) drawing
// OpenFreeMap's Positron, retinted to the page's palette (ADR-0014): a quiet map, so the ride,
// the destination and the car are what the eye finds first.
//
// Methods may be called before the style has loaded: they record what to show, and sync() draws
// it once the map is ready (and again on every change).

const STYLE_URL = "https://tiles.openfreemap.org/styles/positron";
const BENGALURU = [77.63, 12.955];
const COLORS = { ride: "#1F5FD1", preview: "#7FA3E3", walk: "#5E626B" };
const EMPTY = { type: "FeatureCollection", features: [] };

/** Positron's layers recoloured: warm ground, soft parks and water, amber expressways, muted labels. */
const RETINT = {
    background: { "background-color": "#F4F3EE" },
    landuse_residential: { "fill-color": "#EFEEE7" },
    park: { "fill-color": "#D9E6CC", "fill-opacity": 1 },
    landcover_wood: { "fill-color": "#D9E6CC" },
    water: { "fill-color": "#C4DCE5" },
    waterway: { "line-color": "#C4DCE5" },
    building: { "fill-color": "#E5E2DA" },
    highway_path: { "line-color": "#FFFFFF" },
    highway_minor: { "line-color": "#FFFFFF" },
    highway_major_casing: { "line-color": "#DDD9CF" },
    highway_major_inner: { "line-color": "#FFFFFF" },
    highway_major_subtle: { "line-color": "#FFFFFF" },
    highway_motorway_casing: { "line-color": "#E3C690" },
    highway_motorway_inner: { "line-color": "#F5DFB8" },
    highway_motorway_subtle: { "line-color": "#F5DFB8" },
    highway_motorway_bridge_casing: { "line-color": "#E3C690" },
    highway_motorway_bridge_inner: { "line-color": "#F5DFB8" },
    tunnel_motorway_casing: { "line-color": "#E3C690" },
    tunnel_motorway_inner: { "line-color": "#F5DFB8" }
};

export class RideMap {
    constructor(element) {
        this.element = element;
        this.map = new maplibregl.Map({
            container: element, style: STYLE_URL, center: BENGALURU, zoom: 12,
            attributionControl: { compact: true }, dragRotate: false, pitchWithRotate: false
        });
        this.map.touchZoomRotate.disableRotation();
        this.map.addControl(new maplibregl.NavigationControl({ showCompass: false }), "top-right");
        this.loaded = false;
        this.shown = { ends: null, ride: null, preview: null, car: null };
        this.dom = { ends: [], labels: [], car: null };
        this.map.on("load", () => {
            this.retint();
            this.addLayers();
            this.loaded = true;
            this.sync();
        });
    }

    retint() {
        for (const [id, paint] of Object.entries(RETINT)) {
            if (this.map.getLayer(id)) {
                for (const [prop, value] of Object.entries(paint)) {
                    this.map.setPaintProperty(id, prop, value);
                }
            }
        }
        for (const layer of this.map.getStyle().layers) {
            if (layer.type === "symbol" && layer.paint?.["text-color"] !== undefined) {
                this.map.setPaintProperty(layer.id, "text-color", "#5E626B");
                this.map.setPaintProperty(layer.id, "text-halo-color", "#F4F3EE");
            }
        }
    }

    addLayers() {
        for (const id of ["walk", "preview", "ride", "stops"]) {
            this.map.addSource(id, { type: "geojson", data: EMPTY });
        }
        const round = { "line-cap": "round", "line-join": "round" };
        this.map.addLayer({ id: "walk", type: "line", source: "walk", layout: { "line-cap": "round" },
            paint: { "line-color": COLORS.walk, "line-width": 3.5, "line-dasharray": [0.4, 2] } });
        this.map.addLayer({ id: "preview", type: "line", source: "preview", layout: round,
            paint: { "line-color": COLORS.preview, "line-width": 5, "line-opacity": 0.9 } });
        this.map.addLayer({ id: "ride-casing", type: "line", source: "ride", layout: round,
            paint: { "line-color": "#FFFFFF", "line-width": 10 } });
        this.map.addLayer({ id: "ride", type: "line", source: "ride", layout: round,
            paint: { "line-color": COLORS.ride, "line-width": 6 } });
        this.map.addLayer({ id: "stops", type: "circle", source: "stops",
            paint: { "circle-radius": 7, "circle-color": "#FFFFFF", "circle-stroke-color": COLORS.ride, "circle-stroke-width": 4 } });
    }

    // ---- what the page asks for ----

    /**
     * A click on the map, or Enter while the map has focus (its centre: pan with the arrow keys
     * first), so a point can be set without a mouse.
     */
    onPick(handler) {
        this.map.on("click", e => handler({ lat: e.lngLat.lat, lon: e.lngLat.lng }));
        this.element.addEventListener("keydown", e => {
            if (e.key === "Enter" && this.element.classList.contains("picking")) {
                e.preventDefault();
                const c = this.map.getCenter();
                handler({ lat: c.lat, lon: c.lng });
            }
        });
    }

    setPicking(on) {
        this.element.classList.toggle("picking", on);
        if (on) {
            this.map.getCanvas().focus({ preventScroll: true });
        }
    }

    /** The start (black dot) and destination (orange square); each can be dragged to adjust it. */
    setEnds(start, destination, onDrag) {
        this.shown.ends = { start, destination, onDrag };
        this.syncEnds();
    }

    /** Fits the view to the start and destination, if both are set. */
    fitEnds(start, destination) {
        if (start && destination) {
            this.map.fitBounds(bounds([lngLat(start), lngLat(destination)]), { padding: this.padding(), duration: 600 });
        } else if (start || destination) {
            const p = start ?? destination;
            this.map.easeTo({ center: lngLat(p), zoom: Math.max(this.map.getZoom(), 14), duration: 600 });
        }
    }

    /**
     * The ride from {@code start} to {@code destination}: a dotted walk to the pickup, the road in
     * the car, a dotted line on to the destination, and labelled pickup and drop rings.
     * {@code path} is [[lat, lon], ...] as the polyline decodes.
     */
    showRide({ path, pickup, drop, pickupLabel, dropLabel }, start, destination, fit = true) {
        const road = path?.length ? path.map(([lat, lon]) => [lon, lat]) : [lngLat(pickup), lngLat(drop)];
        this.shown.ride = { road, pickup, drop, pickupLabel, dropLabel, start, destination };
        this.shown.preview = null;
        this.sync();
        if (fit) {
            const all = [...road, ...[start, destination].filter(Boolean).map(lngLat)];
            this.map.fitBounds(bounds(all), { padding: this.padding(), duration: 600 });
        }
    }

    clearRide() {
        this.shown.ride = null;
        this.sync();
    }

    clearAll() {
        this.shown = { ends: null, ride: null, preview: null, car: null };
        this.sync();
    }

    /** A lighter line for the ride under the pointer, without moving the map. */
    preview(path) {
        this.shown.preview = path?.length ? path.map(([lat, lon]) => [lon, lat]) : null;
        this.syncPreview();
    }

    clearPreview() {
        this.preview(null);
    }

    /** The car, with a chip saying how far away it is; moved, not redrawn, on each update. */
    showCar({ lat, lon, label }, follow = false) {
        this.shown.car = { lat, lon, label };
        this.syncCar();
        if (follow && !insideMargin(this.map.getBounds(), [lon, lat], 0.1)) {
            this.map.easeTo({ center: [lon, lat], duration: 800 });
        }
    }

    hideCar() {
        this.shown.car = null;
        this.syncCar();
    }

    // ---- drawing ----

    sync() {
        this.syncEnds();
        this.syncCar();
        this.syncPreview();
        if (!this.loaded) {
            return;
        }
        const r = this.shown.ride;
        this.map.getSource("ride").setData(r ? line(r.road) : EMPTY);
        this.map.getSource("stops").setData(r ? points([lngLat(r.pickup), lngLat(r.drop)]) : EMPTY);
        const walks = !r ? [] : [r.start && [lngLat(r.start), lngLat(r.pickup)], r.destination && [lngLat(r.drop), lngLat(r.destination)]];
        this.map.getSource("walk").setData({ type: "FeatureCollection", features: walks.filter(Boolean).map(line) });
        this.syncLabels(r);
    }

    syncPreview() {
        if (this.loaded) {
            this.map.getSource("preview").setData(this.shown.preview ? line(this.shown.preview) : EMPTY);
        }
    }

    syncEnds() {
        this.dom.ends.forEach(m => m.remove());
        this.dom.ends = [];
        const e = this.shown.ends;
        if (!e) {
            return;
        }
        for (const [field, place, cls, title] of [["from", e.start, "end-start", "Start"], ["to", e.destination, "end-dest", "Destination"]]) {
            if (!place) {
                continue;
            }
            const element = div(`end-marker ${cls}`);
            element.title = title;
            const marker = new maplibregl.Marker({ element, draggable: Boolean(e.onDrag) }).setLngLat(lngLat(place)).addTo(this.map);
            if (e.onDrag) {
                marker.on("dragend", () => {
                    const p = marker.getLngLat();
                    e.onDrag(field, { lat: p.lat, lon: p.lng });
                });
            }
            this.dom.ends.push(marker);
        }
    }

    /** Pickup and drop labels: DOM text beside each ring (textContent, never HTML). */
    syncLabels(r) {
        this.dom.labels.forEach(m => m.remove());
        this.dom.labels = [];
        if (!r) {
            return;
        }
        for (const [point, text] of [[r.pickup, r.pickupLabel], [r.drop, r.dropLabel]]) {
            if (text) {
                const element = div("stop-label", text);
                this.dom.labels.push(new maplibregl.Marker({ element, anchor: "left", offset: [14, 0] })
                    .setLngLat(lngLat(point)).addTo(this.map));
            }
        }
    }

    syncCar() {
        const car = this.shown.car;
        if (!car) {
            this.dom.car?.remove();
            this.dom.car = null;
            return;
        }
        if (!this.dom.car) {
            const element = div("car-marker");
            element.append(div("car-dot"), div("car-chip"));
            element.setAttribute("aria-hidden", "true");
            this.dom.car = new maplibregl.Marker({ element }).setLngLat([car.lon, car.lat]).addTo(this.map);
        } else {
            this.dom.car.setLngLat([car.lon, car.lat]);
        }
        this.dom.car.getElement().querySelector(".car-chip").textContent = car.label;
    }

    /** Room for the stop labels and the legend, but never so much that a narrow map has none left. */
    padding() {
        const { clientWidth: w, clientHeight: h } = this.element;
        const side = Math.min(150, w * 0.18);
        return { top: Math.min(90, h * 0.15), bottom: Math.min(70, h * 0.12), left: side, right: side };
    }
}

function lngLat(p) {
    return [p.lon, p.lat];
}

function bounds(coordinates) {
    return coordinates.reduce((b, c) => b.extend(c), new maplibregl.LngLatBounds(coordinates[0], coordinates[0]));
}

/** Whether a point is inside the box with a margin of {@code margin} of its size on each side. */
function insideMargin(box, [lon, lat], margin) {
    const [w, s] = box.getSouthWest().toArray();
    const [e, n] = box.getNorthEast().toArray();
    const dx = (e - w) * margin, dy = (n - s) * margin;
    return lon > w + dx && lon < e - dx && lat > s + dy && lat < n - dy;
}

function line(coordinates) {
    return { type: "Feature", properties: {}, geometry: { type: "LineString", coordinates } };
}

function points(coordinates) {
    return { type: "FeatureCollection",
        features: coordinates.map(c => ({ type: "Feature", properties: {}, geometry: { type: "Point", coordinates: c } })) };
}

function div(className, text) {
    const element = document.createElement("div");
    element.className = className;
    if (text) {
        element.textContent = text;
    }
    return element;
}
