# Decisions and assumptions for review

Made while building M2 onward without stopping to ask (overnight run, December 2026). Each one
is a call Harshit may want to change. The ADR named next to an entry has the full reasoning;
the rest are small enough to live only here.

Legend: **[A]** assumption about the world or the product, **[D]** design decision,
**[S]** scope cut (built less than the framing doc asked for, and why).

## Process

- **[D] Commit per milestone** on `main`, one short line, no push. The standing instruction
  was "commit everything to local git"; the overnight run had no one to ask.
- **[D] Research before deciding:** each milestone starts with an industry and OSS check written
  to `docs/case-studies/`, and ends with an independent code review whose must-fixes are applied.

## M2 · Live trips

- **[A] Still no login.** Like M0, ids travel in the request: the driver sends `X-Driver-Id`,
  the rider sends `X-Rider-Id` (or `riderId=` on the SSE URL, since `EventSource` can't set
  headers). Ids are random UUIDs, so they work like capability URLs, but anyone who sees one can
  act as that person. Real auth (OTP login, sessions) is out of scope for v1.
- **[D] Trips get a driver id** (`driverId` in the publish body). Old rows get a random one in
  the migration.
- **[D] Start-trip window:** from 15 min before the published departure to 30 min after it.
  Once started, ETAs everywhere (search, booking, live) count from the actual start time
  (framing §8.1: a late start shifts every point equally). Search filters on a new
  `expected_departure` column that becomes the start time.
- **[D] Live transport:** drivers `POST` a fix per report; riders watch over server-sent events.
  The latest position only is kept, in memory (one server) or in Redis with a 30 min TTL
  (several servers), and fanned out in-process or over Redis pub/sub (ADR-0010).
- **[D] Report hygiene** (from the industry check): drop fixes older than 2 min, out of order,
  vaguer than 100 m, or faster than 40 m/s since the last one. Allow phone clocks 30 s ahead.
- **[D] Map matching** is "nearest route point ahead, within 3 km, 200 m tolerance, never
  backwards", not an HMM map matcher. Good enough to place a car on one known polyline.
