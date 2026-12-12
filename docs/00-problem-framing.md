# 00 · Problem framing

> Status: **accepted (2026-12-11)**, after a long design discussion between Harshit and Claude.
> Everything below is decided unless it sits in §13 *Open problems*. Language and stack:
> [ADR-0001](adr/0001-java-spring-boot.md).

## 1. The problem in one paragraph

Every weekday morning, thousands of cars leave HSR Layout for the Outer Ring Road, Manyata or
Electronic City with three empty seats, while people living a few streets away go the same way
by auto or bus. **commute-pool** matches riders to drivers who are *already* going their way. The
driver never detours. The rider decides how far they will walk to the pickup and how close to
their destination the car has to get them. If the car only covers part of the trip, the rider
gets off at the last useful point and finishes some other way. The hard parts are spatial and
temporal: finding, among thousands of routes, the few that pass near *you*, near *your* time, and
head towards *your* destination; and keeping seats correct when they are booked per stretch of
the route, not per trip.

## 2. Users

| User | Wants | v1 surface |
|---|---|---|
| **Driver** | Fill empty seats on a trip they are making anyway, without detours or surprises | Publish a ride, start the trip, see bookings |
| **Rider** | Get most of the way to work cheaply, with a predictable pickup | Search, book seats, track the driver after start |
| **Demo visitor** (portfolio) | See the system work in 30 seconds | Rider-only demo over all of Bengaluru with simulated drivers |

## 3. How this differs from existing apps

Carpooling for daily commutes already exists in India, so we are not inventing the category:

