import { test } from "node:test";
import assert from "node:assert/strict";
import { itinerary, legShares, rideMinutes, sortOffers, walkAfter, whyNoRides } from "../../main/resources/static/js/offers.js";
import { decodePolyline } from "../../main/resources/static/js/polyline.js";

function offer(id, pickup, drop, extra = {}) {
    return {
        tripId: id, pickup: { index: 10, lat: 12.94, lon: 77.61, eta: pickup }, drop: { index: 20, lat: 12.85, lon: 77.66, eta: drop },
        walkMeters: 286, walkMinutes: 4, matchPercent: 99, kmLeft: 0.2, score: 0.95, path: "", ...extra
    };
}

const A = offer("a", "2026-12-15T03:26:00Z", "2026-12-15T03:53:00Z");
const B = offer("b", "2026-12-15T02:49:00Z", "2026-12-15T03:12:00Z", { score: 0.9, walkMeters: 120, kmLeft: 0.6 });
const C = offer("c", "2026-12-15T03:00:00Z", "2026-12-15T03:30:00Z", { score: 0.9, walkMeters: 500, kmLeft: 0.1 });

test("rides sort by score, time, walking or what's left, ties by pickup", () => {
    assert.deepEqual(sortOffers([B, C, A], "best").map(o => o.tripId), ["a", "b", "c"]);
    assert.deepEqual(sortOffers([A, B, C], "earliest").map(o => o.tripId), ["b", "c", "a"]);
    assert.deepEqual(sortOffers([A, B, C], "walking").map(o => o.tripId), ["b", "a", "c"]);
    assert.deepEqual(sortOffers([A, B, C], "closest").map(o => o.tripId), ["c", "a", "b"]);
    assert.deepEqual(sortOffers([A, B, C], "nonsense").map(o => o.tripId), ["a", "b", "c"], "unknown sorts fall back to best");
});

test("the itinerary walks to the pickup, rides, and walks the rest", () => {
    const steps = itinerary(A, "Koramangala 5th Block", "Electronics City Phase 1");
    assert.deepEqual(steps.map(s => s.kind), ["leave", "pickup", "drop", "arrive"]);
    assert.equal(steps[0].time, "2026-12-15T03:22:00.000Z", "leave = pickup − walk");
    assert.equal(steps[1].detail, "Ride 27 min");
    assert.equal(steps[2].detail, "Walk 3 min · 200 m");
    assert.equal(steps[3].time, "2026-12-15T03:56:00.000Z", "arrive = drop + the walk after");
    assert.equal(rideMinutes(A), 27);
});

test("too far to walk after the drop: no arrival time is made up", () => {
    const far = offer("far", A.pickup.eta, A.drop.eta, { kmLeft: 4.2 });
    assert.equal(walkAfter(far), null);
    const steps = itinerary(far, "Home", "Office");
    assert.equal(steps[2].detail, "4.2 km still to go");
    assert.equal(steps[3].time, null);
    assert.equal(legShares(far).after, 2);
});

test("dropped right at the destination: no walk, no extra step", () => {
    const steps = itinerary(offer("at", A.pickup.eta, A.drop.eta, { kmLeft: 0 }), "Home", "Office");
    assert.equal(steps.length, 3);
    assert.equal(steps[2].detail, "At your destination");
});

test("why no rides: most common reason first, unknown reasons still readable", () => {
    assert.deepEqual(whyNoRides({ ROUTE_NOT_NEARBY: 5, NOT_TOWARDS_DESTINATION: 9, SOMETHING_NEW: 1 }), [
        { count: 9, text: "go the other way" }, { count: 5, text: "pass too far from you" }, { count: 1, text: "something new" }]);
    assert.deepEqual(whyNoRides(undefined), []);
});

test("polylines decode as Google documents them", () => {
    assert.deepEqual(decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@"), [[38.5, -120.2], [40.7, -120.95], [43.252, -126.453]]);
    assert.deepEqual(decodePolyline(""), []);
});
