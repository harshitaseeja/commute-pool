# 003 · PostGIS search: which index, does it lose offers, and what it holds under load

- **Date:** 2026-12-12
- **What:** M1's search filter (ADR-0007). Experiment 002 showed the naive search loads every trip
  in the time window (~30k at Tier B). Here: (1) which PostGIS design narrows that fastest,
  (2) proof that the chosen filter never hides an offer, (3) the load test again.
- **Data:** the same Tier B trips as experiment 002 (90,042 on 2026-12-13) restored into Postgres
  18.7 + PostGIS 3.7.0 (`postgres/Dockerfile`), plus Tier A (3,632) republished for 2026-12-14.
  `VACUUM ANALYZE` after loading.

## 1. Index designs (SQL only, before writing any Java)

50 rider searches sampled from the Tier B queries file (seeded), at their morning leave times,
default settings (1 km walk, 15 min early to 30 min late, 50% match). Each design is one lateral
query over all 50, warm cache, `EXPLAIN ANALYZE`; per-search time = total / 50. Scripts:
[`003-results/designs-*.sql`](003-results/).

| Design | Per search | Trips returned |
|---|---|---|
| Time window only (experiment 002) | 44 ms | ~32,000 |
| Whole route, `geography`, start within 1 km | **2,830 ms** | 4,153 |
| Whole route, UTM 43N `geometry` (metres), start within 1 km | 162 ms | 4,153 |
| Route split into 16-point pieces, `geography` | 455 ms | 4,153 |
| Route split into 16-point pieces, UTM | 340 ms | 4,153 |
| Whole route UTM, start **and destination** | 113 ms | 1,081 |
| **Simplified route (25 m) UTM, start and destination** | **16 ms** | **1,108** |
| Simplified route UTM, start only | 19 ms | 4,306 |

What each row taught us:

- **`geography` is 17× slower than projected metres** on these long lines (~460 points each):
  every exact distance check is on the spheroid. The PostGIS FAQ says geography is slower; on
  our data the gap was far bigger than the 2–4× reported in a general benchmark (see ADR-0007).
- **Splitting routes into pieces did not help**, against the usual PostGIS advice for big
  geometries. That advice fixes loose bounding boxes. Here the trips found are not false
  positives: 4,153 trips really do pass within 1 km of a typical rider, because Bengaluru's
  commutes funnel through the same corridors. Splitting only multiplied rows (2.9M pieces, a
  437 MB index) and added a de-duplication step.
- **The destination is the selective condition.** A match of at least 50% means the route must
  come within half the rider's straight-line distance of the destination (ADR-0007 gives the
  proof). That cuts candidates 4×.
- The SQL experiment widened the drop radius by 10 m; the code widens every radius by 1% + 1 m
  plus the 25 m tolerance. The candidate counts barely differ.
- **Simplifying the stored line made the exact check cheap.** Douglas–Peucker at 25 m keeps ~31
  of ~460 points (~0.5 KB instead of ~7 KB, so the line sits in the row instead of a TOAST
  table). Widening every radius by the same 25 m keeps the filter safe: it may let a few extra
  trips through, never hide one.

## 2. Does the filter lose offers? (M0 against M1, same database)

The M0 build (time window only) and the M1 build (corridor filter) ran side by side on the same
data; a script ([`compare.py`](003-results/compare.py)) sent both the same searches, cycling
through four settings: defaults; 2 km walk, 20% match, 60 min late; 500 m walk, 80% match; 0%
match, 60 min early. It compares the full offer list: score sequence, and for every score above
the 20-offer cut-off, exactly which trip, pickup and drop.

| Data | Searches | Offers compared | Identical | Trips per search M0 → M1 | One search alone M0 → M1 |
|---|---|---|---|---|---|
| Tier A, 2026-12-14 | 300 | 3,764 | **300** | 1,402 → 134 | 227 ms → 65 ms |
| Tier B, 2026-12-13 | 20 | 376 | **20** | 31,486 → 3,602 | 33.0 s → 8.5 s* |

\* M0 and M1 both ran with a 5-minute statement timeout for this, on a sample that happened to
include the heaviest searches; M1's time includes a SQL experiment running alongside.

