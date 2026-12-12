# 0008. Search loads candidates best-first and stops when the rest can't make the list (top-k)

- **Status:** Accepted
- **Date:** 2026-12-12
- **Deciders:** Harshit, Claude

## Context

ADR-0007's corridor filter did its job: at Tier B a search's database filter takes ~16 ms and
returns ~1,200 trips instead of ~30,000. The load test still failed (experiment 003 §3): 45% of
searches answered at 2/s, against a target of 100/s. Three measurements explain why:

- **The candidates are mostly real.** 35% of them become offers, about 630 per search, of which
  we show 20. Bengaluru's commutes share a few corridors. A perfect database filter for time and
  direction would remove at most ~59% of candidates (2.4×).
- **Each candidate is expensive to load.** A route is ~13 KB of TOASTed arrays. Under load,
  Postgres (3 cores) spends its time decompressing and sending them, and queries hit the 5 s
  statement timeout. In the JVM, 45% of samples go to decoding arrays and 21% to building
  `Route` objects.
- **Matching is the smaller part** (28% of samples).

So the work is proportional to how many trips get loaded, and most of the trips loaded could
never reach the top twenty.

## Decision drivers

- **Exact results.** The rider sees the same twenty offers as if every candidate were matched
  (the ADR-0007 rule: never hide an offer, and never swap a better one for a worse one).
- Less work per search on *both* the database and the JVM.
- No new systems, and no memory that grows with the number of trips.
- Learning value: a classic algorithm, applied with a proof.

## Options considered

### Option A: cache routes in the API's memory
- **Pros:** routes never change after publishing, so caching is safe; the database would send
  ids and bookings only; decoding happens once per trip.
- **Cons:** matching every candidate stays; at ~0.12 ms each that alone is ~15 cores at 100/s.
  The cache grows with the trips in play: ~37 KB per route as objects today, so ~1 GB+ of heap
  at the Tier B morning peak, and 10× that at Tier C. Each API instance holds its own copy.

### Option B: top-k with score bounds (the threshold idea)
- **Pros:** cuts loading *and* matching. The database returns, for every candidate, lower bounds
  on how close its route comes to the rider's start and destination, and its length: numbers,
  no routes. From those the domain bounds the best score that trip could reach. Candidates are
  loaded best bound first, in growing batches (32, 64, … 512), and the search stops once the
  twentieth-best offer found scores strictly more than the next bound. Measured beforehand
  (30 Tier B searches): it needs to load ~25% of candidates overall, and as few as 1% in dense
  corridors.
