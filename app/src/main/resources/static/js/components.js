// Pieces several panels share: the place box, the ride bar, the itinerary, the PIN and the
// live trip's steps. Each returns a DOM node; none keeps state beyond its own element.
import { h, icon } from "./dom.js";
import { clock } from "./format.js";
import { itinerary, legShares } from "./offers.js";
import { matchRanges, searchPlaces } from "./places.js";
import { STEPS } from "./live-view.js";

let ids = 0;

/**
 * A place box: type to get suggestions from the place list (an ARIA combobox), or pick "Set on
 * the map instead". Arrow keys move, Enter picks, Escape closes.
 *
 * @param o {{field:string, label:string, place:object|null, places:function():object[], onPick:function,
 *             onClear:function, onMapPick:function}}
 */
export function placeBox(o) {
    const listId = `places-${++ids}`;
    const input = h("input", {
        type: "text", role: "combobox", "aria-autocomplete": "list", "aria-expanded": "false", "aria-label": o.label,
        "aria-controls": listId, autocomplete: "off", spellcheck: "false", id: `${listId}-input`,
        placeholder: o.field === "from" ? "Where do you start?" : "Where are you going?",
        value: o.place?.name ?? ""
    });
    const list = h("ul", { role: "listbox", id: listId, class: "suggestions", hidden: true, "aria-label": `${o.label} suggestions` });
    let options = [];
    let active = -1;

    const close = () => {
        list.hidden = true;
        input.setAttribute("aria-expanded", "false");
        input.removeAttribute("aria-activedescendant");
        active = -1;
    };
    const choose = i => {
        const choice = options[i];
        close();
        if (choice === "map") {
            o.onMapPick();
        } else if (choice) {
            input.value = choice.name;
            o.place = { name: choice.name, lat: choice.lat, lon: choice.lon, kind: choice.kind };
            o.onPick(o.place);
        }
    };
    const highlight = i => {
        active = i;
        [...list.children].forEach((li, j) => li.setAttribute("aria-selected", String(j === i)));
        if (i >= 0) {
            input.setAttribute("aria-activedescendant", list.children[i].id);
            list.children[i].scrollIntoView({ block: "nearest" });
        }
    };
    const open = () => {
        const found = searchPlaces(o.places(), input.value);
        options = [...found, "map"];
        list.replaceChildren(...options.map((p, i) => suggestion(p, i, listId, input.value, () => choose(i))));
        list.hidden = false;
        input.setAttribute("aria-expanded", "true");
        highlight(found.length ? 0 : -1);
    };

    input.addEventListener("input", () => {
        // Typing over a chosen place un-chooses it: the search must never use a place the box no
        // longer shows.
        if (o.place && input.value !== o.place.name) {
            o.place = null;
            o.onClear();
        }
        open();
    });
    input.addEventListener("focus", () => { if (input.value.length >= 2 && !o.place) open(); });
    input.addEventListener("blur", () => setTimeout(close, 120));
    input.addEventListener("keydown", e => {
        if (e.key === "ArrowDown") {
            e.preventDefault();
            if (list.hidden) open(); else highlight(Math.min(active + 1, options.length - 1));
        } else if (e.key === "ArrowUp") {
            e.preventDefault();
            if (!list.hidden) highlight(Math.max(active - 1, 0));
        } else if (e.key === "Enter" && !list.hidden && active >= 0) {
            e.preventDefault();
            choose(active);
        } else if (e.key === "Escape") {
            close();
        }
    });

    const marker = h("span", { class: o.field === "from" ? "dot dot-start" : "dot dot-dest", "aria-hidden": "true" });
    return h("div", { class: "place-box" },
        h("label", { class: "place-field", for: `${listId}-input` }, marker, h("span", { class: "place-label" }, o.label), input),
        list);
}

function suggestion(place, i, listId, query, onChoose) {
    const attrs = { role: "option", id: `${listId}-${i}`, "aria-selected": "false",
        onMousedown: e => e.preventDefault(), onClick: onChoose };
    if (place === "map") {
        return h("li", { ...attrs, class: "suggestion suggestion-map" }, icon("target"), "Set on the map instead");
    }
    return h("li", { ...attrs, class: "suggestion" }, icon("pin"),
        h("span", { class: "suggestion-text" }, highlighted(place.name, query), h("small", {}, place.kind)));
}

function highlighted(name, query) {
    const parts = [];
    let at = 0;
    for (const [start, end] of matchRanges(name, query)) {
        parts.push(name.slice(at, start), h("b", {}, name.slice(start, end)));
        at = end;
    }
    parts.push(name.slice(at));
    return h("span", {}, parts);
}

/** The walk / car / walk bar on each card. */
export function legBar(offer, selected) {
    const share = legShares(offer);
    return h("div", { class: "leg-bar", "aria-hidden": "true" },
        h("span", { class: "leg-walk", style: { flexGrow: share.walk } }),
        h("span", { class: selected ? "leg-ride selected" : "leg-ride", style: { flexGrow: share.ride } }),
        h("span", { class: "leg-walk", style: { flexGrow: share.after } }));
}

export function matchBadge(percent) {
    return h("span", { class: "badge badge-good" }, `${percent}% match`);
}

/** The trip as a vertical timeline: leave, pickup, drop, arrive (design: B's itinerary). */
export function itineraryList(offer, fromName, toName) {
    const steps = itinerary(offer, fromName ?? "your start", toName ?? "your destination");
    return h("ol", { class: "itinerary" }, steps.map((s, i) => {
        const next = steps[i + 1];
        const line = !next ? null : (s.kind === "pickup" ? "line-ride" : "line-walk");
        return h("li", { class: `step step-${s.kind}` },
            h("span", { class: s.kind === "pickup" || s.kind === "drop" ? "step-time strong" : "step-time" }, s.time ? clock(s.time) : ""),
            h("span", { class: "step-rail", "aria-hidden": "true" }, h("span", { class: `step-mark mark-${s.kind}` }), line && h("span", { class: line })),
            h("span", { class: "step-text" },
                s.kind === "pickup" || s.kind === "drop" ? h("b", {}, s.title) : s.title,
                s.detail && h("span", { class: "muted" }, s.detail)));
    }));
}

/** The PIN, digit by digit, big enough to read out to a driver. */
export function pinBlock(pin, compact = false) {
    return h("div", { class: compact ? "pin-block compact" : "pin-block" },
        h("span", { class: "pin-label" }, "Your PIN · tell the driver when you get in"),
        h("div", { class: "pin-digits", role: "img", "aria-label": `PIN ${[...pin].join(" ")}` },
            [...pin].map(d => h("span", { class: "pin-digit", "aria-hidden": "true" }, d))));
}

/** Driver started → On the way → Arriving → On board → Dropped, with the current step marked. */
export function stepper(current) {
    return h("ol", { class: "stepper", "aria-label": "Trip progress" }, STEPS.map((label, i) => {
        const state = i < current ? "done" : i === current ? "now" : "todo";
        return h("li", { class: `stepper-step ${state}`, "aria-current": state === "now" ? "step" : null },
            h("span", { class: "stepper-dot", "aria-hidden": "true" }, state === "done" ? icon("check", 12) : null),
            h("span", {}, label));
    }));
}

/** A short status card: kicker, title, text, then any actions. */
export function stateCard({ tone = "neutral", kicker, title, text, actions = [] }) {
    return h("section", { class: `state-card tone-${tone}` },
        kicker && h("span", { class: `badge badge-${tone}` }, kicker),
        h("h2", {}, title),
        text && h("p", {}, text),
        actions.length ? h("div", { class: "actions" }, actions) : null);
}