The first Tier A run found 20 lists that differed: same trips, same scores, different order.
Many simulated drivers share a road, so offers tie exactly, and `Offer.BEST_FIRST` had no
tiebreak: the order (and, at the 20-offer cut-off, *which* trips made the list) depended on the
order the database returned them. Fixed by making it a total order (earlier pickup, then trip
id); the comparison above treats ties at the cut-off as equal because M0 still has the old order.

## 3. Load test

Same procedure and setup limits as experiment 002 (k6 2.4.0 in Docker on CPUs 6-9, Postgres on
0-2, the API on the host JVM sharing every core; open model; a 20 s warm-up discarded; 60 s per
rate; latency of 200s only). Concurrency limit 16. Tier A ran on 2026-12-14 (its 2026-12-12
morning had passed). The build measured here predates the review fixes in §4, which change
correctness, not the query or its cost. Full k6 summaries in [`003-results/load/`](003-results/load/).

| Data | Rate | 200 | 503 | No response (30 s) | Found a ride | 200s p50 | p95 | p99 |
|---|---|---|---|---|---|---|---|---|
| Tier A | 10/s | 100% | 0% | 0% | 95.3% | 29 ms | 73 ms | 118 ms |
| Tier A | 25/s | 100% | 0% | 0% | 94.1% | 21 ms | 58 ms | 92 ms |
| Tier A | 50/s | 93.7% | 6.3% | 0% | 88.9% | 18 ms | 118 ms | 1,169 ms |
| Tier A | 100/s | 57.9% | 39.1% | 3.0% | 54.6% | 131 ms | 816 ms | 1,585 ms |
| Tier B | 2/s | 45.5% | 54.5% | 0% | 45.5% | 2,690 ms | 5,081 ms | 6,059 ms |
| Tier B | 5/s | 22.3% | 75.3% | 2.3% | 22.3% | 2,733 ms | 5,201 ms | 5,438 ms |
| Tier B | 10/s | 13.0% | 84.0% | 3.0% | 12.7% | 2,977 ms | 4,810 ms | 5,174 ms |
| Tier B | 20/s | 9.6% | 88.4% | 2.0% | 9.5% | 2,627 ms | 5,158 ms | 5,606 ms |

**Against experiment 002:** Tier A went from collapsing at 10/s (p95 5.5 s at 5/s) to every
search answered at 25/s with p95 58 ms; the target (100/s, p95 < 300 ms) is met at ~25–40/s on
Tier A. **Tier B is still far off:** 45% answered at 2/s (1.6% at 1/s before), against 100/s.

### Why Tier B is still slow

- **The candidates are mostly real.** On 40 Tier B searches the matcher turned 35% of candidates
  into offers (≈630 a search, to show 20); 41% failed on timing and 18% went the wrong way. In
  Bengaluru's shared corridors there really are hundreds of valid rides per search. Filtering
  time and direction in the database too could cut candidates at most ~2.8×.
- **Each candidate is expensive to move.** Searched one at a time, M1 takes p50 0.53 s (p90
  1.8 s, ~1,200 candidates, up to 7,300). Under load the 503s take 4–5 s: Postgres (3 cores)
  spends its time decompressing and sending ~13 KB of TOASTed route arrays per candidate, and
  the queries hit the 5 s statement timeout. The concurrency limit sheds only once 16 are in
  flight, which is too late for a database this busy.
- **In the JVM** (JFR, 40 sequential searches): 45% decoding Postgres arrays (`boolean[]` arrives
  as text and its parser calls `ArrayList.remove` in a loop; `float8[]` arrives binary but boxed
  into `Double[]`), 21% building `Route` objects (lists grown, not presized), 28% matching, mostly
  `StrictMath.asin` in the haversine to the destination for every route point. Young GC took
  32 s over the run.
