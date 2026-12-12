# 0010. Live trips: HTTP reports in, server-sent events out, latest position only

- **Status:** Accepted
- **Date:** 2026-12-13
- **Deciders:** Harshit, Claude (decided by Claude during the overnight run; see
  `docs/decisions-for-review.md`)

## Context

M2 adds the trip's life after publishing (framing §5, §8): the driver presses Start, the phone
reports the car's position, booked riders watch it until their drop, and the driver boards each
rider with a PIN or marks a no-show. Scale (framing §9): at the Tier B peak, ~1–3k position
reports a second, each fanned out to 1–3 riders. Hosting must work on one free VM (framing §11),
and on several servers for the Tier B test.

Prior art: [`case-studies/live-location-practices.md`](../case-studies/live-location-practices.md).
In short: Uber posted locations every 4 s over HTTP and pushed to riders over SSE for years before
moving to gRPC for acks and binary payloads; Gojek's rider app polled; Gojek moved driver pings
out of Postgres because every write re-indexed; urban GPS error is often 50 m or more.

## Decision drivers

- A report must not touch Postgres: 3k writes/s of throwaway data would compete with search,
  which is already the database's main load (experiment 003).
- No location history (framing §8.3): keep only the latest position, and let it expire.
- A slow or vanished rider must never slow the driver's report or other riders.
- Every rule (who may do what, when a no-show is allowed, what a rider may see) lives in the
  domain and is unit-tested; the transport only delivers.
- One server or many, without changing the use cases.

## Options considered

### Transport to riders
- **SSE (chosen):** one-way, plain HTTP, reconnect built into `EventSource`; Spring MVC's
  `SseEmitter` works with virtual threads, so an idle stream costs a parked virtual thread.
- **WebSocket/STOMP:** two-way, which we don't need; more protocol, proxies and auth to handle.
  The common Spring choice in OSS ride-hailing clones.
