# 0007. Search: filter by a simplified route corridor in PostGIS, and shed load with a concurrency limit

- **Status:** Accepted
- **Date:** 2026-12-12
- **Deciders:** Harshit, Claude

## Context

ADR-0003 said: naive scan first, PostGIS when a load test gives the measured reason. Experiment 002
is that reason. At Tier B (90k trips a day) the naive search serves 1 search in 61 even at 1/s,
against a target of 100/s with p95 < 300 ms. Every search loads every trip that could be driving in
its time window (~30k, a third of the day). Unpacking their routes takes most of the CPU, and the
matching itself takes about 4%. Overload had no limit, so searches piled up until clients gave up
after 30 s.

Scale: Tier B, morning peak, one Postgres, one API process; Bengaluru only.

Two decisions follow: how the database should narrow the trips down (this ADR's main part), and
what the server does when it is full anyway.

## Decision drivers

- **Never hide an offer.** The filter must return every trip the matcher could accept; extra
  trips are fine. A faster search that silently finds fewer rides is a broken product.
- Latency at 100 searches/s: p95 < 300 ms (ADR-0006).
- No new systems (ADR-0003): Postgres is already the source of truth.
- Fail fast when overloaded instead of slowing everyone down (industry review §5).

## Part 1: what the database filters on

### What must hold: two areas and a time window

The matcher (domain) now states its own necessary conditions, so the filter is derived from the
rules instead of guessed:

- **Pickup area:** every pickup is within the pickup radius of the rider's start, by straight line,
  since no walk is shorter than the straight line (the `WalkingDistance` contract).
- **Drop area:** an offer needs a match of at least minMatch, that is
  `(d(S,D) − d(drop,D)) / d(S,D) ≥ minMatch`, so `d(drop,D) ≤ (1 − minMatch) · d(S,D)`.
  The straight line is never longer than `d(drop,D)`, so the drop lies within
  `(1 − minMatch) · d(S,D)` of the destination. This is now part of the `DistanceToDestination`
  contract.
- **Pickup window:** the car must be at the pickup between the earliest time the rider accepts
  (never before now) and the latest, which is leave time + the longest walk + "later by". M0
  bounded the walk inside `SearchRides` by assuming every walk goes at least 0.8 m/s. Walks were
  already capped at the radius in distance, but nothing capped their pace: a walking adapter
  reporting a slower walk (a foot-routing service counting waits at junctions) would let the
  matcher accept a pickup that the time window had already excluded. The milestone review found
  this. Now the domain makes it a rule:
  `RideQuery.longestWalk()` is the radius at 0.8 m/s (~21 min for 1 km), `acceptsPickupAt` refuses
  longer walks, and `RideQuery.pickupWindow(now)` gives the window.

`RideQuery.pickupArea()`, `TripMatcher.searchBounds(query).dropArea()` and `RideQuery.pickupWindow(now)` give the
conditions. A property test (`SearchAreaPropertyTest`, 2,000 random riders and settings, detours
up to 2×) and a deterministic slow-walker case (`TripMatcherRejectionTest`) assert that every
offer's pickup and drop lie inside the areas and its pickup time inside the window; both are
mutation-checked. The radius depends only on the query, never on the row,
so the index can use it. That keeps us clear of the trap BlaBlaCar fixed for a 34× gain.

### Options considered (measured: experiment 003 §1, 50 Tier B searches)

#### Option A: whole route as `geography`, GiST, start within radius
- **Pros:** the textbook form (nh-phu/carpool does this); metres on the spheroid, works anywhere.
- **Cons:** **2,830 ms a search.** The exact distance runs on the spheroid against ~460-point
  lines. The PostGIS FAQ warns that geography is slower; on our long lines it was 17× slower than
  projected metres.

#### Option B: whole route in UTM zone 43N metres (`geometry`, EPSG:32643)
- **Pros:** planar distance, 17× faster than A; one row per trip.
- **Cons:** 162 ms (start only) or 113 ms (start and destination) a search, still too slow for
  100/s. It reads and checks ~7 KB lines, which are TOASTed.

#### Option C: routes split into short pieces (PostGIS's advice for big geometries)
- **Pros:** tight bounding boxes, fewer false hits from the index.
- **Cons:** 340–455 ms a search; 2.9M rows; a 437 MB index; a de-duplication step. Our hits were
  not false: thousands of routes really do pass each rider (Bengaluru's corridors), so tighter
  boxes saved little.

#### Option D: a simplified corridor in UTM metres, filtering on start and destination
- **Pros:** **16 ms a search, 1,108 trips** instead of ~30k. Douglas–Peucker at 25 m keeps ~31 of
  ~460 points (~0.5 KB, stored in the row). Every radius is widened by the same 25 m, so it never
  hides a trip; that bound holds because simplification keeps every route point within the
  tolerance of the corridor (checked by `JdbcTripsTest` with `ST_HausdorffDistance`).
- **Cons:** UTM 43N is right only for Bengaluru (see consequences); one more derived column.

#### Option E: our own H3 cells × time slots (ADR-0003's last resort)
- **Pros:** constant-time lookups; also indexes time.
- **Cons:** a second copy of every route kept in sync; not needed yet (D is 16 ms).

### Decision

**Option D.** Two generated, stored columns on `trip` (migration V3):

- `corridor geometry(LineString, 32643)`: `route_corridor(lon[], lat[])`, an immutable SQL
  function (project each point with `corridor_point(lon, lat)`, simplify to
  `route_corridor_tolerance_m()` = 25 m). It has a GiST index. `corridor_point` is the one place
  that names the projection; the search query calls it too, as a scalar subquery so Postgres
  computes the rider's points once per query even in a generic prepared plan.
- `free_flow_seconds`: the last element of the free-flow array, so the time condition no longer
  unpacks the array (experiment 002: 548 ms vs 41 ms).

Postgres computes both from the stored arrays. They can never disagree with the route, existing
trips got them on migration, and the insert code didn't change. The query (`JdbcTrips.candidates`)
combines the departure index and the corridor index. It widens radii by the tolerance and by 1%
plus 1 m for the gap between our spherical haversine and UTM metres (scale ≈ 1.0006 here). The
filter is the application's `TripFilter`: the two areas plus the time window, built by
`SearchRides` from the matcher's conditions.

**Checked against the old search:** on the same database, 300 Tier A searches across four
settings returned identical offers from M0 and M1 (3,764 offers; experiment 003 §2).

### Why not the others

- **A:** 2.8 s a search before any matching.
- **B:** 7× slower than D for the same trips, because of the full-detail lines.
- **C:** answers a problem (loose boxes) we didn't have, at 10× the rows.
- **E:** D meets the need with one migration; build E only on measured need (ADR-0003 stands).

## Part 2: when the server is full anyway

### Options considered

- **Nothing new** (pool wait 2 s, statement timeout 5 s): experiment 002 showed the CPU work after
  the queries had no limit, so searches ran past 30 s.
- **Spring Framework 7 `@ConcurrencyLimit(policy = REJECT)`:** at most N searches at once; the
  next one is refused immediately, which we answer with 503 + `Retry-After`. Built into the
  framework we already use, no dependency. Its default policy *blocks* (a queue), which is exactly
  what we don't want, so REJECT is explicit.
- **Resilience4j Bulkhead:** the same idea plus a bounded wait and metrics; one more dependency.
- **Adaptive limits** (Netflix concurrency-limits, Envoy adaptive concurrency): find N from
  measured latency instead of configuration. The production answer, but more to tune and explain.

### Decision

**`@ConcurrencyLimit` with REJECT on `GET /rides`**, limit `commute-pool.search.max-concurrent`
(default 16). By Little's law, concurrency = throughput × latency, so 100/s at ~150 ms needs ~15
in flight. `SearchLoadSheddingTest` holds two searches inside the use case over real HTTP. A third
gets 503 at once, the two still finish, and without the annotation the test fails.

## Consequences

- **Good:** search reads ~1k trips instead of ~30k, and the database part takes ~16 ms. The matcher
  owns the rules that make the filter safe, and a property test guards them. A full server answers
  quickly with "retry" instead of slowly for everyone.
- **Bad / accepted risk:**
  - **Bengaluru only.** UTM 43N's error grows away from 75°E. A domain `ServiceArea` (the box
    the OSM extract was clipped to) makes publishing and searching outside it a 400, so a point
    the index would misjudge is refused, not silently missed. Another city needs its own zone (a
    per-city SRID column) or geography and its cost.
  - ~1k trips a search is still far more than the ~20 offers shown. If loading them becomes the
    bottleneck at 100/s, the next step is measured, not guessed (experiment 003 §3).
  - The migration rewrites the table under a lock (~40 s at Tier B). Fine for a demo; a live
    system would backfill in batches and build the index `CONCURRENTLY`.
  - A fixed limit has to be retuned when the hardware changes; adaptive limits would not.
  - `CREATE EXTENSION postgis` needs a privileged role on managed hosts; check before using Neon.
- **Revisit when:** search misses its target at Tier B with this in place (then the route storage
  format, or H3); a second city; or the limit needs retuning more than once (then adaptive limits).

## References

- [Experiment 002](../experiments/002-naive-search-tier-b.md) and [experiment 003](../experiments/003-postgis-search.md)
- [ADR-0003](0003-search-index-naive-then-postgis.md); [industry-carpool-practices.md](../case-studies/industry-carpool-practices.md) §8 (BlaBlaCar: PostGIS stage 1, sargable radius, 34×)
- [oss-java-spring-repos.md](../case-studies/oss-java-spring-repos.md): nh-phu/carpool (`geography` + `ST_DWithin`), taximate, VamosTam
- PostGIS FAQ: [geometry or geography](https://postgis.net/documentation/faq/geometry-or-geography/), [big objects performance](https://postgis.net/documentation/faq/big-objects-performance/); [ST_Subdivide](https://www.postgis.net/docs/ST_Subdivide.html); [geometry vs geography benchmark (Coord, 2018)](https://medium.com/coord/postgis-performance-showdown-geometry-vs-geography-ec99967da4f0)
- Spring Framework: [Resilience features (`@ConcurrencyLimit`)](https://docs.spring.io/spring-framework/reference/core/resilience.html); [Core Spring resilience features (blog, 2025-09-09)](https://spring.io/blog/2025/09/09/core-spring-resilience-features/)
- [Netflix concurrency-limits](https://github.com/Netflix/concurrency-limits)

## Update (M3, 2026-12-13): the index must know about time

The GiST index here was on `corridor` alone, and the departure range was a filter after it. With
three days of trips stored, the index returned every nearby trip of every day: 13,906 rows read
for 404 kept, 114 ms. The search answered 49% of riders at 100/s instead of 96%
(experiment 005 §4). M1's test database held one busy day, which hid it.

Migration V6 replaces it with one GiST index on `(expected_departure, corridor)` (`btree_gist`):
5–20 ms for the same query, and 94.5% answered at 100/s again. The rest of this ADR stands.
