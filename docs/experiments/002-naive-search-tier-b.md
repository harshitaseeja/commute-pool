# 002 · Naive search under load: where it breaks, and why

- **Date:** 2026-12-11
- **What:** the M0 search (ADR-0003 step 1): load every trip that could be driving in the rider's
  time window, then run the matcher on each.
- **Data:** simulator scenarios `tier_a` (3,632 trips on 2026-12-12) and `tier_b` (90,042 trips on
  2026-12-13), routed by GraphHopper 11.1 over the pinned Bengaluru OSM extract
  (`routing/README.md`), published through the API. `VACUUM ANALYZE` after loading.
- **Load:** k6 2.4.0 in Docker, constant arrival rate (open model), random rider searches from the
  scenario's queries file. A 20 s warm-up at the first rate, discarded; then 60 s per rate. Full k6
  summaries in [`002-results/`](002-results/).
- **Target** (framing §9, ADR-0006): 100 searches/s at the Tier B morning peak (an estimated ~37/s
  plus headroom), p95 < 300 ms, p99 < 800 ms.

## Setup limits (read the numbers with these in mind)

- **Not isolated.** k6 is pinned to Docker CPUs 6-9 and Postgres to 0-2, but the API runs on the
  host JVM, which shares all 10 cores (4 performance, 6 efficiency) with the Docker VM. The
  flash-sale-engine stack was running but idle (~10% of one core in total).
- **Small samples at low rates:** p99 at 5/s is ~3 samples. The direction is clear; exact tails are not.
- **Latency is reported for 200s only** (`ok_*`); 503s answer fast after the 2 s pool wait or the
  5 s statement timeout and would flatter a combined percentile.

## Results

| Data | Rate | Achieved | Dropped by k6 | 200 | 503 | No response (30 s) | Found a ride | 200s p50 | 200s p95 | 200s p99 |
|---|---|---|---|---|---|---|---|---|---|---|
| Tier A | 5/s | 5.0/s | 0 | 99.0% | 1.0% | 0%* | 94.7% | 231 ms | 5,508 ms | 6,209 ms |
| Tier A | 10/s | 10.0/s | 0 | 41.8% | 55.2% | 3.0%* | 40.0% | 5,692 ms | 7,366 ms | 8,247 ms |
| Tier A | 25/s | 25.0/s | 0 | 18.4% | 79.2% | 2.4%* | 17.3% | 5,787 ms | 7,402 ms | 8,189 ms |
| Tier A | 50/s | 50.0/s | 0 | 9.3% | 81.7% | 9.0%* | 8.9% | 5,832 ms | 7,412 ms | 8,303 ms |
| Tier B | 1/s | 1.0/s | 0 | 1.6% | 98.4% | 0% | 1.6% | 2,771 ms (1 sample) | | |
| Tier B | 2/s | 2.0/s | 0 | 0.8% | 99.2% | 0% | 0.8% | 5,050 ms (1 sample) | | |
| Tier B | 5/s | 5.0/s | 0 | 0% | 91.0% | 9.0% | 0% | – | – | – |

\* The Tier A runs reported these as "other". A follow-up probe at 50/s that logged every one
showed they were all k6 request timeouts (error 1050): no response within 30 s.

**At Tier B the naive search serves essentially nothing, even at 1 search/s**, against a target
of 100/s: 1 of 61 searches succeeded. At Tier A volume (25× fewer trips) it holds 5/s with a good
median but already misses the p95 target by 18×, and collapses at 10/s. The break was the
expected outcome (framing §14); these are the numbers.

## Why: the candidate set, not the matching

- **The time window is not selective.** For a morning-peak search, "could be driving in the
  window" matches **29,809 of 90,042 trips** (33%). Every one is loaded with its whole route
  (~13 KB stored, ~300 points) and matched, for each search.
- **Even finding them is slow, because of how duration is stored.** The second condition reads
  each trip's last free-flow second out of its route array, which Postgres must fetch and unpack
  (TOAST) for every candidate row:

  | Query (same window) | Rows | Execution |
  |---|---|---|
  | Departure range only (index) | 30,218 | 41 ms |
  | Departure range + duration from the array | 29,809 (409 removed) | 548 ms |

  The condition costs 13× the time and removes 1.4% of the rows.
- **The JVM spends its time loading routes, not matching them.** A Java Flight Recorder profile
  during a Tier A 5/s run (517 CPU samples), by the first frame in our code or the Postgres driver:

  | Where | Samples | Share |
  |---|---|---|
  | Postgres driver decoding `float8[]` arrays | 266 | 51% |
  | `TripRows` turning arrays into a `Route` | 105 | 20% |
  | Socket reads | 37 | 7% |
  | Matching (`Distance.meters`, haversine) | 23 | 4% |
  | Seat map | 8 | 2% |

- **Overload has no deadline.** Each query is capped (5 s statement timeout, 2 s pool wait), but
  the CPU work after them (decoding and matching thousands of trips) is not. Once the CPU
  saturates, some searches run past 30 s, and the server keeps working for clients that have
  already given up.

## What this means for M1

1. **Filter by place inside the database**, so a search loads tens of trips, not tens of
   thousands: PostGIS `ST_DWithin(route_geometry, rider_start, radius)` on a GiST index, plus
   departure (ADR-0003 step 2). This is the measured reason the ADR asked for.
2. **Store each trip's duration as a plain column**, so the time condition never unpacks a route.
3. **Shed load early:** a cap on concurrent searches (or a per-request deadline) that answers 503
   immediately when full, instead of letting every request slow down together.
4. **Re-measure before touching the route format.** Array decoding dominates only because ~1000×
   too many routes are loaded. If it still matters after step 1, consider a packed `bytea`.
5. Matching itself is fast enough; it isn't what to optimise.

Fixed during this run: a query cancelled by the statement timeout returned 500; it is now a 503
with `Retry-After` (`StatementTimeoutTest`).

## Reproduce

```bash
docker compose up -d && routing/run-graphhopper.sh &   # then start the API (app module)
simulator/sim.sh tier_b routes && simulator/sim.sh tier_b queries
simulator/sim.sh tier_b publish --day=2026-12-13
loadtest/run-search.sh tier_b 2026-12-13 60 1 2 5
```
