# 004 · Live trips: position reports and fan-out to riders under load

- **Date:** 2026-12-13
- **What:** M2's live path (ADR-0010). Drivers' phones report the car's position; booked riders
  watch it as server-sent events. How fast is a report, how long until the rider sees it, and
  what breaks first, at the Tier B write rate?
- **Target:** framing §9 puts the Tier B peak at ~1–3k position writes a second. We take
  **3,000 reports/s** as the target, and set our own latency goals for the live view: a rider
  sees a position **within 1 s at p99** (positions are 10 s apart, so 1 s is a tenth of the
  interval), and a report returns within 300 ms at p99 (the same budget as booking).
- **Setup:** one laptop (Apple M5, 10 cores, 16 GB). API on the host JVM (`-Xmx4g`, virtual threads);
  Postgres 18 + PostGIS in Docker on 3 cores; Redis 8.4 in Docker on 1 core. The load generator
  (`simulator/sim.sh tier_b live`, `loadtest/run-live.sh`) is a Java client on the same machine.
  It shares the CPU with the API, so its tail latencies are part of what we measure.
- **Workload:** N trips on real Tier B routes (GraphHopper), all departing 10 minutes from now,
  each with one booked rider watching; all started at once. Every driver reports every **2 s**
  (instead of the real 10 s: the same write rate with 5× fewer trips and connections, so it fits
  one laptop's ephemeral ports). Cars move along their route at 2× free-flow speed so they leave
  their privacy zone within the run. 120 s per run, after a 20 s ramp.

## 1. Results

| Run | Servers, transport | Reports/s | Report p50 / p95 / p99 | Rider sees it p50 / p95 / p99 | Errors |
|---|---|---|---|---|---|
| mem-500 | 1, memory | 498 | 4.2 / 10.6 / 16.9 ms | 5 / 11 / 19 ms | 0 |
| mem-1500 | 1, memory | 1,487 | 6.8 / 24 / 43 ms | 8 / 26 / 47 ms | 28 reports, 34 streams (§2) |
| **mem-3000** | **1, memory** | **2,734** | **5.4 / 39 / 158 ms** | **6 / 36 / 156 ms** | **81 reports (0.02%)** |
| **redis-3000** | **2, Redis pub/sub** | **2,705** | **14 / 132 / 237 ms** | **19 / 136 / 227 ms** | **0** |
| mem-3000-reviewed | 1, memory, after the review fixes | 2,732 | 5.1 / 25 / 51 ms | 6 / 24 / 52 ms | 308 reports (0.09%, connect) |

Raw numbers: [`004-results/`](004-results/) (one JSON and one CPU trace per run).
"Rider sees it" is the time from the report's timestamp (set by the generator just before the
POST) to the SSE event arriving at the rider: the whole path, server and client.

**Both targets hold at 3,000 reports/s**, on one server and on two.

- **CPU:** the single API server used **~50% of one core** at ~2,700 reports/s plus ~1,800
  rider updates/s (CPU trace sampled every 5 s; it peaks briefly at ~1.5 cores during the setup
  burst). With Redis, the two servers together used about the same, and **Redis stayed under
  10% of one core**. Nothing on the server side is close to a limit.
- **Postgres is not involved:** a report reads only memory (the live-trip registry) and the
  latest-position store. Postgres sees one query when a rider opens a stream.
- **The tail is the shared laptop.** p50 stays at ~5 ms on one server as the rate grows six-fold;
  p99 grows from 17 ms to 158 ms. The generator holds 6,000 open streams and 6,000 driver threads
  in one JVM next to the API, so p99 includes both JVMs' GC pauses and scheduling. We did not
  separate the two (no second machine). The claim is only that the end-to-end path meets 1 s
  with a wide margin, not that the server's own p99 is 158 ms.
- **Redis costs ~10 ms at p50.** Each report does three round trips (read the last fix, write
  the new one, publish), and the rider's server is a fourth hop. It is still well inside target.
  A Lua script would merge the read and write (open-source TripEngine does this), but we didn't
  build it: no target is missed.

The last row re-ran the single-server test on the build that went into the commit, after the
code review's fixes (§5). The fixes add one rule that shows up in the load: 1,248 riders who
never boarded (the generator never boards anyone) saw `ENDED` once the car was 300 m past their
pickup, as they now should. The lower p99 there is within run-to-run noise on a shared laptop;
we don't claim the fixes made it faster.

## 2. What broke on the way, and the fixes

Two failures in the first 3,000/s run (before the fixes; that run's file was overwritten by the
fixed run, the numbers are from the console log):

1. **977 of 6,000 rider streams got 503.** All 6,000 opened in the same second, and each open
   loaded the whole trip with its 13 KB route (`Trips.findById`), only to check whose booking it
   is. Twenty pooled connections couldn't keep up, so requests waited past the pool's 2 s timeout
   and were shed. **Fix:** opening a stream now reads one booking row joined to its trip's
   departure (`Trips.findBooking`). Result: 0 failures of 6,000. This is also what a server
   restart looks like (every rider's `EventSource` reconnects at once), so it had to be cheap.
2. **678 reports failed at TCP connect ("connection reset").** 6,000 driver threads made their
   first report within 2 s, each opening a new connection; the listen queue (Tomcat's
   `accept-count` 100, macOS `somaxconn` 128) overflowed. **Fix:** `accept-count` raised to
   1,000 (effective on Linux; macOS still caps it at 128), and the generator now ramps drivers
   and riders in over 20 s, as real trips start across the morning. Result: 81 failures (0.02%),
   all at connect on the macOS cap; over Redis with two servers (two listen queues), 0.

## 3. What this does not show

- **10 s reports from 30k phones.** We tested the write rate, not the connection count. 30,000
  phones each keeping a connection, plus ~20k rider streams, is a connection-count problem
  (file descriptors, Tomcat `max-connections` = 20,000 set in M2), and needs several client
  machines to test honestly.
- **Real networks.** Phones on 4G drop connections and send bursts after tunnels. The server
  drops reports older than 2 minutes and out-of-order ones, and the unit tests cover that, but
  no load test does.
- **Failure injection** (Redis down, a server killed mid-run) is M5's job.

## 5. What the code review changed

An independent review of the first build found the problems listed in ADR-0010: early-start
no-shows, unlimited PIN guesses, hanging streams, and riders who never boarded following the
car. None changed the transport design or the numbers above. They are behaviour fixes, each
with a test.

## 4. Decisions this informed

- Single server: in-memory transport (the demo host, framing §11). Several servers: Redis
  pub/sub, which carried the target rate at <10% of a core (ADR-0010).
- `Trips.findBooking` for opening streams; `server.tomcat.accept-count: 1000`;
  `server.tomcat.max-connections: 20000`.
