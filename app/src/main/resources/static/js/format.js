// Times, dates and distances as the page shows them. Bengaluru has no daylight saving, so IST is
// a fixed +05:30 and every conversion here is plain arithmetic, independent of the visitor's zone.

export const IST_OFFSET_MINUTES = 330;
const MINUTE = 60_000;

/** "08:56": a 24-hour Bengaluru clock time. */
export function clock(instant) {
    return new Date(instant).toLocaleTimeString("en-GB", {
        timeZone: "Asia/Kolkata", hour: "2-digit", minute: "2-digit", hourCycle: "h23"
    });
}

/** "Tue 15 Dec": the Bengaluru calendar day. */
export function day(instant) {
    return new Date(instant).toLocaleDateString("en-GB", {
        timeZone: "Asia/Kolkata", weekday: "short", day: "numeric", month: "short"
    }).replace(",", "");
}

/** Whole minutes from {@code from} to {@code to}, rounded to the nearest; never negative. */
export function minutesBetween(from, to) {
    return Math.max(0, Math.round((Date.parse(to) - Date.parse(from)) / MINUTE));
}

export function addMinutes(instant, minutes) {
    return new Date(Date.parse(instant) + minutes * MINUTE).toISOString();
}

/** "2026-12-15T08:30" read as Bengaluru time, to an ISO instant for the API. */
export function istLocalToInstant(local) {
    const [date, hm] = local.split("T");
    const [y, mo, d] = date.split("-").map(Number);
    const [h, mi] = hm.split(":").map(Number);
    return new Date(Date.UTC(y, mo - 1, d, h, mi) - IST_OFFSET_MINUTES * MINUTE).toISOString();
}

/** An instant as a datetime-local value in Bengaluru time: "2026-12-15T08:30". */
export function instantToIstLocal(instant) {
    return new Date(Date.parse(instant) + IST_OFFSET_MINUTES * MINUTE).toISOString().slice(0, 16);
}

/** Tomorrow in Bengaluru at "HH:MM", as a datetime-local value: the demo's trips are all tomorrow. */
export function tomorrowAtIst(hhmm, now = Date.now()) {
    const ist = new Date(now + IST_OFFSET_MINUTES * MINUTE);
    ist.setUTCDate(ist.getUTCDate() + 1);
    return ist.toISOString().slice(0, 10) + "T" + hhmm;
}

/** "286 m" below a kilometre, else "1.4 km". */
export function distance(meters) {
    return meters < 1000 ? `${Math.round(meters / 10) * 10} m` : `${(meters / 1000).toFixed(1)} km`;
}

/** A walk radius as the options show it: "500 m", "1 km", "1.5 km". */
export function radiusLabel(meters) {
    return meters < 1000 ? `${meters} m` : `${meters / 1000} km`;
}

/** Minutes on foot at an easy city pace (80 m a minute), at least one. */
export function walkingMinutes(meters) {
    return Math.max(1, Math.round(meters / 80));
}

/** "Pin at 12.9403, 77.6115": the name of a point set on the map. */
export function pinName(lat, lon) {
    return `Pin at ${lat.toFixed(4)}, ${lon.toFixed(4)}`;
}
