# 0005. Persistence with plain SQL (JdbcClient) and Flyway; routes stored as arrays

- **Status:** Accepted
- **Date:** 2026-12-11
- **Deciders:** Harshit, Claude

## Context

The `Trip` aggregate (ADR-0002) must be saved and loaded, including under `SELECT … FOR UPDATE`
for booking. A trip is small (≤ 6 seats, a handful of bookings) but its route has ~200–800
densified points (50 m apart over 10–40 km). Search (ADR-0003) will later add PostGIS queries.

## Decision drivers

- The locking SQL must be explicit and reviewable.
- Domain classes stay free of persistence annotations (the enforcer forbids them anyway).
- Routes load fast: search loads many trips per request in the naive scan.
- Schema changes are versioned and repeatable for the nightly demo reset.

## Options considered

### Option A: JPA / Hibernate with separate entity classes and mappers (buckpal, SvenWoltmann)
- **Pros:** most common in Spring jobs; generated SQL for simple CRUD.
- **Cons:** lazy loading and dirty checking are not needed for a small aggregate; the lock and
  the route storage are custom SQL anyway; another layer of behaviour to learn before the
  behaviour we care about (library's README makes the same argument).

### Option B: Spring Data JDBC
- **Pros:** aggregate-oriented, no lazy loading.
- **Cons:** maps aggregates by convention onto tables; our domain constructors are private with
  factories, and arrays plus `FOR UPDATE` still need custom queries.

### Option C: `JdbcClient` with hand-written SQL and a small mapper
- **Pros:** every statement visible; `FOR UPDATE`, `lock_timeout` and later `ST_DWithin` are
  plain SQL; no proxies.
- **Cons:** more mapping code; no automatic change tracking.

### Route storage: one row per point vs arrays on the trip row
- One row per point: ~800 rows per trip, 80M rows a day at Tier B; loading a route is a range scan.
- **Five parallel arrays** (`lat`, `lon`, `offset`, `free_flow_s`, `stoppable`) on the trip row:
  one row per trip, loaded in one read, ~30 KB per trip. Postgres arrays are native and the JDBC
  driver maps them to Java arrays.

## Decision

**Option C with arrays.** `JdbcClient`, Flyway migrations in `app/src/main/resources/db/migration`,
and the densified route stored as arrays on `trip`, restored exactly (no re-densifying, since
booking intervals are point indices: ADR-0002). Postgres 18, READ COMMITTED (the default), with
the `FOR UPDATE` as the first statement of the booking transaction.

Rules the adapter follows, most of them added after the independent review:

- **Every write checks it happened.** Inserts use `ON CONFLICT (id) DO NOTHING` and look at the
  row count: 0 rows means "id taken", reported as such, never a silent success. This also makes
  two identical publishes racing each other safe: the second waits for the first, writes nothing,
  then compares.
- **The lock refuses to run outside a transaction** (it would end with its statement).
- **Lock timeout 2 s, statement timeout 5 s, pool of 20 connections with a 2 s wait.** Virtual
  threads let Tomcat accept thousands of requests; the pool, not the thread count, is the limit,
  and an exhausted pool answers 503 with `Retry-After` instead of hanging.
- **Corrupt stored data is a server fault.** A trip that fails `Trip.restore` raises
  `CorruptTripException` (500) when loaded directly, and is logged and skipped by search, so one
  bad row can't break every search near it.
- **The schema forbids what it cheaply can:** NULL array elements, seats outside 1..6, empty
  stretches. A booking past the end of its route is caught on load, not by the schema.

## Why not the others

- **A:** its main features solve problems this aggregate doesn't have, and hide the SQL we most need to see.
- **B:** closer, but our arrays and lock still need custom SQL, so it adds a mapping convention without removing SQL.
- **One row per point:** 800× more rows for data that is always read whole.

## Consequences

- **Good:** the booking transaction is four visible SQL statements; demo resets are `flyway clean` + seed.
- **Bad / accepted risk:** arrays aren't queryable spatially; PostGIS (ADR-0003) will add a
  `LINESTRING` column next to them when the naive scan falls over.
- **Revisit when:** we need partial route reads, or JPA becomes necessary for a job-relevance reason worth an ADR.

## References

- [oss-java-spring-repos.md](../case-studies/oss-java-spring-repos.md) §2.1 (library "(No) ORM"), §4 rec. 4
- ADR-0002, ADR-0003, ADR-0004
