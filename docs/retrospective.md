# Retrospective, and the design at 10× and 100×

Written at the end of M5 (2026-12-13). Numbers come from experiments 001–006, all on one laptop
(Apple M5, 10 cores, 16 GB), with Postgres pinned to 3 cores.

## What worked

- **Naive first, then measure.** Every big win came from a measurement, not a plan:
  - the route cache (85% of database time was route arrays);
  - compact routes (objects cost more than data);
  - the time-aware index (an `EXPLAIN` that read 14k rows to keep 404);
  - the Redis timeout (a timeline that showed 30 s stale positions).
  None of these was in the original design.
- **Domain rules as pure functions.**
  - `Trip` (seats, start, boarding, no-show) and `RiderView` (what a rider may see) have no I/O,
    so every rule has a unit test, and most of the review's bugs were fixed there with a
    one-line test.
  - The hexagonal layering (ArchUnit-checked) meant swapping in Redis, GraphHopper walks or the
    traffic bands never touched a use case.
- **An independent review after every milestone.** Each one found real bugs the tests didn't:
  - **M2:** early-start no-shows, unlimited PIN guesses, hanging streams, riders following the car.
  - **M3:** a stalled routing server able to hang searches; a 50 m buffer closing 500 m of road.
  - **M4:** a public API anyone could fill with trips, or use to drive the demo's cars.
- **Degrade, don't fail.** Load shedding, the walking fallback with its circuit breaker, and a live
  path that doesn't need the database. Experiment 006 shows each one doing its job.

## What we'd do differently

1. **Test with the data's real shape from the start.** M1's index looked right because the
   database held one busy day. Seed several days, and the time-blind index shows up in M1, not M3.
2. **A separate machine for load generation.** The generator shares the laptop's cores with the
   API, Postgres and GraphHopper. So tail latencies mix both sides, and runs vary by ±10 points.
   We said so each time, but cleaner numbers would have settled some questions faster (D vs C in
   experiment 005).
3. **Builders for test data, not positional constructors.** Adding a field to `Trip`, `Booking`
   or `Vertex` meant regex rewrites across dozens of tests, and two of them broke unrelated code.
   A `TestTrips.trip().withDriver(..)` builder would have cost an hour and saved several.
4. **Decide on authentication before the first live feature.** "Ids are capabilities" was fine
   for M0. It forced the demo's admin-token guard and rate limit in M4, both workarounds for not
   knowing who's calling.
5. **Write the failure tests with the feature.** The Redis timeout, the JDBC socket timeout and
   the half-open probe were all found in M5. Each was a one-line fix that a failure test written in
   M2 or M3 would have caught when it was cheap.

## What the numbers say

| | Target (framing §9) | Measured |
|---|---|---|
| Searches | 100/s, p95 < 300 ms, p99 < 800 ms | 94–96% at 100/s, p95 225–251 ms, p99 405–484 ms (straight-line walks); ≈60/s with footpath walks |
| Bookings | 20/s, p99 < 300 ms, zero oversell | zero oversell in every race (001); not load-tested at 20/s on its own |
| Live reports | 1–3k/s | 3,000/s at ~half a core; rider sees it in 6 ms p50, 52 ms p99 |
| Match rate | (no target) | 93% at demo density with default settings |

The binding constraint everywhere is Postgres's CPU, mostly the candidates query (84% of
database time at peak).

## At 10×: Tier C, ~1M trips a day across a few cities

Peak ≈ 370 searches/s (1,000 with headroom), ≈ 30k position reports/s, ≈ 40 bookings/s.

- **Shard by city, then by day.**
  - A rider never matches a trip in another city, so each city is an independent Tier B: its own
    trip partitions, its own search capacity. Bengaluru at Tier B is what we've measured.
  - Inside a city, declarative partitions of `trip` by departure day keep each GiST index to one
    day.
  - Retention becomes `DROP PARTITION`: instant, no delete churn.
- **Read replicas for search.** The candidates query and route loads are reads, and slightly stale
  is fine: booking re-checks under the row lock on the primary. Two or three replicas per big
  city, and the API's route cache in front of them.
- **The search capacity knob is cheaper candidates, not more Java.** The query is ~22 ms because
  corridors are long lines tested against two circles. Precompute per-trip H3 cell sets for the
  pickup side (framing's step 3). Then the candidate set is a lookup in `(cell, time slot)`,
  narrowed by the corridor test only for survivors.
- **Live.**
  - 30k reports/s is ten times our test. One Redis node does ~100k simple operations/s, but
    pub/sub fan-out to every server is the limit. Use sharded pub/sub (`SPUBLISH`, Redis 7+, a
    channel per trip hashed to one shard), or partition riders' streams by trip so a trip's
    watchers land on the same few servers.
  - Rider streams: ~200k open connections, at ~20k per server: about ten servers.
- **Bookings:** no change. Contention is per trip (a handful of riders), and row locks scale with
  the number of trips.
- **Walking:** a GraphHopper per city on its own node. Or the precomputed H3 walking table from
  framing §11 (≈850k rows per city), which removes the per-search HTTP call and the capacity cost
  we measured.

## At 100×: ~10M trips a day, many countries

- **Region per country:** data residency (India's DPDP Act, and the EU's GDPR) decides where trips,
  phones and positions may live. Cities are already independent, so regions are just groups of
  shards.
- **Matching as its own service.**
  - Keep an in-memory spatio-temporal index of the next day's trips (H3 cells × 5-minute slots),
    fed from the trip store by change data capture (Debezium → Kafka).
  - The database keeps only the truth (trips, bookings, seats under locks), and search stops
    touching it except to load the few routes that make the top-k.
- **Events for everything after "booked":** trip started, boarded, no-show, dropped. Notifications,
  ratings, payments and analytics consume them; nothing synchronous waits on them.
- **Learned ETAs without location history.** Our "no history" rule (framing §8.3) forbids storing
  positions. Aggregate on the fly instead: per road segment and 15-minute slot, keep only a
  running mean of observed speed. That's enough to replace the TomTom bands with measured
  factors, and no trip can be rebuilt from it.
- **Native apps:** background GPS needs them (framing §8.3); MQTT for ingest at that point.
- **Trust and safety:** KYC, ratings, and number masking for calls. All out of scope for v1, all
  needed before a single real rider.

## If we kept going

In order of value:
1. Real users (even ten) and the match-rate metric on their searches.
2. The manual Google Maps check of the traffic bands (ADR-0013).
3. Builders in tests.
4. Login (OTP) to replace capability ids.
5. Cancellations and driver approval: the model already has room (framing §7).
6. Visitor-as-driver in the demo.
