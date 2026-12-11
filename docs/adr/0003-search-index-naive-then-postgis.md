# 0003. Search index: naive scan, then PostGIS, then H3 only if measured

- **Status:** Accepted
- **Date:** 2026-12-11
- **Deciders:** Harshit, Claude

## Context

Search answers "which trips pass within walking distance of this rider, around this time?". The
framing doc first assumed we'd go from a naive scan straight to our own space-time index
(H3 res-9 cells × 5-minute slots, ~15M entries a day at Tier B). The industry review
([industry-carpool-practices.md](../case-studies/industry-carpool-practices.md) §8) found that
BlaBlaCar does the first stage of its matching inside PostGIS, and that fixing that index cut
their matching cost 34×. One of the surveyed Java repos also matches with `ST_DWithin`.

Scale: Tier B, ~100k trips a day, peak search load in the morning rush, heavily skewed through
Silk Board, the ORR and Hebbal.

## Decision drivers

- Build the naive version first and replace it only with a measured reason (project rule).
- Least new infrastructure; Postgres is already the source of truth.
- Learning value.

## Options considered

### Option A: naive scan → H3 × time slots (the original plan)
- **Pros:** full control; constant-time cell lookups; teaches a custom index.
- **Cons:** a second copy of every route to keep in sync; ~15M rows a day to write and expire;
  we would be building what PostGIS already gives us, before measuring that we need to.

### Option B: naive scan → PostGIS → H3 only if a load test demands it
- **Pros:** a GiST index on the route `LINESTRING` plus `ST_DWithin(route, rider_start, radius)`
  and a B-tree on departure is one migration, no sync job, and the same transaction as booking.
  `ST_LineLocatePoint` gives the position along the route. Industry precedent (BlaBlaCar).
- **Cons:** spatial index tuning is its own skill (BlaBlaCar's 34× came from fixing a wrong one);
  the hot corridors may still overload it at Tier B.

### Option C: a dedicated geo store (Redis GEO, Elasticsearch geo_shape)
- **Pros:** fast; horizontally scalable.
- **Cons:** another system to run on a free-tier VM; dual writes; zero-spend hosting makes this costly in RAM.

## Decision

**Option B.** M0 ships the naive scan. The first Tier B load test that breaks it is the measured
reason to add the PostGIS index. H3 is built only if a later load test shows PostGIS can't keep
up, and the ADR that adds it must cite those numbers.

## Why not the others

- **A:** commits to the most complex option before measuring the simpler one.
- **C:** adds a system and dual writes for a problem Postgres may already solve.

## Consequences

- **Good:** fewer moving parts; one database to back up and reset nightly.
- **Bad / accepted risk:** Neon (the fallback host) must support PostGIS; it does as an extension,
  but this is checked before relying on it.
- **Revisit when:** p99 search latency or DB CPU at Tier B load misses its target with the PostGIS index in place.

## References

- [industry-carpool-practices.md](../case-studies/industry-carpool-practices.md) §8
- [oss-java-spring-repos.md](../case-studies/oss-java-spring-repos.md) §1 (nh-phu/carpool, taximate, VamosTam use PostGIS)
- Framing doc §9 and §14
