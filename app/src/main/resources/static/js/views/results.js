// The rides for one search: a summary of the search, the sort, and one card per ride. The
// selected card opens to the itinerary and the Book button.
import { h } from "../dom.js";
import { day, clock, distance, radiusLabel } from "../format.js";
import { SORTS, rideMinutes, sortOffers, whyNoRides, WALKABLE_KM } from "../offers.js";
import { itineraryList, legBar, matchBadge, stateCard } from "../components.js";
import { WALK_OPTIONS } from "./search.js";

export function resultsView(app) {
    const s = app.state;
    return h("div", { class: "view" }, summary(app), body(app, s));
}

/** What was searched for: the results' own query, not the form's current values. */
function summary(app) {
    const q = app.state.query;
    return h("div", { class: "summary-card" },
        h("div", { class: "summary-text" },
            h("span", { class: "summary-place" }, h("span", { class: "dot dot-start", "aria-hidden": "true" }), q.from.name),
            h("span", { class: "summary-place" }, h("span", { class: "dot dot-dest", "aria-hidden": "true" }), q.to.name),
            h("span", { class: "muted small" }, `${day(q.leaveAt)} · leave ${clock(q.leaveAt)} · walk ≤ ${radiusLabel(q.radius)} · ` +
                `${q.seats} seat${q.seats > 1 ? "s" : ""}`)),
        h("button", { type: "button", class: "button secondary", onClick: () => app.editSearch() }, "Edit"));
}

function body(app, s) {
    if (s.searching) {
        return h("p", { class: "muted" }, "Finding rides…");
    }
    if (s.searchError) {
        return errorCard(app, s.searchError);
    }
    const r = s.results;
    if (!r) {
        // The search was left before it answered (a tab change cancels it).
        return h("button", { type: "button", class: "button secondary", onClick: () => app.retryWith({}) }, "Search again");
    }
    if (!r.offers.length) {
        return noRides(app, r);
    }
    const offers = sortOffers(r.offers, s.sort);
    return h("div", { class: "results" },
        h("div", { class: "results-head" },
            h("h1", {}, `${r.offers.length} ride${r.offers.length > 1 ? "s" : ""} `,
                h("span", { class: "muted small" }, `from ${r.tripsConsidered} trips checked`)),
            h("label", { class: "sort" }, "Sort",
                h("select", { onChange: e => app.setSort(e.target.value) },
                    Object.entries(SORTS).map(([key, sort]) => h("option", { value: key, selected: key === s.sort }, sort.label))))),
        h("ol", { class: "offer-list" }, offers.map(o => h("li", {}, offerCard(app, o)))));
}

function offerCard(app, offer) {
    const s = app.state;
    const q = s.query;
    const selected = s.selectedTripId === offer.tripId;
    const booked = app.bookedTrip(offer.tripId);
    const ride = rideMinutes(offer);
    const left = offer.kmLeft <= WALKABLE_KM ? `${distance(offer.kmLeft * 1000)} left` : `${offer.kmLeft} km left`;
    const head = h("button", {
        type: "button", class: "offer-head", "aria-expanded": String(selected),
        onClick: () => app.selectOffer(selected ? null : offer.tripId)
    },
        h("span", { class: "offer-times" }, `${clock(offer.pickup.eta)} → ${clock(offer.drop.eta)}`),
        matchBadge(offer.matchPercent),
        legBar(offer, selected),
        h("span", { class: "offer-facts" },
            h("span", {}, `Walk ${offer.walkMinutes} min · ${offer.walkMeters} m`),
            h("span", {}, `Ride ${ride} min`),
            h("span", {}, left)));
    return h("article", {
        class: selected ? "offer selected" : "offer",
        onMouseenter: () => app.hoverOffer(offer.tripId), onMouseleave: () => app.hoverOffer(null)
    },
        head,
        selected && h("div", { class: "offer-detail" },
            itineraryList(offer, q.from.name, q.to.name),
            s.bookError && h("p", { class: "error", role: "alert" }, s.bookError),
            booked
                ? h("button", { type: "button", class: "button primary", onClick: () => app.openBooking(booked) }, "Booked · see your PIN")
                : h("button", { type: "button", class: "button primary", disabled: s.booking, onClick: () => app.book(offer) },
                    s.booking ? "Booking…" : `Book ${q.seats} seat${q.seats > 1 ? "s" : ""}`)));
}

function noRides(app, r) {
    const q = app.state.query;
    const reasons = whyNoRides(r.rejections);
    const wider = WALK_OPTIONS.find(m => m > q.radius);
    const actions = [];
    if (wider) {
        actions.push(h("button", { type: "button", class: "button secondary", onClick: () => app.retryWith({ radius: wider }) },
            `Walk up to ${distance(wider)}`));
    }
    const hour = Number(clock(q.leaveAt).slice(0, 2));
    actions.push(hour < 6 || hour >= 22
        // Nobody commutes at night: point at the morning peak instead of nudging the time.
        ? h("button", { type: "button", class: "button secondary", onClick: () => app.retryWith({ at: "08:30" }) }, "Try 08:30 instead")
        : h("button", { type: "button", class: "button secondary", onClick: () => app.retryWith({ shiftMinutes: -30 }) },
            "Leave 30 min earlier"));
    return h("div", { class: "view" },
        stateCard({ kicker: "No rides", title: "No rides for this trip yet",
            text: r.tripsConsidered ? `We checked ${r.tripsConsidered} trips leaving around ${clock(q.leaveAt)}. Of those:`
                : "No driver's route comes near both places around that time.", actions }),
        reasons.length ? h("ul", { class: "reasons" }, reasons.map(x => h("li", {}, `${x.count} ${x.text}`))) : null);
}

function errorCard(app, error) {
    if (error.busy) {
        return stateCard({ kicker: "Busy", title: "Lots of people are searching",
            text: error.retryIn > 0 ? `The server turned this search away to stay fast. Trying again in ${error.retryIn} s…`
                : "The server turned this search away to stay fast for everyone.",
            actions: [h("button", { type: "button", class: "button secondary", onClick: () => app.search() }, "Try now")] });
    }
    return stateCard({ tone: "bad", kicker: "Search failed", title: "Couldn't search", text: error.message,
        actions: [h("button", { type: "button", class: "button secondary", onClick: () => app.search() }, "Try again")] });
}
