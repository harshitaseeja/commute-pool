# 0009. Keep loaded routes in the API's memory

- **Status:** Accepted (sizing settled by the update below)
- **Date:** 2026-12-12
- **Deciders:** Harshit, Claude

## Context

After top-k (ADR-0008), a Tier B search loads ~420 trips instead of ~3,000. Postgres still sat at
all three of its cores at 10 searches/s. `pg_stat_statements` showed that **85% of database time
went to sending route arrays** (~13 KB per trip, TOASTed and compressed). The candidates query
took 15%, and bookings almost nothing. The JVM used under one core.

A route never changes after it is published. Bookings refer to its point indices (ADR-0002),
there is no endpoint to edit a trip, and re-publishing an id with a different route is refused
(`TripIdInUseException`). So the same bytes are sent again for every search that considers the
trip.

## Decision drivers

- Take route loading off the database, which is the measured bottleneck.
- Never let a cached copy change an answer: bookings and seats must be as fresh as before.
- Bounded memory.
- No new dependency or system.

## Options considered

### Option A: an in-process cache of routes, inside the persistence adapter
- **Pros:** a cache hit costs a map lookup, with no database work and no decoding. Nothing outside
  the adapter changes. Departure, seats and bookings are still read on every search, so only the
  immutable part is cached.
- **Cons:** heap use grows with the trips in play. Each API instance holds its own copy, which is
  fine for immutable data but means more memory in total.

### Option B: a shared cache (Redis)
- **Pros:** one copy for every instance; survives restarts.
- **Cons:** a network hop and deserialisation per route, a second system to run on free hosting,
  and it still moves the same bytes, just from Redis instead of Postgres.

### Option C: a cheaper format in Postgres (packed `bytea`, no compression)
- **Pros:** cuts decompression and decoding per route; one copy.
- **Cons:** a constant factor; Postgres still sends ~7–15 KB per candidate per search.

## Decision

**Option A.** `RouteCache` is a least-recently-used map from trip id to `Route`, behind one lock,
sized as a share of the heap (`commute-pool.route-cache.heap-fraction`, default 25%) at a
measured ~17 KB a route (after the update below): ~63k routes in a 4 GB heap, ~7.5k in the
512 MB fallback host. `JdbcTrips.findAll`, the search
path, reads departure, seat capacity and bookings fresh, and fetches arrays only for routes it
doesn't have. `findById` and `lockById`, the booking path, never use the cache: booking reads
exactly what is stored. `JdbcTripsTest` pins both, by changing a stored route behind the
adapter's back.

The Spring Cache abstraction with Caffeine would be the usual choice. A 40-line map avoids a new
dependency while the eviction policy is this simple. Revisit if we need expiry, statistics or
better concurrency.

## Consequences

- **Good:** Tier A meets its target at 100 searches/s (p95 59 ms, p99 163 ms; experiment 003 §5).
  Route loading moved off the database for every trip already cached.
- **Bad / accepted risk:**
  - Correctness rests on routes being immutable. Any future feature that edits a route, or
    deletes and re-creates a trip id, must invalidate this cache, or move routes to a new id.
  - Memory: ~17 KB a route (measured with a heap histogram; ~44 KB before the update below). ADR-0008 listed "no memory that grows with
    the number of trips" as a driver; this trades it away, within a fixed share of the heap.
- **Was open, now settled (see the update):** at Tier B the cache was too small. The morning touches ~50k
  trips, so it keeps evicting, and route loading was again 77% of database time. Ways forward:
  1. a compact `Route` representation (primitive arrays inside, same API: ~18 KB per route) and a
     cache big enough for the day (~90k routes, ~1.6 GB);
  2. warming the cache at publish time;
  3. accepting Tier B at ~10/s for this hardware.
  The first two need more heap than the Render fallback host (512 MB) has.
- **Revisit when:** a route can change after publishing; the heap can't hold the day's routes
  (Tier C); or more than one API instance makes the memory cost matter.

## Update (2026-12-12): compact routes

The first version cached `Route` as it was: a `RoutePoint` and a `GeoPoint` object per point,
~44 KB a route (20,000 routes held 11.0M point objects, ~880 MB). Tier B's morning touches ~50k
trips, so a 20k cache kept evicting, and route loading was again 77% of database time. `Route`
now stores five primitive arrays and makes point objects when asked (same public API): 24,403
cached routes held 405 MB of arrays, ~17 KB each, so a quarter of a 4 GB heap holds ~63k routes,
the whole Tier B morning. Results: experiment 003 §6.

## References

- [Experiment 003](../experiments/003-postgis-search.md) §5
- [ADR-0008](0008-top-k-search.md)
- Spring Framework: [Cache abstraction](https://docs.spring.io/spring-framework/reference/integration/cache.html)
