// A trip, live: how far the car is, the trip's steps, the walk to the pickup and the PIN.
import { h, icon } from "../dom.js";
import { pinBlock, stepper, stateCard } from "../components.js";
import { walkingDirectionsUrl } from "../live-view.js";

export function liveView(app) {
    const live = app.state.live;
    const v = live.view;
    const b = live.booking;
    return h("div", { class: "view live" },
        h("button", { type: "button", class: "link-button", onClick: () => app.stopWatching() }, icon("back"), "My trips"),
        live.replay && h("p", { class: "replay-banner" }, icon("play", 16), "Replay at 10× · times are the replay's"),
        connection(live.connection),
        live.error ? stateCard({ tone: "bad", kicker: live.replay ? "Replay" : "Live", title: "Can't show this trip", text: live.error,
            actions: [h("button", { type: "button", class: "button secondary", onClick: () => app.stopWatching() }, "Back to My trips")] })
        : v.ended ? ended(app, v) : [
            h("div", { class: "live-head" },
                h("span", { class: `badge badge-${v.tone}` }, v.kicker || "Live"),
                h("h1", {}, v.headline, v.sub && h("span", { class: "live-sub" }, ` · ${v.sub}`))),
            v.step >= 0 && stepper(v.step),
            v.body && h("p", { class: "muted" }, v.body),
            v.showWalk && b.from && walkCard(b, v),
            v.showPin && pinBlock(live.pin, true)
        ],
        h("p", { class: "muted small" }, "The driver's position is shared only during your trip, and never near their home."));
}

function walkCard(b, v) {
    return h("div", { class: "walk-card" },
        h("span", { class: "walk-icon", "aria-hidden": "true" }, icon("walk")),
        h("span", {},
            h("b", {}, "Head to the pickup"), ` · ${b.walkMinutes ?? "a few"} min walk`, h("br"),
            h("a", { href: walkingDirectionsUrl(b.from, b.pickup), target: "_blank", rel: "noopener noreferrer" },
                "Walking directions ", icon("external", 14)),
            v.mapsUrl && [" · ", h("a", { href: v.mapsUrl, target: "_blank", rel: "noopener noreferrer" }, "The car's way in ", icon("external", 14))]));
}

function connection(state) {
    if (state === "connecting") {
        return h("p", { class: "muted small" }, "Connecting…");
    }
    if (state === "lost") {
        return h("p", { class: "notice" }, "Connection lost. Reconnecting…");
    }
    return null;
}

function ended(app, v) {
    return [v.step >= 0 && stepper(v.step),
        stateCard({ tone: v.tone, kicker: v.kicker, title: v.headline, text: v.body,
            actions: [h("a", { class: "button secondary", href: "#find" }, "Find another ride")] })];
}
