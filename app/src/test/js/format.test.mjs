import { test } from "node:test";
import assert from "node:assert/strict";
import { clock, day, distance, instantToIstLocal, istLocalToInstant, minutesBetween, tomorrowAtIst, walkingMinutes, pinName }
    from "../../main/resources/static/js/format.js";

test("Bengaluru times are 24-hour and IST, whatever the machine's zone", () => {
    assert.equal(clock("2026-12-15T03:26:00Z"), "08:56");
    assert.equal(clock("2026-12-14T18:45:00Z"), "00:15");
    assert.equal(day("2026-12-14T18:45:00Z"), "Tue 15 Dec");
});

test("a datetime-local value is read as Bengaluru time, and back", () => {
    assert.equal(istLocalToInstant("2026-12-15T08:30"), "2026-12-15T03:00:00.000Z");
    assert.equal(instantToIstLocal("2026-12-15T03:00:00.000Z"), "2026-12-15T08:30");
    assert.equal(istLocalToInstant("2026-12-15T00:10"), "2026-12-14T18:40:00.000Z");
});

test("tomorrow is Bengaluru's tomorrow, even late in the UTC day", () => {
    // 22:00 UTC on the 13th is 03:30 on the 14th in Bengaluru, so tomorrow is the 15th.
    assert.equal(tomorrowAtIst("08:30", Date.parse("2026-12-13T22:00:00Z")), "2026-12-15T08:30");
    assert.equal(tomorrowAtIst("08:30", Date.parse("2026-12-13T10:00:00Z")), "2026-12-14T08:30");
});

test("minutes between two instants round, and never go negative", () => {
    assert.equal(minutesBetween("2026-12-15T03:00:00Z", "2026-12-15T03:26:40Z"), 27);
    assert.equal(minutesBetween("2026-12-15T03:10:00Z", "2026-12-15T03:00:00Z"), 0);
});

test("distances and walks read naturally", () => {
    assert.equal(distance(286), "290 m");
    assert.equal(distance(1450), "1.4 km");
    assert.equal(walkingMinutes(286), 4);
    assert.equal(walkingMinutes(10), 1);
    assert.equal(pinName(12.94031, 77.61149), "Pin at 12.9403, 77.6115");
});
