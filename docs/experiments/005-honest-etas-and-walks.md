# 005 · Honest ETAs and walks: what stop rules, traffic and real walking change

- **Date:** 2026-12-13
- **What:** M3 (ADR-0012, ADR-0013). How much the three changes alter what riders are offered,
  and what they cost under load:
  - stop rules from road tags, plus M2's doorstep buffer;
  - time-of-day traffic factors;
  - walks measured on the footpath network.
- **Data:** the Tier B routes regenerated with stop flags (90,042 trips, `data/routes/tier_b_m3.jsonl`),
  published for 2026-12-15. The M1 Tier B trips (2026-12-13, no stop flags, no doorstep buffer)
  are still in the database, as are 2026-12-12/14 Tier A days: 216k trips in all.
- **Searches:** 500 rider searches sampled from the Tier B queries file (seed 5), each run once
  per configuration against an API restarted in that configuration
  ([`005-results/compare_modes.py`](005-results/compare_modes.py), `summarise.py`, `paired.py`).

| Config | Walking | Traffic |
|---|---|---|
| A | straight line × 1.3 | empty roads (factor 1) |
| B | footpath network (GraphHopper `/spt`) | empty roads |
| C | straight line × 1.3 | time bands (ADR-0013) |
| D (M3) | footpath network | time bands |
| E | straight line × 1.3, on the M1 trips (no stop rules, no doorstep buffer) | empty roads |

## 1. Stop rules: how much of the road they close

Over all 90,042 regenerated routes (1.23 million km), **7.4% of route length is no-stop**:
bridges, tunnels and motorways (4.4% on a 300-trip sample with GraphHopper path details), plus
the 50 m ramp buffers at their ends. **89% of trips have at least one no-stop stretch.** Script:
[`005-results/road_tags.py`](005-results/road_tags.py).

The first version measured 9.7%. Its buffer marked whole neighbouring segments, and on straight
roads those run to hundreds of metres. The code review caught it, and the buffer is now cut at
exactly 50 m. The searches in §2–§5 ran on trips published with the wider buffer, so they
slightly overstate what stop rules cost.

Effect on offers (E vs A, all with straight-line walking): the best offer's median walk goes
from **126 m to 208 m**. Riders can no longer be picked up at the driver's doorstep, on flyovers
or in underpasses. This comparison is not perfectly controlled. E and A are different
publications of the same plans, re-routed a few days apart, so some routes differ. Most of the
shift is the doorstep buffer: a commute's start is where its neighbours live.

## 2. Traffic bands (C vs A)

- The best offer is the same trip in **83%** of searches.
- For those, the pickup ETA moves later by a median **+1.1 min** (p10 +0.6, p90 +3.6).
  - It's small because most best pickups are a few kilometres from the driver's start, where
    a factor of 2 adds only a few minutes.
  - Drops, further along, move more (not measured separately).
- Offers found: unchanged (100% of searches find at least one).

Whether the new ETAs are right is **not** tested here: that needs real trips, or the manual
Google Maps check (ADR-0013).

## 3. Real walks (B vs A)

- **Real walks are longer than the straight line by a median of 1.25×** (p10 1.03, p90 1.56,
  over 8,580 offered pickups). The old fixed 1.3 was a fair average but wrong for any one walk:
  **40% of walks are longer than 1.3×**, and some are much shorter.
- The best offer is the same trip in **76%** of searches: real walks reorder offers in a quarter
  of searches.
- 2 of 500 searches (0.4%) find no offer at all once walks are real.

**A fix found here.** The first adapter measured walks only to the tree's nodes (junctions). 5%
of offered pickups were more than 75 m from any node: mid-block on long roads, so wrongly
"unreachable". The tree now keeps each node's parent (GraphHopper's `prev_*` columns) and
measures to the nearest point on any tree edge.

## 4. A regression found on the way: the search index forgot about time

At the first M3 load test, even config A answered only **49%** at 100 searches/s, against M1's
96%. `pg_stat_statements` showed the candidates query at 365 ms (M1: 22 ms). `EXPLAIN ANALYZE`:

- The GiST index on route corridors returned **13,906 trips near the corridors from every day
  stored**, and the departure filter threw away 13,502 of them.
- M1's test database held one busy day, so the index looked time-selective. It never was.

**Fix (V6):** one GiST index on `(expected_departure, corridor)`, using `btree_gist`. The same
query now takes **5–20 ms** (rows removed: 1,973), and config A is back to **94.5%** at 100/s
(p95 251 ms, p99 484 ms), as at the end of M1. This is the most important finding here. Any
real system stores days of future trips, so an index on space alone gets slower every day you
keep.

## 5. What real walking costs under load

| Config at 80 searches/s (warm, back to back) | Round 1 | Round 2 |
|---|---|---|
| C, straight line + bands | 93.5% answered, p99 569 ms | 98.5%, p99 414 ms |
| D, footpath walks + bands | 69.9%, p99 1,196 ms | 78.9%, p99 952 ms |

Capacity at ≥ 93% answered: **C about 100/s, D about 60/s** (D at 60/s: 93.5–94.6% answered,
p95 406–488 ms). The Tier B peak estimate is 37/s (framing §9), so D still has 1.6× headroom,
but it misses the 100/s headroom target that C meets.

Where the cost is, and what we tried:

1. **The first tree index took half the API's CPU** (JFR): a haversine for every node in 25
   grid cells, through a `HashMap` with boxed `Long` keys, for every candidate pickup. Rewritten
   with flat local metres and a primitive-array grid: tree lookups fell to ~5% of CPU. **Answered
   at 100/s went from 32% to 52%.**
2. **A global lock on the tree cache** (every walk took it): replaced with a lock-free map. No
   measurable change.
3. **`Math.asin`** (Java has no hardware shortcut for it) was the top CPU frame. A 4-term series
   is exact to double precision for city distances. Kept, being exact and cheap, but **no
   measurable change**.
4. One at a time, D is only ~15% slower than C (31 ms vs 25 ms median). It examines ~17% more
   trips per search (mean 880 vs 760): longer real walks fail the radius and time window more
   often, so top-k fills later.
5. **Postgres, pinned to 3 cores, runs at ~2.5 cores in both C and D at 80/s.** The extra
   trip loads push it past the knee of the queueing curve, and latency multiplies. Every
   component shares one laptop (API, Postgres, GraphHopper, k6), and run-to-run spread is ±10
   points, so we don't claim more precision than "D's capacity is about 60/s here".

**Decision:** real walking stays opt-in (`commute-pool.walking.mode=graphhopper`), on for the
demo VM and off by default. Where capacity matters more than walk accuracy, the straight line
is the cheaper, still-safe choice (search's bounds hold either way). The real fix for D's
capacity is more database capacity, or a cheaper candidates query, not more Java tuning: the
candidates query is 84% of database time.

## 6. What this does not show

- That the traffic factors match reality (no real trips; manual check pending).
- That footpath walks match what people really walk (OSM footpath coverage in Bengaluru varies;
  footpaths along major roads are often missing or unusable).
- Search quality beyond the best offer and offer counts. Tier B's density means nearly every
  search fills its top 20, so "found an offer" can't separate the configurations. The
  differences are in which offers and in what order.
