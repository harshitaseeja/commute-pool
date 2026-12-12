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
