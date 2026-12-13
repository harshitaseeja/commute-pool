// My trips: the bookings this browser made, upcoming first.
import { h, icon } from "../dom.js";
import { clock, day } from "../format.js";
import { splitBookings } from "../store.js";

export function tripsView(app) {
    const { upcoming, past } = splitBookings(app.bookings());
    return h("div", { class: "view" },
        h("h1", {}, "My trips"),
        h("h2", { class: "section-title" }, "Upcoming"),
        upcoming.length ? h("ol", { class: "trip-list" }, upcoming.map(b => h("li", {}, tripCard(app, b))))
            : h("div", { class: "empty" }, h("p", {}, "No upcoming trips."),
                h("a", { class: "button secondary", href: "#find" }, "Find a ride")),
        past.length ? [h("h2", { class: "section-title" }, "Past"),
            h("ol", { class: "trip-list" }, past.map(b => h("li", {}, tripCard(app, b, true))))] : null,
        h("p", { class: "muted small" }, "Trips are kept in this browser for a day after the drop."));
}

function tripCard(app, b, past = false) {
    const status = past ? ["Done", "neutral"] : ["Booked", "good"];
    const route = b.from && b.to ? `${b.from.name} → ${b.to.name}` : "Your booked ride";
    return h("article", { class: "trip-card" },
        h("div", { class: "trip-top" },
            h("span", { class: "muted small" }, day(b.pickup.eta)),
            h("span", { class: `badge badge-${status[1]}` }, status[0])),
        h("span", { class: "trip-times" }, `${clock(b.pickup.eta)} → ${clock(b.drop.eta)}`),
        h("span", { class: "small" }, route, " · PIN ", h("b", { class: "mono" }, b.pin)),
        !past && h("div", { class: "actions" },
            h("button", { type: "button", class: "button dark secondary", onClick: () => app.watch(b, false) }, "Watch live"),
            app.features.replays && h("button", { type: "button", class: "button secondary", onClick: () => app.watch(b, true) },
                icon("play", 14), "Replay at 10×"),
            h("button", { type: "button", class: "button secondary", onClick: () => app.showBookingOnMap(b) }, "Show on map")));
}
