# 0012. Real walks from a shortest-path tree; stop rules from the route's own road tags

- **Status:** Accepted
- **Date:** 2026-12-13
- **Deciders:** Harshit, Claude (decided by Claude during the overnight run; see
  `docs/decisions-for-review.md`)

## Context

Until M3 a walk was the straight line × 1.3, and a car could stop anywhere on its route
(framing §6.4). M3 asks for honest walks and, if the data allows, stop rules from OpenStreetMap
tags (framing §14, open problem 2).

The matcher asks the `WalkingDistance` port for the walk from the rider's start to each candidate
pickup: dozens to hundreds of calls per search, all from **one origin**. Our GraphHopper 11 (open
source) has foot routing, but no matrix API. It does have `/spt`, which returns every node
reachable from one point within a distance, with the walking distance to each.

For stops, 300 Tier B routes measured with GraphHopper's path details: 4.1% of the length is on
bridges, 0.2% in tunnels, 0.1% on motorways (experiment 005 §1). The case study checked the
landmark structures in OSM: the Electronic City elevated road, the Hebbal and Silk Board flyovers,
the ORR grade separators and most underpasses are tagged (case study bengaluru-traffic-and-roads §4).

## Decision drivers

- One routing call per search, not per pickup: search must stay within its 2 s budget at
  100 searches/s (ADR-0007, ADR-0008).
- The walk must never be shorter than the straight line (the search bounds rely on it). The
  matcher already enforces this.
- Search must keep working when GraphHopper is down, and on hosts without it (framing §11).
- A flyover above a road you can stop on: only the route itself knows which of the two the car is on.

## Options considered

### Walking
- **`/spt` tree per search origin, cached (chosen).** One request of 20–70 ms returns 1–6k nodes
  within 2 km; each pickup is then a grid lookup (nearest node within 75 m, plus the straight
  line from it).
- **`/route` per pickup:** 50–300 requests per search; far too slow.
- **A precomputed H3 table** (framing §11 fallback): ~850k cell pairs, ±175 m, and needs the H3
  native library. Kept as the idea for a host without GraphHopper; we use straight line × 1.3 there.
- **Embedding GraphHopper as a library in the API:** no network hop, but 1–2 GB of graph in the
  API's heap, and the API would need the OSM import to start.

### Stop rules
- **Flags on the route the driver publishes, from the routing engine's details (chosen).** The
  driver's app already gets the route from a routing engine; `road_environment` and `road_class`
  come with it. Each vertex carries `stopAllowed` for the road from it to the next.
- **A server-side geometric check** ("near a bridge way → no stop"): wrong exactly at the
  junctions that matter. The road under the Silk Board flyover is a metre away from the flyover
  in 2D.
- **Server-side map matching of the published route** (GraphHopper `/match` with details):
  correct, but a heavy call per publish, and the API would need GraphHopper to accept a trip.

## Decision

- `GraphHopperWalking` fetches `/spt?profile=foot&distance_limit=2075` once per origin, with each
  node's parent, so the tree is a set of edges. It keeps up to 500 trees (oldest out first: FIFO,
  so reads take no lock). Concurrent first calls for an origin share one request. A walk ends at
  the nearest point on a tree edge within 75 m. Walking time is metres / 1.3 m/s, as before.
- Whenever the tree can't answer, the walk comes from the straight line × 1.3. That way the
  adapter never hides an offer the fallback would show:
  - **GraphHopper fails, times out or sends garbage** (1 s covers headers and body): fallback,
    plus a circuit breaker that skips GraphHopper for 10 s.
  - **GraphHopper refuses one origin (4xx), or its tree is an island** (< 10 edges): fallback
    for that origin only, for 10 min. Everyone else is unaffected.
  - **No tree edge lies within 75 m of the pickup:** fallback. The tree holds only
    shortest-path edges, so a missing street is "don't know", not "no way".
- `commute-pool.walking.mode`: `graphhopper` locally and on the VM; `straight-line` (the default)
  where no routing server runs.
- **Stops:** no stop on bridges, in tunnels, on ferries or motorways, or within 50 m of either end
  of one (ramps are seldom tagged). The 50 m is cut exactly, with a vertex inserted inside long
  segments. `stopAllowed` is optional in the API (absent means yes), so older
  clients and routes still work. The doorstep rule (ADR-0011) applies on top.

## Why not the others

- `/route` per pickup: one HTTP call per candidate pickup can't fit the search budget.
- H3 table: an approximation plus a native dependency, for a host we don't run yet.
- Embedded GraphHopper: gigabytes of heap in every API server.
- Geometric stop check: wrong under flyovers, where it matters most.
- `/match` per publish: correct, but a routing server becomes a hard dependency of publishing.

## Consequences

- **Good:** walks follow real footpaths; numbers in experiment 005. Cars no longer offer
  pickups on flyovers or in underpasses: 7.4% of Tier B route length.
- **Cost:** real walking lowers search capacity on our laptop from about 100 to about 60
  searches/s at ≥ 93% answered (experiment 005 §5). So it's opt-in.
- **Bad / accepted risk:**
  - The stop flags are the driver's app's claim. A client that sends none gets stops everywhere
    except the doorsteps, which was M2's behaviour.
  - A few structures carry only `layer` tags. The 50 m buffer catches their ends, not their
    middles.
  - The tree is from the rider's exact start. A rider whose start moves by a metre between
    searches pays for a new tree.
- **Revisit when:**
  - Searches come from many distinct origins faster than GraphHopper serves trees (watch the
    fallback count).
  - We need walks at the drop too (match % uses the straight line: framing §6.2).

## References

- GraphHopper `/spt` (shortest path tree) and path details (`road_environment`, `road_class`)
- [`case-studies/bengaluru-traffic-and-roads.md`](../case-studies/bengaluru-traffic-and-roads.md) §4
- [`experiments/005-honest-etas-and-walks.md`](../experiments/005-honest-etas-and-walks.md)