- **2–3% got no answer within 30 s** even with the limit: a search that gets a permit and loads
  thousands of trips has no deadline on its CPU work (experiment 002's finding, still open).

The filter did its job (~1k trips, not ~30k, in ~16 ms of SQL); what remains is the cost of
turning ~1k matching trips into 20 offers: §5.

## 4. Milestone review fixes

An independent review of the M1 code found the space half of the filter sound and one real gap in
the time half: `SearchRides` bounded the walk by assuming every walk goes at least 0.8 m/s, which
the walking port never promised. A slower walking adapter would let the matcher accept a pickup
the SQL window had already excluded. Fixed in the domain (`RideQuery.longestWalk`,
`pickupWindow`; ADR-0007). Also: a service area that refuses points the UTM projection would
misjudge, one SQL function that names the projection, a margin test that fails without the 1%
margin, and a check that the 7th execution of the prepared query (Postgres's generic plan) still
uses the corridor index (21 ms, rider points computed once as InitPlans).

## 5. Top-k (ADR-0008), then a route cache (ADR-0009), then a deadline

**Top-k.** Candidates come back as numbers (distance bounds, length), are loaded best bound first
and the search stops once its twentieth offer beats every bound left. Checked against the build
before it on the same data, same tie-aware comparison as §2:

| Data | Searches | Offers compared | Identical | Trips loaded per search | One search alone |
|---|---|---|---|---|---|
| Tier B | 150 | 2,904 | **150** | 3,063 → 423 | 0.95 s → 0.17 s |
| Tier A | 300 | 3,764 | **300** | 134 → 84 | 37 ms → 28 ms |

**Where the database time went next** (`pg_stat_statements`, a Tier B run at 10/s with top-k):
loading route arrays 85% (mean 485 ms a batch of 164 under load), the candidates query 15%,
bookings ~0%. Postgres sat at ~300% CPU (all three of its cores) while the JVM used under one.
So loading routes was still the cost, now for fewer trips. Routes never change once published,
so the API keeps the ones it loads (ADR-0009): a least-recently-used map, 20,000 routes.

**Load** (same procedure as §3; Tier B day 2026-12-13, Tier A 2026-12-14):

| Build | Data | Rate | 200 | 503 | No response | 200s p50 | p95 | p99 |
|---|---|---|---|---|---|---|---|---|
| top-k | Tier B | 5/s | 100% | 0% | 0% | 123 ms | 656 ms | 1,388 ms |
| top-k | Tier B | 10/s | 96.0% | 4.0% | 0% | 254 ms | 2,671 ms | 6,248 ms |
| top-k | Tier B | 20/s | 35.8% | 60.1% | 4.2% | 1,267 ms | 7,224 ms | 13,992 ms |
| top-k | Tier B | 40/s | 17.2% | 75.3% | 7.6% | 1,292 ms | 6,751 ms | 14,392 ms |
| top-k | Tier A | 50/s | 98.8% | 1.2% | 0% | 34 ms | 210 ms | 510 ms |
| top-k | Tier A | 100/s | 79.0% | 20.3% | 0.7% | 111 ms | 442 ms | 713 ms |
| + cache | Tier B | 10/s | 95.3% | 4.7% | 0% | 244 ms | 2,876 ms | 6,109 ms |
| + cache | Tier B | 20/s | 59.0% | 40.9% | 0.1% | 698 ms | 4,038 ms | 8,056 ms |
| + cache | Tier B | 40/s | 31.3% | 62.8% | 5.8% | 732 ms | 4,487 ms | 7,216 ms |
| + cache | Tier B | 80/s | 15.4% | 73.4% | 11.1% | 725 ms | 5,151 ms | 9,454 ms |
| + cache | **Tier A** | **100/s** | **99.7%** | 0.3% | 0% | **14 ms** | **59 ms** | **163 ms** |
| + deadline | Tier B | 10/s | 99.7% | 0.3% | 0% | 101 ms | 694 ms | 1,179 ms |
| + deadline | Tier B | 40/s | 35.3% | 62.6% | 2.1% | 629 ms | 2,488 ms | 3,421 ms |

k6 summaries: [`load-topk/`](003-results/load-topk/), [`load-cache/`](003-results/load-cache/)
(the `20261212T115111` files are the deadline runs).

- **Tier A meets the target** (100 searches/s, p95 < 300 ms, p99 < 800 ms) with all three.
- **Tier B holds ~10/s**, from 1 search in 61 at 1/s in experiment 002. Still database-bound:
  during the cache run, route loading was 77% of database time (9,859 batches, mean 197 ms), the
  candidates query 22% (mean 43 ms). The cache was too small: Tier B's morning touches ~50k
  different trips, it held 20,000, and kept evicting routes it needed again. A heap histogram
  afterwards: 20,000 routes = 11.0M `RoutePoint` + 11.0M `GeoPoint` objects, ~880 MB, ~44 KB a
  route (the 3 GB "used" in `GC.heap_info` was mostly young-generation garbage).
- **The deadline** (2 s, checked between batches) cut "no response within 30 s" at 40/s from
  5.8% to 2.1% and p99 from 7.2 s to 3.4 s. The remaining 2.1% is not explained by the search
  path (its worst case is ~12 s: the budget plus two 5 s queries); still open.

## 6. Compact routes: the cache holds the whole morning

`Route` now stores five primitive arrays instead of a `RoutePoint` and a `GeoPoint` object per
point (same public API; ADR-0009's update). Heap histogram after a Tier B run: 24,403 cached
routes held 392.6 MB of `double[]` and 12.7 MB of `boolean[]`, **~17 KB a route instead of ~44
KB**. The cache takes a quarter of the heap, so ~63k routes in 4 GB: the whole Tier B morning.

| Data | Rate | 200 | 503 | No response | 200s p50 | p95 | p99 |
|---|---|---|---|---|---|---|---|
| Tier B | 10/s | 100% | 0% | 0% | 52 ms | 331 ms | 816 ms |
| Tier B | 20/s | 100% | 0% | 0% | 31 ms | 100 ms | 192 ms |
| Tier B | 40/s | 99.3% | 0.7% | 0% | 25 ms | 147 ms | 433 ms |
| Tier B | 80/s | 98.0% | 2.0% | 0% | 28 ms | 174 ms | 447 ms |
| **Tier B** | **100/s** | **96.0%** | 3.8% | 0.2% | **44 ms** | **225 ms** | **405 ms** |
| Tier B | 120/s | 79.3% | 17.7% | 3.0% | 97 ms | 350 ms | 628 ms |
| Tier A | 100/s | 99.9% | 0.1% | 0% | 12 ms | 33 ms | 70 ms |

k6 summaries in [`load-compact/`](003-results/load-compact/). The 10/s step includes the cache
warming from empty (the API had just restarted).

- **Tier B at the target rate meets the latency targets** (p95 225 ms < 300, p99 405 ms < 800),
  with 3.8% shed as 503. From experiment 002 (1 search in 61 answered at 1/s), that is the whole
  of M1. 120/s, 20% above target, starts to fail.
- **Database time** (`pg_stat_statements`, the 10–80/s runs): the candidates query is now 83%
  (mean 22.5 ms), route loading 12% (cache misses while warming), the rest ~5%. During 100/s
  Postgres used ~230% of its 300% and the JVM 1–2.4 cores: neither saturated, so the 503s are
  probably the 16-search concurrency limit shedding bursts. Not tuned yet.
- **JVM allocation** (JFR, 100–120/s): `SeatMap.of`'s `int[]` 25%, `Route.position`'s `GeoPoint`s
  23% (the compact route makes points on demand), `Trip.restore`'s two-bookings check 7.5%. The
  JVM is not the bottleneck, so these stay as they are until a measurement says otherwise.

## Found along the way

- **The 5 s statement timeout also applies to migrations.** V3 rewrites every trip row to add the
  generated columns (~40 s on Tier B); the first start cancelled it and rolled back. The migration
  now lifts the cap for its own transaction only (`SET LOCAL statement_timeout = 0`).
- **The official `postgis/postgis` images are amd64-only**, so on this arm64 Mac they would run
  under emulation and distort every number. `postgres/Dockerfile` adds PostGIS from the PostgreSQL
  project's apt repository to the official `postgres:18` image instead; tests build the same file.
- **jqwik's default number generation** keeps two decimals and leans towards the ends of a range,
  so the first version of the search-area property test put most riders on four corners and only
  2% of cases reached an offer. A coverage check caught it; uniform six-decimal coordinates give 14%.

## Reproduce

```bash
docker compose up -d --build
docker compose exec -T postgres psql -U commutepool < docs/experiments/003-results/designs-setup.sql
docker compose exec -T postgres psql -U commutepool < docs/experiments/003-results/designs-run-1.sql
docker compose exec -T postgres psql -U commutepool < docs/experiments/003-results/designs-run-2.sql
# M0 jar on :8082 (long statement timeout), M1 on :8081, then:
python3 docs/experiments/003-results/compare.py http://localhost:8082 http://localhost:8081 data/queries/tier_a.jsonl 2026-12-14 300 1
```
