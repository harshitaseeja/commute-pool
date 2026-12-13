// One live update (RiderUpdateJson) as the live panel shows it: which step of the trip it is,
// the headline, and what else to show. No DOM here, so every state can be tested.
import { clock, minutesBetween } from "./format.js";

export const STEPS = ["Driver started", "On the way", "Arriving", "On board", "Dropped"];

const ENDINGS = {
    DROPPED: { step: 5, tone: "good", headline: "You've been dropped",
        body: b => b.walkAfter ? `Walk ${b.walkAfter} to ${b.to}. Thanks for pooling.` : `Thanks for pooling.` },
    NO_SHOW: { step: -1, tone: "bad", headline: "Marked as a no-show",
        body: () => "The driver waited at the pickup and you didn't board. Your seat is released." },
    PICKUP_MISSED: { step: -1, tone: "bad", headline: "The car has passed your pickup",
        body: () => "Your seat is released. Search again for a later ride." },
    TRIP_OVER: { step: -1, tone: "neutral", headline: "This trip is over", body: () => "Nothing more to show." }
};

/**
 * @param update   one server-sent update
 * @param booking  the saved booking: pickup and drop ETAs, the destination's name, what's left to walk
 * @returns {{step:number, tone:string, kicker:string, headline:string, sub:string, body:string,
 *            car:null|{lat:number, lon:number, label:string}, showPin:boolean, showWalk:boolean,
 *            mapsUrl:string|null, ended:boolean}}
 */
export function describeLiveUpdate(update, booking) {
    const base = { car: null, showPin: true, showWalk: false, mapsUrl: null, ended: false, body: "", sub: "" };
    switch (update.state) {
        case "NOT_STARTED":
            return { ...base, step: -1, tone: "neutral", kicker: "Not started",
                headline: update.late ? "The driver hasn't started yet" : `Driver starts at ${clock(update.departure)}`,
                body: "We'll show the car once the driver is on the way." + pickupLine(booking) };
        case "ON_THE_WAY":
            return update.boarded
                ? { ...base, step: 3, tone: "good", kicker: "On board", headline: `About ${update.aboutMinutes} min to your drop`,
                    showPin: false, body: dropLine(booking) }
                : { ...base, step: 1, tone: "warn", kicker: "Car hidden", headline: `About ${update.aboutMinutes} min away`,
                    showWalk: update.aboutMinutes <= 15,
                    body: "The car appears on the map when it's near you: we hide it near the driver's home to protect their privacy." };
        case "LIVE": {
            const car = { lat: update.lat, lon: update.lon };
            if (update.boarded) {
                return { ...base, step: 3, tone: "good", kicker: "On board", showPin: false,
                    headline: `Drop at ${clock(update.dropEta)}`,
                    sub: `in ${minutesBetween(update.at, update.dropEta)} min`,
                    car: { ...car, label: `Drop ${clock(update.dropEta)}` }, body: dropLine(booking) };
            }
            const minutes = minutesBetween(update.at, update.pickupEta);
            return { ...base, step: 2, tone: "warn", kicker: "Car arriving", showWalk: true,
                headline: minutes === 0 ? "Car is at your pickup" : `Car arriving in ${minutes} min`,
                sub: clock(update.pickupEta), car: { ...car, label: minutes === 0 ? "Here" : `${minutes} min` },
                mapsUrl: safeMapsUrl(update.mapsUrl) };
        }
        case "ENDED": {
            const ending = ENDINGS[update.endedReason] ?? ENDINGS.TRIP_OVER;
            return { ...base, step: ending.step, tone: ending.tone, kicker: "Trip ended", headline: ending.headline,
                body: ending.body(booking), showPin: false, ended: true };
        }
        default:
            return { ...base, step: -1, tone: "neutral", kicker: "", headline: "Connecting…" };
    }
}

function pickupLine(booking) {
    return booking?.pickupEta ? ` Your pickup is at ${clock(booking.pickupEta)}.` : "";
}

function dropLine(booking) {
    return booking?.to ? `You'll be dropped near ${booking.to}.` : "";
}

/** Only a Google Maps URL is ever made a link: the stream is trusted, but a link is a link. */
export function safeMapsUrl(url) {
    return typeof url === "string" && url.startsWith("https://www.google.com/maps/") ? url : null;
}

/** Walking directions from where the rider starts to the pickup (Google's key-free Maps URLs). */
export function walkingDirectionsUrl(from, pickup) {
    const p = v => encodeURIComponent(`${v.lat.toFixed(6)},${v.lon.toFixed(6)}`);
    return `https://www.google.com/maps/dir/?api=1&travelmode=walking&origin=${p(from)}&destination=${p(pickup)}`;
}
