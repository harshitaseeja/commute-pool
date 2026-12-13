// What the result cards and the itinerary show, worked out from one search offer
// (RideSearchController.OfferResponse): no DOM here, so it can be tested on its own.
import { addMinutes, minutesBetween, walkingMinutes } from "./format.js";

/** Past this, the rest of the way isn't a walk; the card says how far is left instead. */
export const WALKABLE_KM = 1.5;

export const SORTS = {
    best: { label: "Best match", compare: (a, b) => b.score - a.score || byPickup(a, b) },
    earliest: { label: "Earliest", compare: byPickup },
    walking: { label: "Least walking", compare: (a, b) => a.walkMeters - b.walkMeters || b.score - a.score },
    closest: { label: "Closest to destination", compare: (a, b) => a.kmLeft - b.kmLeft || b.score - a.score }
};

function byPickup(a, b) {
    return Date.parse(a.pickup.eta) - Date.parse(b.pickup.eta);
}

export function sortOffers(offers, sort) {
    return [...offers].sort((SORTS[sort] ?? SORTS.best).compare);
}

export function rideMinutes(offer) {
    return minutesBetween(offer.pickup.eta, offer.drop.eta);
}

/** Whether the rider would walk the rest, and for how long; null if it's too far to walk. */
export function walkAfter(offer) {
    if (offer.kmLeft > WALKABLE_KM) {
        return null;
    }
    return { meters: Math.round(offer.kmLeft * 1000), minutes: offer.kmLeft === 0 ? 0 : walkingMinutes(offer.kmLeft * 1000) };
}

/** Relative lengths of the walk, the ride and what's left, for the bar on each card. */
export function legShares(offer) {
    const after = walkAfter(offer);
    return { walk: Math.max(1, offer.walkMinutes), ride: Math.max(1, rideMinutes(offer)), after: after ? Math.max(1, after.minutes) : 2 };
}

/**
 * The trip step by step, as the itinerary lists it: leave, pickup, drop, arrive. Times before the
 * pickup and after the drop are the walks' (the pickup and drop are the driver's ETAs).
 */
export function itinerary(offer, from, to) {
    const after = walkAfter(offer);
    const steps = [
        { kind: "leave", time: addMinutes(offer.pickup.eta, -offer.walkMinutes), title: `Leave ${from}`,
          detail: `Walk ${offer.walkMinutes} min · ${offer.walkMeters} m` },
        { kind: "pickup", time: offer.pickup.eta, title: "Pickup", detail: `Ride ${rideMinutes(offer)} min` },
        { kind: "drop", time: offer.drop.eta, title: "Drop",
          detail: after ? (after.minutes ? `Walk ${after.minutes} min · ${after.meters} m` : "At your destination")
              : `${offer.kmLeft} km still to go` }
    ];
    if (after && after.minutes) {
        steps.push({ kind: "arrive", time: addMinutes(offer.drop.eta, after.minutes), title: to, detail: "" });
    } else if (!after) {
        steps.push({ kind: "arrive", time: null, title: to, detail: "" });
    }
    return steps;
}

/** The "why no rides?" reasons the API counts (Rejection), in a rider's words. */
export const REASONS = {
    ROUTE_NOT_NEARBY: "pass too far from you",
    NO_FREE_SEAT_NEARBY: "are full where they pass you",
    NO_PICKUP_ON_TIME: "don't pass at a time that works",
    NO_DROP_AFTER_PICKUP: "have nowhere to drop you after the pickup",
    NOT_TOWARDS_DESTINATION: "go the other way",
    BELOW_MIN_MATCH: "don't get you close enough",
    CAR_SHARE_TOO_SMALL: "would leave you mostly walking",
    SAME_START_AND_DESTINATION: "start and end at the same place"
};

/** Rejections as sentences, most common first: [{count, text}]. */
export function whyNoRides(rejections) {
    return Object.entries(rejections ?? {})
        .sort((a, b) => b[1] - a[1])
        .map(([reason, count]) => ({ count, text: REASONS[reason] ?? reason.toLowerCase().replaceAll("_", " ") }));
}
