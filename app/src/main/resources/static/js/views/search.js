// "Find a ride": where from, where to, when, how far to walk, how many seats.
import { h, icon } from "../dom.js";
import { placeBox } from "../components.js";
import { radiusLabel } from "../format.js";

export const WALK_OPTIONS = [500, 750, 1000, 1500, 2000];
const SEAT_OPTIONS = [1, 2, 3, 4];

/** The search form: places, leave time, walk and seats. */
export function searchForm(app) {
    const s = app.state;
    return h("form", { class: "search-card", onSubmit: e => { e.preventDefault(); app.search(); } },
        h("div", { class: "places" },
            placeBox({ field: "from", label: "From", place: s.from, places: () => app.places,
                onPick: p => app.setPlace("from", p), onClear: () => app.placeCleared("from"),
                onMapPick: () => app.pickOnMap("from") }),
            h("button", { type: "button", class: "swap", "aria-label": "Swap start and destination",
                disabled: !(s.from || s.to), onClick: () => app.swapPlaces() }, icon("swap")),
            placeBox({ field: "to", label: "To", place: s.to, places: () => app.places,
                onPick: p => app.setPlace("to", p), onClear: () => app.placeCleared("to"),
                onMapPick: () => app.pickOnMap("to") })),
        h("div", { class: "options" },
            h("label", { class: "option" }, h("span", {}, "Leave at"),
                h("input", { type: "datetime-local", value: s.leaveLocal, required: true, "aria-label": "Leave at (Bengaluru time)",
                    onChange: e => app.setOption("leaveLocal", e.target.value) })),
            h("label", { class: "option" }, h("span", {}, "Walk up to"),
                select("Walk up to", WALK_OPTIONS.map(m => [m, radiusLabel(m)]), s.radius,
                    v => app.setOption("radius", Number(v)))),
            h("label", { class: "option" }, h("span", {}, "Seats"),
                select("Seats", SEAT_OPTIONS.map(n => [n, String(n)]), s.seats, v => app.setOption("seats", Number(v))))),
        h("button", { type: "submit", class: "button primary dark", disabled: !app.canSearch() }, "Find rides"));
}

function select(label, options, value, onChange) {
    return h("select", { "aria-label": label, onChange: e => onChange(e.target.value) },
        options.map(([v, text]) => h("option", { value: v, selected: v === value }, text)));
}

export function searchView(app) {
    return h("div", { class: "view" },
        searchForm(app),
        app.state.pickingField && h("p", { class: "notice" }, icon("target"),
            `Click the map to set ${app.state.pickingField === "from" ? "where you start" : "where you're going"}, ` +
            "or move the map with the arrow keys and press Enter. Esc cancels."),
        h("section", { class: "intro" },
            h("h1", {}, "Share a ride with someone already going your way."),
            h("p", {}, "Drivers publish their daily commute. You walk a few minutes to where their route passes you, " +
                "ride with them, and get dropped close to where you're going."),
            h("p", { class: "demo-note" }, "Demo: the drivers are simulated Bengaluru commuters, and every trip is for tomorrow. " +
                "Try Koramangala to Electronics City at 08:30.")));
}