- **[D] At the pickup:** "arrived" needs the driver's latest fix within **150 m**. No-show needs
  arrival, the driver still there, and **3 min** from the later of arrival and the scheduled
  pickup (Uber's rule; Ola uses 5 min, BlaBlaCar 15). A rider is never a no-show after boarding.
- **[D] PIN:** 4 digits from `SecureRandom`, shown only to the rider. **Locks after 5 wrong
  tries** (Uber's number). **This overrides framing §8.4's "no lockout":** the review showed a
  script could try all 10,000 and fake a boarding, which defeats the PIN's only purpose.
- **[D] Stop numbers:** the API shows `route index + secret per-trip offset` instead of raw
  indices, which gave away the distance from the driver's doorstep (ADR-0011).
- **[D] A rider who never boards stops seeing the car 300 m past their pickup.** Otherwise anyone
  could book a far drop and follow the driver.
- **[D] Riders are told "hasn't started yet" 5 min after the departure.** The driver's start
  reminder runs every minute, once per trip, and is **only logged**: there is no push channel
  (Web Push / FCM) in v1. That's an [S] too.
- **[D] Privacy** (ADR-0011):
  - **Doorstep buffer:** no pickup or drop within 300 m (straight line) of either end of a route.
  - **Zones:** one per driver and place (home and office), radius 400–700 m, centre offset at
    random, drawn at the first Start and kept.
  - **Inside a zone:** riders get a countdown from the schedule only, never from the car's
    progress inside it.
  - **Known leak:** the time from Start to the car appearing at the zone edge.
- **[D] Navigation link:** a Google Maps directions URL from the car to the pickup with one
  waypoint halfway along the driver's route. We don't store route alternatives, so we can't put
  the waypoint where the routes differ, as the framing doc wanted.
- **[S] Calling or texting the driver is not built.** There are no user profiles or verified
  phone numbers to show, and storing phone numbers adds personal data under DPDP. Showing them
  between Start and drop is one endpoint once profiles exist.
- **[S] No live map on the demo page yet.** The API and SSE stream are done and tested end to end
  (`LiveApiTest`). The page view is planned with M4's "watch a trip" replay.
- **[A] Load-test target for live:** 3,000 reports/s. A rider should see a position within 1 s
  p99, and a report should return within 300 ms p99. Both were my choice; the framing doc gave
  only the write rate. Met on one server and on two (experiment 004).
- **[D] Migration V4 locks `trip` for ~66 s** (a generated column rewrites the table). That's
  accepted for a demo database; production would backfill in batches.

## M3 · Honest ETAs and walks

- **[D] Traffic factor:** ten weekday time bands from 1.25 (night) to 2.25 (17:00–20:00),
  computed as TomTom 2025 metro congestion × **k = 1.2**. k corrects for GraphHopper's free flow
  being faster than real empty roads (51.5 vs ~30 km/h). k is my judgement within a 1.0–1.5
  range (ADR-0013).
- **[A] The same bands every day of the week:** there's no weekend data, and the demo is
  weekdays.
- **[S] The manual Google Maps check is not done.** It needs a person at Google Maps: 10 routes
  × 6 "depart at" times. The protocol is in `docs/case-studies/bengaluru-traffic-and-roads.md`.
  Change any band that is off by more than 15%.
- **[D] Real walks come from GraphHopper's shortest-path tree** (`/spt`): one tree per search
  origin, cached, measured to the nearest tree edge within 75 m. If GraphHopper fails, walks fall
  back to straight line × 1.3, with a 10 s circuit breaker (ADR-0012).
- **[D] Real walking is opt-in** (`WALKING_MODE=graphhopper`): on for the demo VM, off by
  default. It costs about 40% of search capacity on this laptop (≈60/s instead of ≈100/s at
  ≥ 93% answered). That's still 1.6× the Tier B peak estimate (37/s), but below the 100/s headroom
  target (experiment 005 §5). The bottleneck is Postgres's 3 cores, not the walking code.
- **[D] Stop rules from road tags:** no stop on bridges, in tunnels, on motorways, or within 50 m
  of either end of one. The driver's app sends a flag per vertex with the route (optional,
  default "may stop"). That closes 7.4% of Tier B route length.
- **[D] New search index `(expected_departure, corridor)` with `btree_gist`** (V6). The M1 index
  on corridors alone got slower with every stored day: 114 ms → 5–20 ms with three days of trips
  (experiment 005 §4). **This also changes M1's ADR-0007 index choice.**
- **[D] Faster haversine** (a series for `asin` at city distances, exact to double precision).
  No measurable gain under load; kept because it's exact and cheap. Easy to revert if you prefer
  plain `Math.asin`.

## M4 · Public demo

- **[S] Nothing is deployed.** Every host needs an account in your name (Oracle, Render, Neon,
  Cloudflare, GitHub secrets). Everything is prepared and documented in `deploy/README.md`.
  Locally checked: the API image builds and runs, and the demo flow works in a browser.
  Not checked: the real hosts, HTTPS, the GitHub workflows.
- **[D] Demo extras sit behind a `demo` Spring profile:** a 3-bookings cap per visitor, ×10
  replays, and retention that deletes trips a day after they depart. All are off by default, so
  running the API locally never deletes your data.
- **[D] "Watch a trip" replays the booking on a copy of the trip, now, at ×10.** A bot driver
  reports positions on a simulated clock and boards the visitor with their PIN. The copy is
  booked full, so it never shows up in anyone's search, and it's deleted after the drop. The
  replay's ETAs are on the replay's clock (the page says so). Up to 20 run at once, one per
  visitor.
- **[D] Retention:** trips (and their bookings) are deleted a day after departure in the demo.
  That keeps the database to one "tomorrow" and keeps no history (DPDP). Configurable;
  `RETENTION_KEEP`.
- **[D] The nightly "tomorrow" is published by the simulator through the public API**, as the
  framing doc says, from a GitHub Actions schedule (or a VM cron line). The routes file comes
  from a GitHub release asset, because GraphHopper can't run in Actions cheaply.
- **[D] Primary host: one Oracle Arm VM** with Caddy (automatic HTTPS), the API, Postgres +
  PostGIS and GraphHopper (real walks). **Fallback: Render (free, Docker) + Neon (free
  Postgres with PostGIS)**, with straight-line walks. Unchanged from the framing doc.
- **[D] Kept Leaflet with OSM's standard tiles,** not OpenFreeMap. OSM's tile policy allows
  light use with attribution, which is what a portfolio demo is. Switching to vector tiles means
  rewriting the page in MapLibre. Worth doing only if traffic grows.
- **[D] `/actuator/health` only** (Spring Boot Actuator), for hosts' health checks. Nothing else
  is exposed.
- **[A] The map page can live on Cloudflare Pages** (`deploy/pages/build.sh`) or be served by the
  API; CORS is configurable and off by default.
- **[D] A boarded rider's view ends at their drop even inside the driver's privacy zone.** They're
  in the car, so the timing tells them nothing new. Riders outside the car still never see an end
  judged from a hidden position.
- **[D] The public demo is rider-only, enforced** (review of M4). Every driver-side write
  (publish, start, positions, arrive, board, no-show) needs `X-Demo-Admin-Token`, which only the
  simulator has. Without it, anyone could fill the database, or drive the demo's cars (their
  driver ids come from a seed in git).
- **[D] Trips are accepted at most 7 days ahead**, everywhere, so retention reaches every trip.
- **[D] Booking and replay writes are limited to 20 a minute per client IP** in the demo. The
  3-booking cap alone doesn't stop a script that invents rider ids. In memory, per server.
- **[D] A replay's copy has the original trip's driver,** so no new privacy zones are drawn per
  replay. The copy is deleted if its start fails, and running replays stop and clean up at
  shutdown.
- **[S] Orphaned privacy zones** (drivers with no trips left) are never deleted. That's tiny
  data, but a real service would expire them.
- **[D] The nightly "tomorrow" is published at 22:00 IST** from the VM's crontab (primary), with
  the GitHub workflow as backup: GitHub switches schedules off after 60 days without repository
  activity.
