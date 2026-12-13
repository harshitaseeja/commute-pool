// The public API, as this page calls it. Every call resolves (never throws): failures come back
// as a problem to show, with the Retry-After the server sent when it shed load (ApiErrors).

const BASE = (globalThis.window?.COMMUTE_POOL_API ?? "").replace(/\/$/, "");

/** @returns {Promise<{ok:boolean, status:number, body:any, retryAfter:number|null}>} */
export async function request(path, init) {
    try {
        const response = await fetch(BASE + path, init);
        const retry = Number.parseInt(response.headers.get("Retry-After") ?? "", 10);
        const retryAfter = Number.isFinite(retry) ? retry : null;
        let body = await response.json().catch(() => ({}));
        if (!body?.title && response.status === 429) {
            // The rate limit answers before Spring's problem details: say it in words here.
            body = { title: "Too many requests", detail: `Wait ${retryAfter ?? 60} s and try again.` };
        } else if (!body?.title && !response.ok) {
            body = { title: `HTTP ${response.status}` };
        }
        return { ok: response.ok, status: response.status, body, retryAfter };
    } catch (e) {
        if (e?.name === "AbortError") {
            return { ok: false, status: 0, aborted: true, body: null, retryAfter: null };
        }
        return { ok: false, status: 0, body: { title: "Can't reach the server", detail: "Check your connection and try again." },
            retryAfter: null };
    }
}

const json = (method, body) => ({ method, headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });

export const api = {
    features: () => request("/features"),
    /** @param query {{from, to, leaveAt, radiusMeters, seats}} places are {lat, lon} */
    searchRides: (q, signal) => request("/rides?" + new URLSearchParams({
        fromLat: q.from.lat, fromLon: q.from.lon, toLat: q.to.lat, toLon: q.to.lon,
        leaveAt: q.leaveAt, radiusMeters: q.radiusMeters, seats: q.seats
    }), { signal }),
    book: (tripId, bookingId, body) => request(`/trips/${tripId}/bookings/${bookingId}`, json("PUT", body)),
    replay: body => request("/demo/replays", json("POST", body)),
    liveUrl: (tripId, bookingId, riderId) =>
        `${BASE}/trips/${tripId}/bookings/${bookingId}/live?riderId=${encodeURIComponent(riderId)}`
};

/** A problem detail as one line for the rider. */
export function problemText(body) {
    if (!body) {
        return "Something went wrong.";
    }
    return body.detail ? `${body.title ?? "Error"}: ${body.detail}` : (body.title ?? "Something went wrong.");
}
