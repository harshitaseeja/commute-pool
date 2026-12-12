# 0006. Demo data and load tests: offline GraphHopper routes, a Spring Boot simulator, k6

- **Status:** Accepted
- **Date:** 2026-12-11
- **Deciders:** Harshit, Claude

## Context

M0 ends with a Tier B load test of the naive search (framing §14). That needs three things we
don't have: realistic driver routes across Bengaluru, a way to publish ~100k of them through the
API, and rider searches to fire at it. Framing §10 already fixed the shape: seeded and
scenario-driven, routes computed offline, the simulator is an API client that never writes to the
database. It also needs **targets**: framing §9 gives volumes but no service levels, and a load
test without a target can't fail.

## Targets (Tier B, morning peak)

Our assumptions, to be replaced by measurements if we ever get real usage:

- 100k driver trips a day; half of them (50k) in the morning band, 07:00–10:45, with departures
  normally distributed around 08:45 (σ 40 min), as in the simulator scenarios.
- 1.5 searching riders per morning driver trip (75k riders), 3 searches each (first search plus
  tweaks): **225k morning searches**, a mean of ~17/s over the band.
- The busiest 15 minutes of that distribution hold ~15% of the morning: **~37 searches/s**.
- A third of riders book: 25k bookings, **~4 bookings/s** in the busiest 15 minutes.
- **Targets carry headroom over those peaks**, for the guesses above being wrong and for the
  hot corridors: 100 searches/s (~2.7×) and 20 bookings/s (~5×).

| What | Target at peak |
|---|---|
| Search latency | p95 < 300 ms, p99 < 800 ms at 100 searches/s |
| Booking latency | p99 < 300 ms at 20 bookings/s |
| Errors | none except 409 (seat taken) and 503 (with `Retry-After`) |
| Oversell | zero, ever |

## Options considered

### Routes
- **A. Straight lines between home and work:** free, instant, and useless: no real road overlap, so
  matching would be tested on fiction.
- **B. GraphHopper as a local server** (11.1, already downloaded, Bengaluru extract already
  clipped): the `car` profile with contraction hierarchies answers a route in milliseconds; the
  simulator calls its HTTP API. The same process is the future foot-routing adapter (framing §11).
- **C. GraphHopper embedded as a library** in a Java tool: no server, but a large new dependency
  tree in our build.
- **D. OSRM in Docker:** fast, but a second routing engine to learn for no gain (ADR-0001 notes GraphHopper).

### Simulator
- **A. Python script:** the learn-backend default and quicker to write, but a second language in
  this repo, and the scenario types written twice.
- **B. A Spring Boot console app (`simulator` module):** scenario YAML binds to typed
  `@ConfigurationProperties` records with no new library; `RestClient` for the API and
  GraphHopper; a runnable jar. Same stack, more Spring practice.

### Load generator
- **A. k6 from its Docker image**, as in project 1 (`grafana/k6:2.4.0`, already cached): an *open*
  model (constant arrival rate), so requests keep coming however slow the server gets, which avoids
  coordinated omission.
- **B. Gatling (Java DSL):** JVM-native, but a new tool and download for the same numbers.

## Decision

**Routes B, simulator B, load generator A.** The simulator has three commands:

1. `routes`: sample trips from a scenario (seeded), route each through GraphHopper, write a
   JSON-lines file under `data/` (git-ignored; regenerated from seed + scenario + the pinned OSM
   extract recorded in `routing/README.md`).
2. `publish`: `PUT` every trip to the API, in parallel. Idempotent, so it can be re-run safely.
3. `queries`: sample rider searches (seeded) into a file k6 reads.

Drivers take GraphHopper's fastest route. Alternative routes need GraphHopper without contraction
hierarchies (much slower), so they wait until a milestone needs them.

## Why not the others

- **Routes A:** tests matching against roads that don't exist. **C:** a heavy dependency for what
  an HTTP call does. **D:** a second engine for nothing.
- **Simulator A:** two languages for one model of the city.
- **Load B:** a new tool where a known one gives the same open-model numbers.

## Consequences

- **Good:** every run is reproducible from seed + scenario; the load test exercises the real HTTP
  path, the lock and the database.
- **Bad / accepted risk:** GraphHopper must be running to generate routes (a script starts it);
  Tier B data (~100k routes) takes minutes to generate and ~2 GB of Postgres.
- **Revisit when:** a milestone needs alternative routes, or the load generator itself becomes the bottleneck.

## References

- Framing §9 (scale), §10 (demo data), §14 (milestones)
- flash-sale-engine ADR-0007 (k6, open model)
