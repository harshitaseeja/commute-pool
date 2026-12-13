# 0011. Driver privacy: kept zones with offset centres, no doorstep stops, no in-zone signal

- **Status:** Accepted
- **Date:** 2026-12-13
- **Deciders:** Harshit, Claude (decided by Claude during the overnight run; see
  `docs/decisions-for-review.md`)

## Context

A commute starts and ends at home or the office. Riders see the car live (ADR-0010), and search
shows pickup points and ETAs. The framing doc (§8.3) already asks for a privacy zone around the
driver's start, offset and with a varied radius, kept per driver. Open problem 5 adds that search
could return a pickup at route point 0: the driver's exact start, to anyone who searches.

The attack to design against is Dhondt et al. (CCS 2022): the hidden location was found for 85%
of Strava's privacy zones, and for 55% even at a 1 km radius. **Its main input is how far the
activity travelled inside the zone**, not the zone's shape. Regenerating zones per trip makes it
worse, because averaging many zones narrows the centre down (case study §7).

## Decision drivers

- Never reveal a driver's start or end point, in search results or live.
- Leak nothing that changes with the car's movement inside a zone.
- Keep pickups for the neighbours case (framing §8.3, point 4).
- Store no home addresses.

## Options considered

### Search results
- **A doorstep buffer: no stops within 300 m (straight line) of either end of the route
  (chosen).** Applied at publish, through the existing `StopPolicy` port, so matching needs no
  change. Covers the evening trip's end (home) as well as the morning's start.
- **No stops anywhere inside the driver's zones:** kills the neighbours case, and zones don't
  exist until the first Start.
- **Show pickups everywhere, as M0 did:** reveals the doorstep.

### Live view inside a zone
- **Schedule-based coarse countdown (chosen):** "on the way, ~N min" in 5-minute steps,
  counted from the Start and the free-flow schedule, never from in-zone progress.
- **Progress-based countdown (the first build):** ticks down as the car moves inside the zone.
  That is exactly the in-zone distance the attack needs, so it was replaced the same day.
- **Nothing at all until the car leaves the zone:** safest, but the rider can't tell "started"
  from "not started", which the framing doc requires.

### Zones
- **One zone per driver and place, drawn once and kept (chosen):** radius uniform in 400–700 m;
  the place uniform by area anywhere at least 150 m inside the edge. Zones are drawn at the first
  Start for each end of the route that no existing zone shields, and stored as centre + radius
  only. Each driver ends up with a home zone and an office zone.
- **Per trip:** gives an averaging attack many samples.
- **Centred on the place:** the centre gives it away.

## Decision

All three chosen options, plus:
- The server drops in-zone positions before fan-out: a `Moved` event for a hidden fix carries
  no coordinates (`LiveEvent.Moved.of`), on the wire to Redis too (tested).
- The navigation hint's waypoint is dropped if it falls inside a zone.
- **Stop numbers instead of route indices** (found in review). Points are 50 m apart, counted
  from the start, so an index is the distance along the road from the doorstep. The API shows
  `index + offset`, where the offset is an HMAC of the trip id with a server secret. Order and
  gaps survive; the start doesn't. Only the driver is told the offset.
- **Nothing in the stream changes with in-zone movement:** no ends judged from hidden moves, and
  heartbeats only on a timer, not per report.
- **Zones are drawn under a per-driver advisory lock**, so two trips starting at once can't draw
  two random zones around the same home. Their intersection would narrow it down.
- **A rider who never boards stops seeing the car 300 m past their pickup,** so a booking can't
  be used to follow a driver.

## Why not the others

- No stops inside zones: loses real matches for nothing the doorstep buffer doesn't already cover.
- Progress-based countdown: leaks the attack's main input.
- Per-trip zones: enable the averaging attack.

## Consequences

- **Good:** search never shows a point within 300 m of a route end. Live, a rider learns two
  times: when the driver started, and when the car appeared at the zone edge. Never where it was
  inside.
- **Bad / accepted risk:**
  - **The time from Start to appearing at the edge still leaks roughly how far the car drove
    inside the zone.** A rider on the same commute every day could average it. Hiding it would
    need a random delay on the "started" signal, or no signal until the car leaves the zone; both
    hurt the product. We accept it for v1 and list it as a known weakness.
  - Riders' own pickups inside a zone are still shown to them (the neighbours case). That rider
    learns the pickup's street, which they can see anyway.
  - Trips published before M2 keep their old stop flags (no doorstep buffer); new ones have it.
- **Revisit when:** there are real users. Then also look at what a search result reveals about
  the driver in general (open problem 5).

## Amendment (2026-12-13): the road between pickup and drop in search results

Search showed each offer's pickup and drop only, so the map joined them with a straight line.
Each offer now also carries the route **from its pickup to its drop**, as an encoded polyline
(Google's format, which Google Directions, OSRM and Mapbox all use), simplified to within 5 m
(Douglas–Peucker).

- **Why this is safe:** it's the road the rider would see from the car anyway, and it starts and
  ends at stops, which are never within 300 m of a route end (the doorstep buffer). Nothing
  before the pickup or after the drop is sent.
- **What it adds for someone mining searches:** many searches along one trip could stitch its
  stops together into most of the route between the two buffers. Pickups already gave that away
  point by point, so the path adds shape, not reach.
- **Accepted:** a route that doubles back past its own start could draw a path through the
  buffer. Live, positions inside a zone are hidden; a search-time path isn't clipped, because
  zones don't exist until the first Start. Rare enough to accept for v1, under the same
  "revisit when there are real users" as the rest of this ADR.
- **Rejected: a separate `GET /trips/{id}/path?from=&to=` fetched on click.** It saves bytes
  only for offers nobody opens, and it lets a caller ask for any range of stop numbers, including
  ones no search ever offered, so it would need its own guard.

## References

- Dhondt, K., et al. "A Run a Day Won't Keep the Hacker Away: Inference Attacks on Endpoint
  Privacy Zones in Fitness Tracking Social Networks." ACM CCS 2022.
- [`case-studies/live-location-practices.md`](../case-studies/live-location-practices.md) §7