- **Polling every few seconds (Gojek's rider app):** simplest; ~6× more requests than SSE for the
  same freshness, each one a full HTTP request.

### Transport from drivers
- **HTTP POST per fix (chosen):** what Uber did; stateless, easy to load-balance and test.
- **MQTT / WebSocket:** cheaper per message on bad networks (Zomato moved to MQTT in 2026), but
  needs a broker or sticky connections. Worth it for a native app, not a web demo.

### Where the latest position lives and how it fans out
- **In memory, in-process fan-out (one server; chosen as the default).**
- **Redis: one key per trip with a TTL, pub/sub channel per trip (several servers; chosen).**
- **Kafka or Redis Streams:** durable, replayable. We need neither: a missed position is
  replaced by the next one ~10 s later, and trip-state changes are in Postgres anyway.
- **Postgres:** rejected by the first driver above.

## Decision

- **Reports:** `POST /trips/{id}/positions` with `X-Driver-Id`. `ReportPosition` reads the
  trip's `LiveTrip` (route, start, traffic factor, privacy zones: immutable after Start) from an
  in-memory registry loaded once per trip per server ("not live" is remembered for 10 s, so
  reports to a wrong trip can't make every request load one), checks the driver, drops reports that are
  stale (> 2 min), out of order, vaguer than 100 m, or imply > 40 m/s since the last fix,
  map-matches the fix to the route (nearest point ahead within a 3 km window, never backwards,
  200 m off-route tolerance, and never further than 40 m/s since the last fix allows:
  `RouteProgress`), stores it as the trip's latest fix (newer wins), and
  publishes a `Moved` event. **Privacy is applied before publishing:** a fix inside a privacy zone
  is published without its position (ADR-0011).
- **Riders:** `GET /trips/{id}/bookings/{id}/live?riderId=…` as SSE. Opening checks the booking
  is the rider's (one small query). Each stream has its own virtual thread; feed events only
  update its state (latest move wins; booking changes update the watcher) and wake it. The
  thread renders with `RiderView` (pure domain function) and sends only changes. It also wakes
  every 20 s so time-based states advance, and sends a heartbeat then; heartbeats come only from
  the timer. Any failure ends the stream with an error, so `EventSource` reconnects. A rider
  waiting for the Start costs no lookups; any Start or Move event marks the watcher started.
- **Fan-out port `LiveFeed`:** `InProcessLiveFeed` (default), or `RedisLiveFeed`: publish to
  channel `live:trip:{id}`; each server subscribes to a trip's channel while it has a local
  watcher of it and hands events to its in-process feed. At most once, by design.
- **Latest position port `LivePositions`:** a map with a 30 min TTL swept every minute, or a
  Redis key `live:pos:{id}` with the same TTL.
- **Trip state (Start, arrival, boarding, no-show) goes through the `Trip` aggregate under the
  row lock**, like booking, and is stored in Postgres; the events that announce it are only
  notifications. A rider who connects later reads the current state, not old events.
- **Rules (framing §8.4, case study §5):**
  - **Start** from 15 min before to 30 min after the departure. ETAs then count from the actual
    start everywhere, search included (a stored generated column `expected_departure` replaces
    `departure` in the search filter).
  - **"Arrived"** needs the driver's latest fix, at most 60 s old, within 150 m of the pickup.
  - **No-show** needs arrival, the driver still within 150 m on a fresh fix, and 3 minutes from
    the later of arrival and the pickup time **shown at booking**. That time comes from the
    published departure, never an early start.
  - **PIN:** 4 digits per booking from `SecureRandom`, shown only to the rider. Boarding by PIN
    locks after 5 wrong tries. The count is stored before the 422 goes out, so a retry can't
    roll it back.
- **When a rider's view ends:** at their drop, at a no-show, once the car is 300 m past the
  pickup of a rider who never boarded (re-checked once against the database first, in case the
  boarding event was lost), and when the trip is over: start + slowest possible drive + 30 min.
  Ends are judged only from positions the rider may see.
- **Start reminder:** a job every minute finds trips past departure, not started, not reminded
  (partial index), marks each with a conditional update (one server wins), and calls the
  `Notifications` port, which only logs in v1.

## Why not the others

- WebSocket: two-way machinery for one-way data.
- Polling: more load for the same freshness, and no "ended" signal.
- Kafka/Streams: durability we'd never read back; one more system to run on a free VM.
- Postgres for positions: write load on the measured bottleneck, and history we must not keep.

An independent review of the first M2 build found the early-start no-show, the unlimited PIN
guesses, streams left hanging after errors, and riders who never boarded following the car to
their drop. All are fixed as described above and covered by tests.

## Consequences

- **Good:** experiment 004. At ~2,700 reports/s the single server used ~half a core and riders
  saw positions in 6 ms p50 / 156 ms p99. Two servers over Redis did the same with zero errors,
  and Redis used under 10% of a core. Search and booking are unaffected: no report reaches Postgres.
- **Bad / accepted risk:**
  - Pub/sub is at most once. A rider can miss a move, though not a state change: booking
    changes are re-read on reconnect, and a missed `Moved` is replaced within 10 s.
  - The registry caches the privacy zones per trip; zones created later don't reach running trips.
  - The V4 migration rewrites `trip` for the generated column: **66 s with the table locked on
    97k trips.** Fine on a demo; production would add a plain column, backfill in batches, and
    build the index concurrently.
  - No login: ids in headers and the SSE URL are capability tokens (decisions log).
- **Revisit when:**
  - A native app exists: MQTT or WebSocket from the phone, and real background GPS.
  - Rider streams per server pass ~20k (`max-connections`).
  - The Redis round trips matter: merge read and write into one Lua script.

## References

- [`case-studies/live-location-practices.md`](../case-studies/live-location-practices.md)
- [`experiments/004-live-trips.md`](../experiments/004-live-trips.md)
- Spring Framework `SseEmitter`; Spring Data Redis `RedisMessageListenerContainer`
- Redis pub/sub delivery semantics and client output buffer limits (redis.io docs)
