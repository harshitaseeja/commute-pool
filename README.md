# commute-pool

A carpool backend for Bengaluru: match commuters to drivers already going their way, with seats
booked per stretch of the route, live trips and privacy for drivers. Built to learn backend
engineering: build the naive version, break it with a load test, fix it with a measured reason,
write down why.

Java 25 · Spring Boot 4.2 · Postgres 18 + PostGIS · Redis (optional) · GraphHopper · k6

## What it does

- **Drivers** publish a trip (a routed polyline, departure, seats), press Start, and report their
  position. At each pickup they board the rider with a 4-digit PIN, or mark a no-show after a
  grace period.
- **Riders** search from a start to a destination at a leave time. Offers show the pickup, the
  driver's ETA there, match %, km left and walk. A booking holds seats over just its stretch
  `[pickup, drop)`, so a seat freed at one stop is sold again at the next. After the Start, riders
  watch the car live (server-sent events) until their drop.
- **The rider page** (`app/src/main/resources/static/`, ADR-0014): pick places from a list of
  Bengaluru names or the map, compare rides with an itinerary and the road drawn, book, then
  watch the car live or replay tomorrow's trip at 10×. Plain ES modules, no build step.
- **Privacy:** no pickups within 300 m of a route's ends, stop numbers that don't reveal the
  distance from the driver's start, and per-driver privacy zones with offset centres. Inside a
  zone the car is never shown, and nothing riders see changes with its movement there.

## Numbers (one laptop; details in `docs/experiments/`)

| | Result |
|---|---|
| Last seat, 20 riders at once (001) | naive: oversold in 10/10 runs; row lock: exactly 1 booking every run |
| Search, Tier B (90k trips), naive scan (002) | 1 search in 61 answered at 1/s |
| Search after PostGIS corridors, top-k, route cache (003) | 96% at 100/s, p95 225 ms, p99 405 ms |
| Live positions (004) | 3,000 reports/s, rider sees it in 6 ms p50 / 52 ms p99, ~half a core |
| Search with real footpath walks and traffic (005) | ≈60/s at ≥ 93% (≈100/s with straight-line walks) |
| Match rate at demo density (006) | 93% of searches find a ride (98% with a 2 km walk) |
| Postgres paused 30 s (006) | live positions unaffected; searches refused (69% in < 0.1 s, the rest after the 2 s pool wait); answering again within a second |
| Redis paused 30 s, two servers (006) | reports fail fast (503 in 0.5 s); fresh positions as soon as it's back |

## Layout

Hexagonal, enforced by ArchUnit tests:

| Module | What | Depends on |
|---|---|---|
| `domain` | trips, seats, matching, live-trip rules, privacy. Plain Java, no framework | nothing |
| `application` | use cases and the ports they need (`Trips`, `LiveFeed`, `WalkingDistance`…) | domain |
| `app` | Spring Boot: HTTP and SSE, JDBC/PostGIS, Redis, GraphHopper adapters, config | both |
| `app/…/static` | the rider page: ES modules (`js/`), styles, the place list (`data/places.json`) | the API |
| `simulator` | an API client: routes trips with GraphHopper, publishes them, load-tests the live path | the API |

## Run it locally

```bash
docker compose up -d postgres            # Postgres 18 + PostGIS on :5442
./mvnw -q package -DskipTests
java -jar app/target/app-0.1.0-SNAPSHOT.jar   # API and map page on http://localhost:8081
```

Demo extras (replays, the booking cap): `SPRING_PROFILES_ACTIVE=demo`. Real walks need GraphHopper
(`routing/README.md`, then `WALKING_MODE=graphhopper`). Several API servers:
`docker compose up -d redis` and `LIVE_TRANSPORT=redis`. Tests: `./mvnw verify` (Docker needed) and `node --test app/src/test/js/` for the page's logic.

## Where the thinking is

- `docs/00-problem-framing.md`: users, rules, scale targets, milestones.
- `docs/adr/`: one decision per file, with the options we turned down and why.
- `docs/experiments/`: every load test and what it changed.
- `docs/case-studies/`: how others do it (Uber, BlaBlaCar, Gojek, Strava's privacy zones…).
- `docs/learnings.md`: what we learned, in our own words.
- `docs/case-study.md`: the whole story on one page; `docs/retrospective.md`: what we'd change,
  and the design at 10× and 100×.
- `docs/decisions-for-review.md`: calls made during the overnight build, for review.
- `deploy/`: hosting on a free VM, or Render + Neon.
