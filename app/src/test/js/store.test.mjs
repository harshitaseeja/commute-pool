import { test } from "node:test";
import assert from "node:assert/strict";
import { forgetBooking, loadBookings, riderId, saveBooking, splitBookings } from "../../main/resources/static/js/store.js";

/** localStorage's interface over a Map. */
function memoryStorage(initial = {}) {
    const m = new Map(Object.entries(initial));
    return { getItem: k => m.has(k) ? m.get(k) : null, setItem: (k, v) => m.set(k, String(v)) };
}

const booking = (id, drop) => ({ tripId: "t" + id, bookingId: id, pin: "1234", pickup: { eta: drop }, drop: { eta: drop } });

test("a rider keeps one id", () => {
    const s = memoryStorage();
    const first = riderId(s);
    assert.match(first, /^[0-9a-f-]{36}$/);
    assert.equal(riderId(s), first);
});

test("bookings: newest first, one per id, ten at most", () => {
    const s = memoryStorage();
    const soon = new Date(Date.now() + 3_600_000).toISOString();
    for (let i = 0; i < 12; i++) {
        saveBooking(booking(String(i), soon), s);
    }
    saveBooking(booking("3", soon), s);
    const all = loadBookings(s);
    assert.equal(all.length, 10);
    assert.equal(all[0].bookingId, "3");
    assert.equal(all.filter(b => b.bookingId === "3").length, 1);
    forgetBooking("3", s);
    assert.equal(loadBookings(s).some(b => b.bookingId === "3"), false);
});

test("a day after the drop a booking is gone; broken storage is ignored", () => {
    const now = Date.parse("2026-12-15T12:00:00Z");
    const s = memoryStorage({ bookings: JSON.stringify([booking("old", "2026-12-14T03:00:00Z"), booking("new", "2026-12-15T03:00:00Z"), { junk: true }]) });
    assert.deepEqual(loadBookings(s, now).map(b => b.bookingId), ["new"]);
    assert.deepEqual(loadBookings(memoryStorage({ bookings: "{not json" }), now), []);
});

test("upcoming soonest first, past most recent first", () => {
    const now = Date.parse("2026-12-15T04:00:00Z");
    const list = [booking("p1", "2026-12-15T02:00:00Z"), booking("u2", "2026-12-16T03:00:00Z"),
        booking("u1", "2026-12-15T05:00:00Z"), booking("p2", "2026-12-15T03:00:00Z")];
    const { upcoming, past } = splitBookings(list, now);
    assert.deepEqual(upcoming.map(b => b.bookingId), ["u1", "u2"]);
    assert.deepEqual(past.map(b => b.bookingId), ["p2", "p1"]);
});
