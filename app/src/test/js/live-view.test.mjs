import { test } from "node:test";
import assert from "node:assert/strict";
import { describeLiveUpdate as liveView, safeMapsUrl, walkingDirectionsUrl } from "../../main/resources/static/js/live-view.js";

const BOOKING = { pickupEta: "2026-12-15T03:26:00Z", to: "Electronics City Phase 1", walkAfter: "200 m" };

test("not started: when the driver leaves, or that they're late", () => {
    const v = liveView({ state: "NOT_STARTED", departure: "2026-12-15T02:45:00Z", late: false }, BOOKING);
    assert.equal(v.headline, "Driver starts at 08:15");
    assert.equal(v.step, -1);
    assert.match(v.body, /pickup is at 08:56/);
    assert.equal(liveView({ state: "NOT_STARTED", departure: "2026-12-15T02:45:00Z", late: true }, BOOKING).headline,
        "The driver hasn't started yet");
});

test("in the driver's zone the car is hidden and the reason is said", () => {
    const v = liveView({ state: "ON_THE_WAY", aboutMinutes: 25, boarded: false }, BOOKING);
    assert.equal(v.car, null);
    assert.equal(v.step, 1);
    assert.equal(v.headline, "About 25 min away");
    assert.match(v.body, /privacy/);
    assert.equal(v.showWalk, false, "too early to start walking");
    assert.equal(liveView({ state: "ON_THE_WAY", aboutMinutes: 10, boarded: false }, BOOKING).showWalk, true);
});

test("visible car: minutes counted on the update's own clock (a replay's too)", () => {
    const v = liveView({ state: "LIVE", boarded: false, lat: 12.93, lon: 77.62, at: "2026-12-15T03:20:00Z",
        pickupEta: "2026-12-15T03:26:00Z", dropEta: "2026-12-15T03:53:00Z", mapsUrl: "https://www.google.com/maps/dir/?api=1" }, BOOKING);
    assert.equal(v.headline, "Car arriving in 6 min");
    assert.deepEqual(v.car, { lat: 12.93, lon: 77.62, label: "6 min" });
    assert.equal(v.step, 2);
    assert.equal(v.showPin, true);
    assert.equal(v.mapsUrl, "https://www.google.com/maps/dir/?api=1");
});

test("on board: the drop, no PIN any more", () => {
    const v = liveView({ state: "LIVE", boarded: true, lat: 12.9, lon: 77.63, at: "2026-12-15T03:30:00Z",
        pickupEta: "2026-12-15T03:26:00Z", dropEta: "2026-12-15T03:53:00Z" }, BOOKING);
    assert.equal(v.step, 3);
    assert.equal(v.headline, "Drop at 09:23");
    assert.equal(v.showPin, false);
    assert.equal(v.car.label, "Drop 09:23");
});

test("each ending has its own words; the stream is done", () => {
    const dropped = liveView({ state: "ENDED", endedReason: "DROPPED" }, BOOKING);
    assert.equal(dropped.ended, true);
    assert.equal(dropped.step, 5);
    assert.match(dropped.body, /Walk 200 m to Electronics City Phase 1/);
    assert.equal(liveView({ state: "ENDED", endedReason: "PICKUP_MISSED" }, BOOKING).tone, "bad");
    assert.equal(liveView({ state: "ENDED", endedReason: "NO_SHOW" }, BOOKING).headline, "Marked as a no-show");
    assert.equal(liveView({ state: "ENDED", endedReason: "WHATEVER" }, BOOKING).headline, "This trip is over");
});

test("only Google Maps links become links", () => {
    assert.equal(safeMapsUrl("javascript:alert(1)"), null);
    assert.equal(safeMapsUrl("https://evil.example/maps"), null);
    assert.equal(safeMapsUrl(undefined), null);
    assert.equal(walkingDirectionsUrl({ lat: 12.9348, lon: 77.619 }, { lat: 12.9351, lon: 77.62 }),
        "https://www.google.com/maps/dir/?api=1&travelmode=walking&origin=12.934800%2C77.619000&destination=12.935100%2C77.620000");
});