- **Cons:** a second query per batch; rejection counts cover only the trips loaded (the "why no
  rides?" breakdown is unaffected, since a search with fewer than twenty offers loads everything);
  the bound needs a proof and tests.

### Option C: filter time and direction in the database too
- **Pros:** removes candidates the matcher would reject (41% on timing, 18% wrong way).
- **Cons:** at best 2.4× fewer candidates; approximating "when does the car pass the rider" in SQL
  (measures on the line, ranges inside circles) is intricate to make safe.

### Option D: a compact route format (packed `bytea`, no compression)
- **Pros:** cheaper to send and decode per trip.
- **Cons:** a constant factor (~2–3×), a migration, and a format of our own to maintain.

### Option E: load only the N nearest candidates
- **Pros:** trivial.
- **Cons:** hides better offers further down the list. Rejected by the first driver.

## Decision

**Option B.** It is the only option that cuts every cost at once and keeps exact results. It is
also how search engines do it: Lucene's block-max WAND (Elasticsearch 7.0) skips documents whose
maximum possible score can't enter the top k, and reported 3–7× faster term queries. It made the
same trade we did: exact top hits, but no exact total count.

**The bound** (`SearchBounds.bestScore`, domain): rankScore is `match × ride / (walk + ride)`.
- The walk is at least the straight line to the route.
- The drop's distance to the destination is at least the route's closest approach, which caps
  the match.
- The ride is at most the route's length.

The score rises as the match grows, the walk shrinks and the ride grows, so these bounds give a
maximum. The adapter turns PostGIS distances to the simplified corridor into safe lower bounds:
subtract the 25 m tolerance, then divide by the projection margin of 1.01. The length is a stored
generated column, `route_meters`.

**The stop rule** (`BestOffers.beatsEvery`): stop only when the list is full and its worst offer
scores **strictly** more than the next bound. An equal score could still win on the tiebreaks
(earlier pickup, then trip id).

**Proof that it works:**
- A property test checks that no offer ever exceeds its bound.
- Use-case tests compare top-k with matching everything. One of them is a deliberately loose
  bound: cars full from halfway, beside the rider. "Stop when twenty are in hand" fails it, and
  that mutation was run.
- On the real data, the old and new builds gave identical offers for 150 Tier B and 300 Tier A
  searches (2,904 and 3,764 offers). Tier B loaded 3,063 → 423 trips per search, and a single
  search took 0.95 s → 0.17 s on average.

## Part 2: a time budget per search

Experiment 002 found that the CPU work after the queries had no limit; with top-k a search also
makes several queries (one per batch), each capped at 5 s but not in total. Under overload some
searches ran past the client's 30 s timeout.

**Decision:** `SearchRides` takes a budget (`commute-pool.search.budget`, default 2 s), checked
before each batch; past it, the search throws `SearchTooSlowException`, answered 503 with
`Retry-After` and logged. Worst case: the budget, plus the batch in progress, plus the candidates
query (each capped at 5 s).

- **Why throw, not return the offers found so far:** those may not be the best twenty, and the
  rider couldn't tell. The ADR-0007 rule (exact results) wins; "busy, retry" is honest.
- **Why 2 s:** well past the p99 target (800 ms) and well short of what a person waits.
- **Accepted risk:** a search heavy by nature (few offers, so every candidate is loaded; see
  consequences) fails the same way on every retry, so its `Retry-After` misleads. The log line
  makes that visible; the fix would be C (fewer candidates) or a cheaper load (ADR-0009).
- **Measured** (experiment 003 §5): at Tier B 40/s, "no response within 30 s" fell from 5.8% to
  2.1% and p99 from 7.2 s to 3.4 s. The remaining 2.1% lies outside the search path; open.

## Why not the others

- **A:** matching cost alone misses the target, and memory grows with the city. Revisit it if,
  after B, the database still dominates.
- **C:** a smaller, harder win; B already skips most of what C would remove when offers are
  plentiful.
- **D:** a constant factor; worth it only if loading still dominates after B.
- **E:** gives wrong answers.

## Consequences

- **Good:** work per search follows how many trips can still compete, not how many pass the
  rider. Search stays exact, and the proof is in the tests.
- **Bad / accepted risk:**
  - Searches with few offers, or where many candidates fail on timing, still load most
    candidates. C helps exactly those.
  - `tripsConsidered` now counts trips loaded; a new `tripsSkipped` counts the rest.
  - The bound ignores time and seats, so it is loose for full cars and badly timed trips. It
    stays correct, just less effective.
- **Revisit when:** a load test shows most searches loading most candidates (then C), or the
  database still bottlenecks at target load (then A or D).

## References

- [Experiment 003](../experiments/003-postgis-search.md) §3 (why Tier B was still slow) and §5 (top-k)
- [ADR-0007](0007-route-corridor-filter-and-load-shedding.md) (the filter this builds on)
- Elastic: [Faster retrieval of top hits in Elasticsearch with block-max WAND](https://www.elastic.co/blog/faster-retrieval-of-top-hits-in-elasticsearch-with-block-max-wand); [More skipping with block-max MAXSCORE](https://www.elastic.co/search-labs/blog/more-skipping-with-bm-maxscore)
- R. Fagin, A. Lotem, M. Naor, "Optimal aggregation algorithms for middleware", PODS 2001 (the threshold algorithm)
