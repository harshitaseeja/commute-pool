# Case study: a carpool backend for Bengaluru, built by breaking it

## The problem

Bengaluru's commuters drive alone through the same few corridors every morning: the Outer Ring
Road, Hosur Road, Hebbal. A carpool service has to answer one question fast: *which cars already
going my way could pick me up near home, in time, and drop me close to work?* Then it has to sell
each seat once per stretch of road, show the car live, and do it without revealing where drivers
live.

We set a target scale before arguing about design: **Tier B, all of Bengaluru, ~100k trips a
day**. That means ~37 searches/s and ~3,000 position reports/s at the morning peak. We aimed for
100 searches/s (p95 < 300 ms), and simulated it from real OpenStreetMap routes.

## How it was built

Each milestone started with the naive version, broke it with a load test, and fixed what the
measurement blamed, not what we guessed.

**Seats (M0).** A booking holds seats over `[pickup, drop)` route-point indices, so a seat freed at
Silk Board is sold again at Silk Board. Twenty riders racing for one seat oversold it in 10 runs
out of 10. A row lock taken *inside* the transaction, with the bookings read after the lock, gave
exactly one booking every run. Locking without the transaction still oversold.

**Search (M1).** The naive scan of every trip in the time window answered **1 Tier B search in 61
at 1/s**. Five fixes, each aimed at the bottleneck the previous one exposed:
1. A PostGIS corridor filter. Measured: `geography` was 17× slower than projected metres, and
   simplifying the line cut the query from 162 ms to 16 ms.
2. Top-k with provable score bounds, so most candidates are never loaded.
3. A route cache, because 85% of database time was spent sending route arrays.
4. Compact routes: primitive arrays, 44 KB → 17 KB each.
5. Load shedding: a concurrency limit and a per-search time budget.

Result: **96% answered at 100/s, p95 225 ms, p99 405 ms**.

**Live trips (M2).** Positions never touch Postgres: the latest fix per trip lives in memory, or in
Redis across servers, with a TTL and no history. Riders get server-sent events, each stream on
its own virtual thread fed by a latest-wins slot, so one slow phone can't slow anyone else. At
**3,000 reports/s** one server used about half a core, and riders saw each position **6 ms p50,
52 ms p99** after the fix. Two servers over Redis pub/sub: zero errors.

**Privacy (M2).** An attack on Strava's privacy zones recovered 85% of hidden homes, mostly from
how far the activity travelled inside the zone. So:
- each driver gets zones with offset centres, drawn once per place and kept;
- the rider's countdown runs from the schedule, never from movement inside a zone;
- no pickup within 300 m of a route's ends;
- search shows stop numbers, not route indices, which encode the distance from the driver's
  doorstep.

**Honest ETAs and walks (M3).**
- **Traffic:** time-of-day factors from TomTom's 2025 hourly data, corrected for the routing
  engine's optimistic free flow.
- **Walks:** measured on footpaths using GraphHopper's shortest-path tree. Median 1.25× the
  straight line, but 40% of walks were longer than the old 1.3 guess. Real walks changed the
  best offer in a quarter of searches.
- **Stops:** none on flyovers, in underpasses or on motorways, from OSM tags (7.4% of route
  length).
- **The best find was a regression.** With three days of trips stored, the search answered half
  as many riders. The spatial index knew nothing about time, and returned 14k nearby trips from
  every day for 404 useful ones. One GiST index on (departure, corridor) fixed it.

**The demo (M4).** A simulated "tomorrow", a three-booking cap per visitor, nightly retention. And
"watch a trip": tomorrow's booking replayed now at ×10 through the real live path, with a bot
driver that boards you with your PIN.

**Breaking it on purpose (M5).** We paused Postgres, froze GraphHopper and paused Redis under
load:
- **Postgres paused:** cars kept reporting and riders kept seeing them, since positions never
  touch Postgres. Searches were refused, most at once, and answered again within a second of
  Postgres coming back.
- **Fixes found:** a circuit breaker that let everyone retry at once (p95 1 s → 29 ms with a
  half-open probe), and a Redis client whose 60 s default timeout turned a pause into 30 s-stale
  positions (now 500 ms).
- **Match rate:** 93% of searches find a ride at the demo's density.

## What we'd do differently

- **Test with the data shape you'll have, not the one you happen to have.** One busy day in the
  database hid a time-blind index for two milestones.
- **Profile before optimising.** Of three guesses about why real walking slowed search under load,
  one mattered; the profile found it. The rest of the cost is Postgres at its core limit.
- **Write the reviewer in.** An independent code review after each milestone caught:
  - a driver who starts early being able to no-show an on-time rider;
  - an unlimited PIN guess;
  - a stalled routing server able to hang searches;
  - a 50 m buffer that sometimes closed 500 m of road.

## At 10× and 100×

See `docs/retrospective.md`. In short:
- At Tier C (a million trips a day across cities), search shards by city and day, and the
  candidates query moves to read replicas.
- Live positions move to a partitioned stream.
- Matching quality needs real trips to tune the traffic factor and the ranking.
