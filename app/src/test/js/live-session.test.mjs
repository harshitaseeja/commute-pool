import { test } from "node:test";
import assert from "node:assert/strict";
import { LiveSession } from "../../main/resources/static/js/live-session.js";

/** An EventSource that the test drives by hand. */
class FakeSource {
    static CONNECTING = 0; static OPEN = 1; static CLOSED = 2;
    static made = [];
    constructor(url) {
        this.url = url;
        this.readyState = FakeSource.CONNECTING;
        this.listeners = {};
        this.closedByUs = false;
        FakeSource.made.push(this);
    }
    addEventListener(type, fn) { this.listeners[type] = fn; }
    close() { this.closedByUs = true; this.readyState = FakeSource.CLOSED; }
    send(update) { this.listeners.update({ data: JSON.stringify(update) }); }
    fail(givenUp) { this.readyState = givenUp ? FakeSource.CLOSED : FakeSource.CONNECTING; this.onerror(); }
}

function session(status, events = []) {
    FakeSource.made = [];
    const timers = [];
    const s = new LiveSession("/live", {
        onUpdate: u => events.push(["update", u.state]),
        onConnection: (state, code) => events.push([state, code])
    }, {
        EventSourceImpl: FakeSource,
        fetchImpl: async () => ({ status }),
        setTimeoutImpl: (fn, ms) => { timers.push({ fn, ms }); return timers.length; }
    });
    return { s, events, timers };
}

const settle = () => new Promise(r => setTimeout(r, 0));

test("updates pass through, and a reconnect the browser handles itself is just 'lost'", () => {
    const { s, events } = session(200);
    s.open();
    FakeSource.made[0].onopen();
    FakeSource.made[0].send({ state: "LIVE" });
    FakeSource.made[0].fail(false);
    assert.deepEqual(events, [["open", undefined], ["update", "LIVE"], ["lost", undefined]]);
});

test("a server error makes the browser give up; we wait and reopen, the booking stays", async () => {
    const { s, events, timers } = session(502);
    s.open();
    FakeSource.made[0].fail(true);
    await settle();
    assert.deepEqual(events, [["lost", 502]]);
    assert.equal(timers.length, 1);
    assert.equal(timers[0].ms, 2000);
    timers[0].fn();
    assert.equal(FakeSource.made.length, 2, "reopened");
});

test("the wait doubles while the server stays unwell, up to 30 s", async () => {
    const { s, timers } = session(503);
    s.open();
    for (let i = 0; i < 7; i++) {
        FakeSource.made.at(-1).fail(true);
        await settle();
        timers.at(-1).fn();
    }
    assert.deepEqual(timers.map(t => t.ms), [2000, 4000, 8000, 16000, 30000, 30000, 30000]);
});

test("a 404 means the trip is gone: no reopening", async () => {
    const { s, events, timers } = session(404);
    s.open();
    FakeSource.made[0].fail(true);
    await settle();
    assert.deepEqual(events, [["gone", 404]]);
    assert.equal(timers.length, 0);
});

test("closing stops everything, including a pending reopen", async () => {
    const { s, timers } = session(500);
    s.open();
    FakeSource.made[0].fail(true);
    await settle();
    s.close();
    timers[0].fn();
    assert.equal(FakeSource.made.length, 1, "not reopened after close");
});
