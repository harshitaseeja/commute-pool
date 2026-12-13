// What the page remembers in this browser: the rider's id and their bookings. There are no
// accounts in the demo (framing §10), so a rider is whoever holds this id.

const KEY = "bookings";
const PENDING = "pendingBookings";
/** Bookings are kept until a day after the drop: the demo deletes old trips (retention). */
const KEEP_MS = 86_400_000;

/**
 * A random v4 UUID. {@code crypto.randomUUID} exists only on HTTPS and localhost, so a phone on
 * http://192.168.x.x would fail without the getRandomValues fallback.
 */
export function uuid() {
    if (typeof crypto.randomUUID === "function") {
        return crypto.randomUUID();
    }
    const b = crypto.getRandomValues(new Uint8Array(16));
    b[6] = (b[6] & 0x0f) | 0x40;
    b[8] = (b[8] & 0x3f) | 0x80;
    const hex = [...b].map(x => x.toString(16).padStart(2, "0")).join("");
    return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

export function riderId(storage = localStorage) {
    let id = storage.getItem("riderId");
    if (!id) {
        id = uuid();
        storage.setItem("riderId", id);
    }
    return id;
}

/**
 * The booking id to use for a trip: the one from an attempt whose answer never came, else a new
 * one. Reusing it makes a retry the same booking, so a lost response still gets its PIN back.
 */
export function bookingIdFor(tripId, storage = localStorage) {
    const pending = readJson(storage, PENDING, {});
    if (!pending[tripId]) {
        pending[tripId] = uuid();
        storage.setItem(PENDING, JSON.stringify(pending));
    }
    return pending[tripId];
}

/** The attempt for this trip got its answer: the next booking of it is a new one. */
export function settleBookingId(tripId, storage = localStorage) {
    const pending = readJson(storage, PENDING, {});
    delete pending[tripId];
    storage.setItem(PENDING, JSON.stringify(pending));
}

function readJson(storage, key, fallback) {
    try {
        return JSON.parse(storage.getItem(key) ?? "null") ?? fallback;
    } catch {
        return fallback;
    }
}

/** Saved bookings, newest first, without those whose drop was over a day ago. */
export function loadBookings(storage = localStorage, now = Date.now()) {
    const all = readJson(storage, KEY, []);
    return (Array.isArray(all) ? all : []).filter(b => b?.tripId && b.drop?.eta && Date.parse(b.drop.eta) > now - KEEP_MS);
}

export function saveBooking(booking, storage = localStorage) {
    const others = loadBookings(storage).filter(b => b.bookingId !== booking.bookingId);
    storage.setItem(KEY, JSON.stringify([booking, ...others].slice(0, 10)));
}

export function forgetBooking(bookingId, storage = localStorage) {
    storage.setItem(KEY, JSON.stringify(loadBookings(storage).filter(b => b.bookingId !== bookingId)));
}

/** Upcoming (drop still ahead) and past bookings, each soonest first. */
export function splitBookings(bookings, now = Date.now()) {
    const bySoonest = (a, b) => Date.parse(a.pickup.eta) - Date.parse(b.pickup.eta);
    return {
        upcoming: bookings.filter(b => Date.parse(b.drop.eta) >= now).sort(bySoonest),
        past: bookings.filter(b => Date.parse(b.drop.eta) < now).sort(bySoonest).reverse()
    };
}
