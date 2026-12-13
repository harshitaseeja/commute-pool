// Straight after booking: the PIN, the itinerary, and how to follow the trip.
import { h, icon } from "../dom.js";
import { clock, day } from "../format.js";
import { itineraryList, pinBlock } from "../components.js";

export function bookedView(app, booking) {
    return h("div", { class: "view" },
        h("button", { type: "button", class: "link-button", onClick: () => app.backToResults() }, icon("back"), "Back to rides"),
        h("div", { class: "success-head" },
            h("span", { class: "success-icon", "aria-hidden": "true" }, icon("check", 20)),
            h("div", {},
                h("h1", {}, "Seat booked"),
                h("p", { class: "muted" }, `${day(booking.pickup.eta)} · be at the pickup by ${clock(booking.pickup.eta)}`))),
        pinBlock(booking.pin),
        h("div", { class: "box" }, itineraryList(booking, booking.from?.name, booking.to?.name)),
        h("div", { class: "stack" },
            h("button", { type: "button", class: "button primary", onClick: () => app.watch(booking, false) }, "Watch live"),
            app.features.replays && h("button", { type: "button", class: "button secondary", onClick: () => app.watch(booking, true) },
                icon("play", 16), "Replay it now at 10× (demo)")),
        h("p", { class: "muted small" }, "Live tracking starts when the driver does. The replay drives this trip now, ten times as fast, so you can see it work."));
}
