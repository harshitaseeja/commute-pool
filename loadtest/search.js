// Search load test (ADR-0006): rider searches at a constant arrival rate (an open model: requests
// keep arriving however slow the server gets), picked from a queries file the simulator wrote.
//   RATE=searches per second  DURATION=seconds  QUERIES=/data/queries/tier_b.jsonl  DAY=2026-12-13
import http from "k6/http";
import { check } from "k6";
import { SharedArray } from "k6/data";
import { Counter, Trend } from "k6/metrics";

if (!__ENV.DAY || !__ENV.QUERIES) {
    throw new Error("DAY (YYYY-MM-DD) and QUERIES (path to a queries .jsonl) are required");
}
const RATE = Number(__ENV.RATE || 10);
const DURATION_S = Number(__ENV.DURATION_S || 60);
const TIMEOUT_S = 30;

const queries = new SharedArray("queries", () =>
    open(__ENV.QUERIES).split("\n").filter((line) => line.length > 0).map((line) => JSON.parse(line)));

const BASE = __ENV.BASE_URL || "http://host.docker.internal:8081";
const IST_OFFSET_MINUTES = 330;

// Latency of searches that answered 200, kept apart so fast 503s ("retry") can't flatter it.
const okLatency = new Trend("search_ok_ms", true);
const busy = new Counter("search_503");
const failedToConnect = new Counter("search_no_response"); // status 0: timeout or connection error
const found = new Counter("search_found");

export const options = {
    randomSeed: 20261214,
    summaryTrendStats: ["count", "p(50)", "p(95)", "p(99)", "max"],
    scenarios: {
        search: {
            executor: "constant-arrival-rate",
            rate: RATE,
            timeUnit: "1s",
            duration: `${DURATION_S}s`,
            // Enough virtual users that k6 never has to drop an arrival: every one can be waiting
            // out the full timeout at once.
            preAllocatedVUs: Math.max(50, RATE * 10),
            maxVUs: Math.max(100, RATE * (TIMEOUT_S + 5)),
        },
    },
};

/** "08:42" in Bengaluru on DAY, as an ISO instant. */
function leaveAt(local) {
    const [h, m] = local.split(":").map(Number);
    const [y, mo, d] = __ENV.DAY.split("-").map(Number);
    return new Date(Date.UTC(y, mo - 1, d, h, m) - IST_OFFSET_MINUTES * 60000).toISOString();
}

export default function () {
    const q = queries[Math.floor(Math.random() * queries.length)];
    const url = `${BASE}/rides?fromLat=${q.fromLat}&fromLon=${q.fromLon}&toLat=${q.toLat}&toLon=${q.toLon}` +
        `&leaveAt=${leaveAt(q.leave)}`;
    const res = http.get(url, { timeout: `${TIMEOUT_S}s`, tags: { name: "search" } });
    if (res.status === 200) {
        okLatency.add(res.timings.duration);
        if (res.json("offers").length > 0) found.add(1);
    } else if (res.status === 503) {
        busy.add(1);
    } else if (res.status === 0) {
        failedToConnect.add(1);
        if (Math.random() < 0.02) console.warn(`no response: ${res.error_code} ${res.error}`);
    } else if (Math.random() < 0.1) {
        console.warn(`unexpected ${res.status}: ${res.body && res.body.substring(0, 200)}`);
    }
    check(res, { "200 or 503": (r) => r.status === 200 || r.status === 503 });
}

export function handleSummary(data) {
    const m = data.metrics;
    const count = (name) => (m[name] ? m[name].values.count : 0);
    const sent = count("http_reqs");
    const ok = m.search_ok_ms ? m.search_ok_ms.values : null;
    const okCount = ok ? ok.count : 0;
    const all = m.http_req_duration.values;
    const pct = (n) => (sent ? (100 * n / sent).toFixed(1) : "0.0") + "%";
    const ms = (v) => (v === undefined ? "-" : v.toFixed(0));
    const line = [
        `rate=${RATE}/s`, `sent=${sent}`, `achieved=${(sent / DURATION_S).toFixed(1)}/s`,
        `dropped=${count("dropped_iterations")}`,
        `ok=${pct(okCount)}`, `503=${pct(count("search_503"))}`, `no_response=${pct(count("search_no_response"))}`,
        `other=${pct(sent - okCount - count("search_503") - count("search_no_response"))}`,
        `found=${pct(count("search_found"))}`,
        `ok_p50=${ok ? ms(ok["p(50)"]) : "-"} ok_p95=${ok ? ms(ok["p(95)"]) : "-"} ok_p99=${ok ? ms(ok["p(99)"]) : "-"}`,
        `all_p50=${ms(all["p(50)"])} all_p99=${ms(all["p(99)"])}`,
    ].join(" ");
    return { stdout: line + "\n", [`/results/${__ENV.TAG}.json`]: JSON.stringify(data) };
}