- **Hopr** (Rapido, launched in Bengaluru in 2025): hosts list seats on their commute, guests
  request a seat on the same route, no detours, corporate verification. No visible
  route-match control. ([YourStory](https://yourstory.com/2025/08/rapido-launch-car-bikepooling-services-new-app-hopr))
- **Quick Ride:** already has a route-match % filter, including a maximum match option; its blog
  treats above 90% as a good match. How the % is computed isn't public.
  ([Quick Ride blog](https://blog.quickride.in/filter-options-on-quick-ride-now-better-and-easier/))
- **sRide:** matches on the single route Google Maps suggests; users can't choose alternatives.
  ([sRide](https://sride.co/))

What we do differently:

1. **The driver picks their actual route** from alternatives, so matching uses the road they
   will really drive.
2. **Match % means "how close the car gets *you*"**, and a partial match is a deliberate plan to
   finish by another mode, not a failed search.
3. **The rider sets the pickup distance** (and later the mode used to reach it).
4. **Seats are counted per stretch of the route**, so a seat freed at one stop is reused after it.

A full prior-art write-up goes into `docs/case-studies/`.

## 4. Words we use (ubiquitous language)

| Term | Meaning |
|---|---|
| **Trip** | A driver's published journey: route, departure time, seat capacity |
| **Route** | The road path the driver chose, as a polyline |
| **Offset** | Distance along the route from its start. Every point on the route has one. |
| **Start / Destination** | Where the rider is (usually home) and where they want to end up |
| **Pickup / Drop** | Points on the route where the rider gets in and out. Pickup offset < drop offset. |
| **Pickup radius** | The furthest the rider will travel to reach a pickup, measured along a walking route |
| **Match %** | How close the car gets the rider to their destination (§6.2) |
| **Leave time** | When the rider wants to leave home |
| **Time window** | How early or late a pickup ETA may be relative to the leave time |
| **Booking** | A rider's claim on N seats over the interval [pickup, drop) of a trip |
| **Stoppable point** | A point on the route where a car may stop. In v1, every point (§6.4). |
| **Car share** | How much of the rider's progress towards the destination the car does, rather than their own walk (§6.2) |
| **Trip PIN** | A 4-digit code the rider tells the driver on boarding; proves they got in (§8.4) |

## 5. Functional scope (v1)

**Driver**
- Enter start A, destination B and departure time; choose one of the **alternative routes**; set seats.
- Seat count is **fixed once published**.
- Press **Start trip** when leaving. This turns on live location for booked riders.
- Enter the rider's **trip PIN** when they get in (§8.4).
- Mark a rider as **no-show** after the grace period at their pickup.

**Rider**
- First search asks only **start, destination and leave time**. Everything else uses optimistic defaults.
- After the first results, the rider can tweak **time window, pickup radius and minimum match %**.
- Each offer shows: pickup point, **driver ETA at pickup (one time, not a range)**, drop point and
  three numbers side by side: **match %, km left to the destination, walk in metres**. A map shows
  the drop point and destination together.
- Offers are listed best first by a rank score that penalises a long walk for a short ride (§6.2).
- Book **one or more seats instantly**.
- After the driver starts: live driver position (§8.3) and an **Open in Google Maps** button for a real traffic estimate.
- Call or text the driver between Start and drop.

## 6. Matching rules

### 6.1 Pickup
A trip can pick up a rider when **at least one stoppable point on its route** satisfies all four:

1. it is within the rider's pickup radius, **measured along a walking route**, not a straight line;
2. the rider can get there in time: leave time + walk time vs the driver's ETA at that point, inside the time window;
3. it comes before a valid drop point on the route (pickup offset < drop offset) that passes the
   match rules of §6.2, which also rules out drivers going the other way. A pickup is only
   chosen if such a drop exists after it: the matcher tries pickups in preference order and takes
   the first that leads to a real offer;
4. the driver isn't due there before the rider could possibly arrive (search time + walk).

The straight-line circle is used only as a cheap first filter. A walking route is never shorter
than the straight line, so the filter can't drop a real match; the exact walking check removes the false ones.

### 6.2 Match %
```
match % = (d(start, destination) − d(drop, destination)) / d(start, destination)
```
"How close the car gets you", from the rider's point of view. 100% means the car drops you at your
destination. The rider doesn't care about the driver's trip, so nothing about the driver's own
destination appears here. A pickup behind the rider (walking away from the destination) is
naturally penalised by this formula.

- `d(drop, destination)` is the **straight-line distance** in v1. It can be optimistic (e.g. a
  drop point across Bellandur lake); the map view of drop point and destination is the honest
  correction. Distance is computed behind one port (`DistanceToDestination`), so switching to
  road distance later doesn't touch matching.
- The best drop point for a pickup is the point after it that minimises `d(drop, destination)`,
  **among the points the car still has seats to reach** (§7).

**The walking problem, and what we do about it (decided after the industry review).** The formula
gives credit for walking: walk 700 m towards the destination, ride 50 m, and it says 75%. Waze
found the ratio of walking to riding was one of its strongest signals for whether a carpool
actually happens ([case study](case-studies/industry-carpool-practices.md), §2). So:

1. **Show three numbers, not one:** match %, km left, walk metres. The rider judges.
2. **Filter:** the drop must be closer to the destination than the pickup, and the **car share**
   must be at least 50%:
   ```
   car share = (d(pickup, destination) − d(drop, destination)) / (d(start, destination) − d(drop, destination))
   ```
   i.e. of all the progress the rider makes, at least half comes from the car. The 700 m walk /
   50 m ride case has a car share of ~7% and is dropped.
3. **Rank** by `match × ride / (walk + ride)`: how close the car gets you, discounted by how much
   of your own movement is on foot. No tuned weights; a placeholder to revisit with the match-rate
   metric (§14).

Quick Ride's match % is two-sided (the driver also sees how much of their route is shared). That
matters for cost-sharing, which is out of scope, so we keep ours one-sided.

### 6.3 Time
- The rider enters a **leave time** (from home). There is no "arrive by" in v1.
- Default time window: pickup ETA from **15 min before to 30 min after** leave time + walk time.
  Earlier pickups are shown so the rider can choose to leave earlier.

### 6.4 What v1 deliberately keeps simple
- **No detours.** Pure overlap with the published route.
- **No minimum shared distance.**
- **Any point on the route is a stoppable point.** `canStopAt(point)` exists and always returns
  true. OSM tags (`bridge`, `tunnel`, `highway=motorway`, `layer`) can switch it on later.
- **One result per trip.** If the route passes the rider's area more than once (e.g. an ORR
  U-turn), v1 takes the shortest walk **among pickups that lead to a valid offer**. Pickup order
  is a swappable strategy; a proper rule is an open problem.

## 7. Seats and booking

- A booking holds `seats` over the **half-open interval `[pickup, drop)`**. A rider dropped at
  Silk Board and another picked up at Silk Board don't overlap, so the seat is reused.
- Intervals are stored as **route-point indices**, not metres, so "dropped where the next rider
  is picked up" is an exact integer comparison (ADR-0002).
- **Booking algorithm:** lock the trip row (`SELECT … FOR UPDATE` with a `lock_timeout`), load its
  bookings **after** taking the lock in the same transaction, find the busiest point within the new
  interval, and insert if `busiest + requested ≤ capacity`. A plain row lock is right here because
  contention is per trip (a handful of riders), unlike project 1's single hot SKU.
- The check lives in the **`Trip` aggregate** (`trip.book(...)`), which owns its bookings and
  capacity, so the locked row and the seat rule are the same object (ADR-0002). Unit- and property-tested.
- **Every booking has a status from day one.** v1 writes `CONFIRMED` and `NO_SHOW`. Whether a
  booking holds a seat is asked as `occupiesSeatAt(now)`, so later features add statuses, not
  algorithms: `CANCELLED` (cancellations), `PENDING` with an expiry (driver approval, like project
  1's lease). The lock is never held while a lease is pending.
- **Instant booking.** No driver approval in v1.
- **Multi-seat bookings** allowed, and **one active booking per rider per trip**: more seats go in
  that one booking, not a second one. A no-show doesn't count, so the rider can book again.
- **Capacity can't change** after publishing.
- **No cancellations in v1**; the model supports them.
- **Booking always re-checks.** Search results may be stale; the booking path never trusts them.
  Besides seats, it refuses a stretch whose pickup the driver has already passed (same ETA rule as search).
- **Booking is idempotent.** The client sends a booking id it generated; a retry after a timeout
  returns the existing booking instead of booking twice (ADR-0002).

## 8. ETAs and live trips

### 8.1 Where ETA errors come from
1. **Late or early start:** shifts every point equally. Fixed by the *Start trip* signal.
2. **Traffic:** grows along the route and is **biased early**, because routing engines assume empty roads.
3. **Earlier stops:** each pickup or drop before yours adds a minute or two.
4. **Late riders:** the driver's wait is inherited by everyone after them.

### 8.2 Before the trip starts
Search ETA = driver's published departure + free-flow routing time × **a time-of-day factor**.
The factor is **measured, not guessed** (see §13): a starting value from the TomTom Traffic Index
for Bengaluru, checked against a small manual sample of Google Maps "depart at" times vs our
free-flow times, recorded in `docs/experiments/`. Later, our own trips (actual vs predicted) can
replace it with a learned factor.

### 8.3 After the driver presses Start
- The driver's phone shares its GPS position; booked riders see it live.
- **Privacy zone:** near the driver's starting point, riders get only "Driver has started ·
  arriving in ~N min". The server drops positions inside the zone before fan-out; the client never
  receives them.
- **Hardening the zone** (decided after the industry review). Researchers found the hidden home
  for up to 85% of Strava's privacy zones, using the distance data that leaks inside them
  (Dhondt et al., 2022; [case study](case-studies/industry-carpool-practices.md), §7). A daily
  commute from the same start is the worst case, so:
  1. **Offset centre, varied radius:** the zone is centred a random distance from the real start,
     with a radius of about 400–700 m. Both are drawn **once per driver** and kept, not per trip,
     so averaging many commutes doesn't reveal the home.
  2. **Trim the route line:** the part of the route inside the zone is cut before the route is
     sent to riders, in search results and in the live view.
  3. **Coarse countdown:** "~5 min", "~10 min", not minute by minute.
  4. **Pickups inside the zone stay allowed** (the neighbours case). The pickup point itself is
     shown to that rider, which reveals no more than they already see from the street.
- **Open in Google Maps:** a free Maps URL from the driver's live position to the rider's pickup,
  with **0–1 waypoints** placed on the stretch where the driver's chosen route differs from the
  alternatives, so Google follows the same road. No Google API, no API key.
- Sharing with a rider stops when they are dropped. Only the **latest position** per trip is kept
  (in memory or Redis, with a TTL); **no location history**.
- **Known web-app limitation:** a browser can't send GPS reliably from the background while the
  driver navigates in Google Maps. Positions are sent whenever our page is in the foreground;
  reliable background tracking is the reason a native app would exist later.

### 8.4 When things slip
- **Driver doesn't start:** push nudge at the departure time; riders see "Driver hasn't started yet" after 5 minutes.
- **Contact:** rider and driver see each other's **real phone numbers between Start and drop**.
  Production would use number masking (relay numbers), which costs money, so it is out under the zero-spend rule.
- **Trip PIN:** each booking gets a 4-digit PIN. The rider tells it to the driver on boarding and
  the driver enters it. That is proof the rider got in, which settles no-show disputes (Uber India
  added the same PIN in 2020; case study §7). A wrong PIN is just rejected; no lockout in v1.
- **Late rider:** the driver waits a fixed **~3 min grace period**, then can mark the rider **no-show**
  (allowed only when the driver's GPS is at the pickup, and never after a correct PIN). v1 just
  records it; no penalty.

## 9. Scale

| Tier | Area | Trips a day | Role in this project |
|---|---|---|---|
| A | HSR Layout + corridor | ~1k–5k | Demo volume |
| **B** | **All of Bengaluru** | **~100k** | **Design target; load-tested locally** |
| C | Multi-city | ~1M | Design-only write-up |

Back-of-envelope at Tier B:

- **Search index, in order (ADR-0003):** (1) a naive scan of every trip in the time window;
  (2) **PostGIS**: a GiST index on the route `LINESTRING`, `ST_DWithin` to the rider's start and
  `ST_LineLocatePoint` for the position along the route, plus a B-tree on departure time;
  (3) our own **H3 cells × 5-minute slots** only if a Tier B load test shows PostGIS can't keep up.
  BlaBlaCar runs the first stage of its matching on PostGIS, and fixing that index cut its cost
  34× (case study §8). For reference, the H3 option is ~150 cells per trip at res 9 (~175 m
  across), ~15M entries a day. Whatever the index, trips stay the source of truth and seats stay out of it.
- **Live location:** a few thousand trips in progress at peak, one position every ~10 s, so
  **~1–3k writes a second**, each fanned out to 1–3 booked riders.
- **Skew matters more than volume.** Morning trips pile through Silk Board, the ORR and Hebbal;
  those cells decide how the index behaves, like project 1's hot SKU. Load tests must reproduce that skew.

**Targets at the Tier B morning peak** (our assumptions, derived in ADR-0006): the estimated peak is
~37 searches/s and ~4 bookings/s; with headroom, we aim for 100 searches/s with p95 < 300 ms and
p99 < 800 ms, and 20 bookings/s with p99 < 300 ms; no errors but 409 (seat taken) and 503
(retry); zero oversell, ever.

The demo runs **Tier A volume over a map of all of Bengaluru**.

## 10. Demo and simulated data

- **A simulated "tomorrow":** the demo always holds one full weekday (IST). Search is prefilled with
  "Leave at 8:30 am tomorrow"; any time can be chosen.
- **Live tracking as a replay:** "Watch a trip" plays a booked trip at ~10× speed through the real fan-out path.
- **Where trips go:** a hand-picked, weighted list of ~10 home areas (HSR, Koramangala, BTM,
  Bellandur, Sarjapur Road, …) and ~10 work hubs (ORR tech parks, Manyata, Electronic City,
  Whitefield), with points scattered a few hundred metres around each. Drivers get an evening
  return trip, so a driver's day is consistent.
- **Seeded and reproducible:** seed + scenario file (e.g. `tier_a.yaml`, `tier_b.yaml`) give the same trips every time.
- **The simulator is a client:** it publishes trips, books seats and streams GPS through the public
  API, never writing to the database directly.
- **Routes computed offline** on the laptop and shipped as data.
- **Shared state:** visitors book seats in a shared demo, with a cap of 3 bookings per visitor and
  a **nightly reset job** that loads the next "tomorrow".
- **Rider-only at first.** Visitor-as-driver (simulated riders booking your published ride) is a later milestone.

## 11. Hosting (zero spend)

- **Rule:** no spending. A card is acceptable only for verification on an account that **cannot
  bill** unless explicitly upgraded. Pay-as-you-go accounts (AWS, GCP, Azure, Fly.io) are out.
- **Portable by design:** the same container images run on the laptop, the primary host and the fallback.
- **Primary: Oracle Always Free Arm VM.** Routing engine, Postgres, Redis and the API on one
  always-on box. Risks: free Arm limits reportedly halved in 2026, idle reclamation, capacity shortages.
- **Fallback: Render (API) + Neon (Postgres).** No card. Render sleeps after 15 min idle (~1 min
  cold start); the portfolio page sends a wake-up request when the case study opens. No keep-alive cron.
- **Ports that make both hosts work:**
  - **Walking distance:** live foot routing on the VM (primary) or a **precomputed H3 table**
    (fallback): walking metres between every res-9 cell and its neighbours within 2 km, ≈ 850k rows,
    ~30 MB for all of Bengaluru, precise to about ±175 m.
  - **Live-location fan-out:** in-process (single instance) or Redis pub/sub (several instances, Tier B tests).
- **Other pieces:** nightly job on GitHub Actions; frontend and map tiles on Cloudflare Pages
  (OpenFreeMap or self-hosted PMTiles, terms to check).
- Harshit does all sign-ups.

## 12. Out of scope for v1

Payments · ratings and KYC · chat · detours · driver approval · cancellations · arrive-by search ·
multi-mode trip planning (bus or metro for the rest of the trip) · traffic APIs · recurring trips ·
native app · number masking · visitor-as-driver in the demo · per-trip driver wait budget.

**Real-world constraints we note but don't build for** (from the industry review, case study "Things we haven't thought of"):
- **Legality in Karnataka.** In 2023 the state transport department questioned app-based
  carpooling in private (white-board) cars, and two drivers were fined Rs 5,000 each. The minister
  said there were no plans to ban carpooling, but apps must operate within the law. Our demo
  takes no payments, so it stays clear; a real launch would need legal advice first.
- **India's data protection law (DPDP).** The rules were notified in November 2025, with most
  duties applying about 18 months later (around May 2027). We already collect little (no location
  history, latest position only); a real launch would need consent, purpose and deletion flows.

## 13. Open problems

Not decided on purpose. Each needs a proper look before we choose.

1. **Route passes the rider's area twice** (ORR U-turns, loops): how to choose and score pickups.
   Related, found in M0 tests: because the time window is measured from when the rider reaches
   the pickup, a longer walk can turn a too-long wait into an acceptable one (see `docs/learnings.md`).
   Should the rule prefer "short walk, leave later" instead?
2. **Stoppable points:** how good Bengaluru's OSM tagging of flyovers and underpasses is.
3. **Traffic factor:** the measured value, and whether one factor per time band is enough.
4. **Caching settings tweaks:** search once with the loosest settings and filter locally when tightened?
5. **Privacy beyond location:** what a search result reveals about the driver, and who can see which trips.
   Found in the M0 review: search can return a pickup at route point 0, which is the driver's exact
   start, to anyone who asks. The privacy zone (§8.3) must cover search results too, not just live positions.
6. **Fairness of waiting:** every minute a driver waits for a late rider is paid by every later rider.
7. **Driver wait budget and approval:** a per-trip wait that shifts later ETAs; a seat hold with a lease.
8. **Road distance for the drop point** instead of straight line, and when it's worth the cost.
9. **Lookups for prior art:** Maps URL waypoint limits, map tile terms, any public Bengaluru commute data.
10. **Routing engine:** OSRM or GraphHopper (Java, alternatives, road-environment details). Decided in the architecture ADR.

## 14. How we build it

The project 1 way: **build the naive version, break it with a load test, fix it with a measured reason.**

### Milestones

| # | Milestone | Delivers |
|---|---|---|
| **M0** | Naive end to end | Matching domain; HTTP API on Postgres with the row-locked booking; search that **scans every trip in the time window**; offline route generation (GraphHopper); the seeded simulator (an API client); a plain map page. Ends with a **Tier B load test** expected to break the scan |
| **M1** | Search that scales | PostGIS route index, justified by M0's numbers; load test again. H3 only if PostGIS falls over in turn (ADR-0003). **Done:** corridor filter, top-k, route cache, load shedding (ADR-0007–0009); Tier B meets p95/p99 at 100/s with 3.8% shed (experiment 003) |
| **M2** | Live trips | Start trip, GPS ingest (~1–3k writes/s at Tier B), fan-out to booked riders (in-process, then Redis), privacy zone (live and in search results), Google Maps link, trip PIN, no-show, nudges; load test of the live path. **Done:** HTTP reports in, SSE out, latest position only, Redis pub/sub across servers (ADR-0010); kept offset zones, doorstep buffer, no in-zone signal (ADR-0011); 3,000 reports/s with riders seeing positions in 6 ms p50 / ~160 ms p99 (experiment 004). Contact numbers and push left out (decisions log) |
| **M3** | Honest ETAs and walks | Measured traffic factor (experiment), real foot-routing adapter (live or precomputed H3 table), stop rules from OSM tags if the data allows. **Done:** TomTom-based weekday bands (ADR-0013; manual Google check pending), walks on GraphHopper's shortest-path tree with a straight-line fallback, no stops on bridges, tunnels or motorways (ADR-0012), and a time-aware search index found on the way (experiment 005) |
| **M4** | Public demo | Simulated "tomorrow", nightly reset, per-visitor cap, "watch a trip" replay, hosting (Oracle, fallback Render + Neon), Cloudflare Pages frontend, portfolio case study. **Done, not deployed:** `demo` profile (3-booking cap, ×10 replays through the live path, retention, rider-only with an admin token, per-IP limit), live map page, Docker images and VM / Render / Pages / GitHub Actions files checked locally (`deploy/README.md`); sign-ups are Harshit's |
| **M5** | Validate and look back | Failure injection, match-rate numbers, retrospective, the 10× / 100× (Tier C) design write-up. **Done:** match rate 93% at demo density; GraphHopper, Postgres and Redis outages and a starved database, with three fixes they found (experiment 006); `docs/retrospective.md` |

M3 and M4 can swap if a public demo is wanted sooner, with the naive walking and traffic models
labelled as such. After M5, if wanted: cancellations, driver approval with a seat lease,
visitor-as-driver, a native app. The model already leaves room for each.

**What we measure, besides speed:** the **match rate**, the share of searches that return at
least one bookable offer, broken down by the matcher's rejection reasons ("no route nearby",
"car full", "not on time", …). A fast search that finds nothing is not a working product.
