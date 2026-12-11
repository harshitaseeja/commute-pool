# Industry carpool practices vs. our design decisions

Researched 2026-12-11. Scope: test eight commute-pool design decisions against what carpool and
ride-sharing companies have published (engineering blogs, help centres, terms, papers).

## How to read this

- Every factual claim has a URL next to it. If a claim is our own reasoning, it says so ("our
  reasoning", "we think").
- Dates are given where known. Anything older than ~2018 is flagged **[old]**: still useful for
  ideas, but the product may have changed.
- Some primary sources could not be fetched (Medium-hosted blogs for Lyft and BlaBlaCar returned
  HTTP 403). For those, claims come from search-engine extracts of the original page or from
  secondary write-ups, and are marked **[secondary]** or **[extract]**. Treat them as less
  certain.
- Verdicts: SUPPORTED (industry does roughly what we do), CONTRADICTED (industry does the
  opposite for good reasons), MIXED (parts match, parts don't), NO EVIDENCE (nobody publishes
  this).

## Who's who (context)

| Company | What it is | Relevance |
|---|---|---|
| Quick Ride | Bengaluru-based commute carpool/bike-pool app, founded 2015; MakeMyTrip took a majority stake in its ride-pooling business in Nov 2026 ([MediaNama, 2026-11-10](https://www.medianama.com/2026/11/223-makemytrip-acquires-quick-ride/)) | Closest product to ours: same city, same use case |
| sRide | Indian carpool app with corporate (work-email) verification ([sRide FAQ](https://sride.co/faqs/)) | Same market |
| Hopr | Carpool app piloted in Bengaluru in Aug 2025, reportedly by Rapido executives under a separate entity ([YourStory, 2025-08](https://yourstory.com/2025/08/rapido-launch-car-bikepooling-services-new-app-hopr)); App Store lists Bengaluru and Delhi ([App Store](https://apps.apple.com/in/app/id6745472733)) | Same market, no technical writing found |
| BlaBlaCar | Long-distance, pre-booked carpool, Europe and elsewhere | Best published engineering material on route-overlap matching and stopover seats |
| Waze Carpool | Google's commute carpool, retired by 2022-10-31 ([Waze help](https://support.google.com/waze/carpool); [TechCrunch, 2022-08-26](https://techcrunch.com/2022/08/26/googles-waze-shutting-down-its-carpool-service/)) | Commute use case, published ranking signals |
| Uber Pool / Express Pool, Lyft Line | On-demand pooled taxis with professional drivers | Matching and indexing ideas, but different problem (they *do* detour) |

---

## 1. Pickup rule: walk to the nearest point on the driver's route

**Our decision:** a trip matches if some point on its route is within the rider's pickup radius
(walking distance; straight-line as a cheap pre-filter). Rider sets the radius. If several points
qualify, take the shortest walk.

### What companies do

- **Quick Ride** asks the rider to go to the nearest point on the ride giver's route; the giver
  does not detour to the rider's home. Pickup and drop points are set from the giver's route and
  either party can adjust them before joining ([Quick Ride help](https://quickride.in/help.php)).
  This is the same rule as ours.
- **Uber Express Pool** (2017) had riders walk "up to a few blocks" to dynamically generated
  "smart spots" chosen to be easy to drive to ([TechCrunch, 2017-11-10](https://techcrunch.com/?p=1566093)) **[old]**.
- **Waze Carpool** found the ratio of walking distance to carpool distance was "one of the most
  important signals" for whether a match turned into a ride; 15 minutes of walking is fine for a
  long carpool and bad for a short one ([Google Cloud blog, Waze, 2020-09-26](https://cloud.google.com/blog/products/ai-machine-learning/how-waze-predicts-carpools-using-google-cloud-ai-platform)).
- **BlaBlaCar** (2018) rebuilt search so passengers enter exact departure/arrival points and are
  matched to a segment of a driver's route, which "dynamically unlocks millions of possible local
  meeting points" ([BlaBlaCar newsroom, 2018-01-30](https://newsroom.blablacar.com/news/new-search-logo-visual-identity)).
  Its matching first measures crow-flies distance from the passenger's points to the driver's
  route line in PostGIS, as a best-case filter ([BlaBlaCar tech blog, 2024-06-11](https://medium.com/blablacar/improving-the-matching-performance-for-carpooling-4383a37a9c18) **[extract]**).
- BlaBlaCar tells drivers to pick meeting points passengers can reach, and warns that motorway
  toll stations may be hard for passengers to reach ([BlaBlaCar support: Managing Boost requests](https://support.blablacar.com/en-us/contents/Managing-Boost-requests-OFNOsTV_)).
- **Research:** a simulation study found meeting points "can significantly increase the number of
  matched participants" and system-wide distance savings (Stiglic et al., Transportation Research
  Part B, 2015, [RePEc](https://ideas.repec.org/p/ems/eureri/77595.html)) **[old]**.
- **Google Fleet Engine** (a commercial ride-hailing backend) requires a pickup search radius
  between 400 m and 10,000 m ([Fleet Engine SearchVehicles reference](https://docs.cloud.google.com/php/docs/reference/maps-fleetengine/latest/V1.SearchVehiclesRequest)).
  This is a driver-to-pickup radius, not a walking radius, but it shows a fixed floor/ceiling
  on user-supplied radii.

### Verdict: SUPPORTED

Walking to the route is exactly what Quick Ride does in our city, and straight-line-then-exact is
what BlaBlaCar does.

### What we should consider changing

1. **Not every route point is a pickup point.** Uber restricted pickups to spots that are easy to
   drive to, and BlaBlaCar warns about unreachable spots (sources above). Our reasoning: in
   Bengaluru, a point on a flyover, elevated expressway, underpass or the far side of a median is
   within 300 m as the crow flies but useless. Mark route points as stoppable or not (OSM tags
   like `bridge`, `tunnel`, `motorway`, `layer`) and only allow pickups at stoppable ones.
2. **"Shortest walk" is a reasonable tie-break but not the best ranking.** Waze found the
   walk-to-ride *ratio* mattered (source above). If two pickup points qualify, the one 100 m
   further along the route might save more total time. Keep shortest walk for v1, but log the
   ratio so we can test it.
3. **Cap the rider-set radius** (e.g. 100 m to 2 km). Fleet Engine enforces a range on its radius
   parameter (source above); an unbounded radius would also break our candidate-search cost.

---

## 2. Match % = how close the car gets the rider

**Our decision:** `(d(start,dest) − d(drop,dest)) / d(start,dest)`, d = straight-line in v1;
drop = route point after pickup closest to destination. Partial matches are fine.

### What companies do

- **Quick Ride** shows a "route match %": "what percentage of carpool givers route is matching
  his/her route and vice versa", with a user-set minimum (e.g. 50%) and a "maximum route match"
  sort ([Quick Ride help](https://quickride.in/help.php); [Quick Ride blog: filters](https://blog.quickride.in/filter-options-on-quick-ride-now-better-and-easier/)).
  No formula is published. The wording says it is two-sided (rider's view and giver's view).
- **Lyft Line** (2016) priced by overlap: "the more overlap two routes have, the larger the
  discount" ([Lyft Engineering, Matchmaking in Lyft Line Part 1](https://eng.lyft.com/matchmaking-in-lyft-line-9c2635fe62c4) **[extract]** **[old]**).
- **Waze** ranked candidates by predicted probability that the rider requests *and* the driver
  accepts, from ~90 signals including walking/carpool ratio and driver detour relative to the
  driver's trip ([Google Cloud blog, 2020](https://cloud.google.com/blog/products/ai-machine-learning/how-waze-predicts-carpools-using-google-cloud-ai-platform)).
- A Waze patent describes splitting commutes into route segments and maximising route overlap
  ([US 10,197,410](https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/10197410) **[extract]**).
- **BlaBlaCar** publishes no match %. It uses an ML model to predict whether a driver will accept
  an off-route (Boost) request and hides the lowest-scoring 20%, which raised Boost acceptance by
  roughly 30% ([BlaBlaCar tech blog](https://medium.com/blablacar/how-blablacar-matches-passengers-and-drivers-with-machine-learning-1cf151451f) **[extract]**, shared on LinkedIn around March 2023:
  [LinkedIn](https://gr.linkedin.com/posts/panwu_how-blablacar-leverages-machine-learning-activity-7038516073998020608-6lmV)).

### Verdict: MIXED

A single "how good is this match" percentage is normal (Quick Ride). Our exact formula has no
published equivalent (NO EVIDENCE for the formula itself). The industry trend is towards ranking
by several factors, with walking given heavy weight (Waze).

### Problems we see with the formula (our reasoning)

- **It ignores the walk.** A rider who walks 1.5 km *away* from their destination to the pickup
  gets the same score as one who walks 50 m. Waze's top signal was the walk/ride ratio.
- **Straight-line distance over-rewards some drops.** A drop that is close to the destination as
  the crow flies may be across a lake, a rail line or a one-way grid. Fine for v1, but the number
  will look wrong to users in exactly those cases.
- **It's one-sided.** Quick Ride's % is described as two-sided. A driver may also care what
  share of *their* trip carries the rider (cost-sharing).
- **A percentage hides the absolute leftover.** 80% of a 30 km commute leaves 6 km; 80% of 5 km
  leaves 1 km. For "finish by another mode", the absolute remaining distance matters more.

### What we should consider changing

1. Show two numbers: match % *and* "you'll still need to cover X km" (plus walk-to-pickup in
   metres).
2. Rank by a simple score that includes walking (e.g. penalise walk distance relative to ride
   distance), not by match % alone.
3. Clamp the formula to [0, 1] and require that the drop is closer to the destination than the
   pickup is; otherwise the ride takes the rider backwards.

---

## 3. No detours; driver picks a route from alternatives

### What companies do

- **Quick Ride** shows Google's suggested route and predefined alternates; the giver can add via
  points (in order) and save named routes. The blog says a giver "can select the route that
  promises them with the availability of ride takers" ([Quick Ride blog, 2019-10-09](https://blog.quickride.in/how-to-customize-route-add-via-points-on-quick-ride-app/); [Quick Ride help](https://quickride.in/help.php)).
- **sRide** matches only on the route suggested by Google Maps; multiple-route selection "may be
  added in the future" ([sRide FAQ](https://sride.co/faqs/)).
- **BlaBlaCar Boost** matches passengers to sub-segments of a driver's route "at the cost of adding
  short detours" ([BlaBlaCar tech blog](https://medium.com/blablacar/how-blablacar-matches-passengers-and-drivers-with-machine-learning-1cf151451f) **[extract]**).
  Boost requests need manual driver approval, even when the driver has Instant Booking on
  ([BlaBlaCar support: Instant Booking](https://support.blablacar.com/en-gb/contents/OFGoXaJt)).
  Boost acceptance was about 50% vs about 80% for normal requests (**[secondary]** summary of the
  same post, via [LinkedIn](https://gr.linkedin.com/posts/panwu_how-blablacar-leverages-machine-learning-activity-7038516073998020608-6lmV)).
  BlaBlaCar has a patent on computing detoured trips ([US 10,203,212](https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/10203212) — scanned PDF, not read in full).
- **Waze** included driver detour relative to the driver's trip as a ranking signal, i.e. it
  allowed detours and modelled their cost ([Google Cloud blog, 2020](https://cloud.google.com/blog/products/ai-machine-learning/how-waze-predicts-carpools-using-google-cloud-ai-platform)).
- **Lyft Line / Uber Pool** (professional drivers) are built around detours, with limits on
  detour and pickup delay (Lyft: **[secondary]** [Medium write-up](https://medium.com/@ajmeraniral/the-evolution-of-lyft-line-from-simple-haversine-formula-to-sophisticated-matchmaking-a4e42af92b4f)).
  Uber Express Pool moved *riders* (walking) to reduce driving detours ([TechCrunch, 2017](https://techcrunch.com/?p=1566093)) **[old]**.

### Verdict: SUPPORTED (for a commute product with non-professional drivers)

The closest Bengaluru product (Quick Ride) does exactly this. The evidence from BlaBlaCar is
that detours lower driver acceptance (≈50% vs ≈80%) and need manual approval, which is a cost we
avoid. Paid-driver products (Lyft, Uber) detour because the driver is paid to.

### What we should consider changing

- Quick Ride lets drivers add **via points** and **save named routes**. For daily commuters,
  saved routes save a step every day; via points let a driver tweak a route without detours
  being computed by us. Cheap to add later.
- Our reasoning: if we ever allow detours, copy BlaBlaCar's split: on-route bookings are instant,
  off-route bookings need driver approval.

---

## 4. Seats per stretch (interval capacity), instant booking, statuses

**Our decision:** a booking holds seats on the half-open interval [pickup offset, drop offset);
capacity check = busiest point on the stretch. Instant booking, multi-seat bookings, capacity
immutable after publishing, statuses CONFIRMED, NO_SHOW (later CANCELLED, PENDING with lease).

### What companies do: segment inventory

- **Railways (China):** the smallest inventory unit is "a specific seat over a specific train
  segment" between adjacent stations; a ticket from A to C consumes the A–B and B–C units, and
  seats left over after a sale are resold for the remaining segments ([Yuan & Nie, PLOS ONE, 2020](https://pmc.ncbi.nlm.nih.gov/articles/PMC7173790/)).
- **Railways (Japan, MARS):** each seat has a bit string with one bit per section; a seat is
  sellable for a request if all the requested sections are 0 ([note.com article on MARS](https://note.com/tak744/n/n25b461336322?hl=en)) **[secondary]**.
- **Indian Railways** splits seats into quotas for different origin–destination patterns, e.g.
  "Pooled Quota" for journeys involving smaller intermediate stations and "Remote Location"
  quota for important intermediate stations ([redBus explainer](https://www.redbus.in/indian-railways/pqwl-pooled-quota-waitlist); [redBus RLWL](https://www.redbus.in/indian-railways/rlwl-remote-location-waiting-list)) **[secondary — no official IRCTC page found]**.
  This is revenue/fairness policy layered on top of segment inventory.
- **Airlines:** traditional inventory is per flight leg; O&D control values a connecting
  itinerary across all legs it uses ([MIT lecture notes, Belobaba, 2006](https://mitocw.ups.edu.ec/courses/aeronautics-and-astronautics/16-75j-airline-management-spring-2006/lecture-notes/lect20.pdf)) **[old]**.
  For us, the "leg" idea matters, not the revenue optimisation.
- **BlaBlaCar:** drivers may list intermediate cities; the sections between them are "Legs"
  ([BlaBlaCar T&Cs, in force from 2026-06-15](https://legal.blablacar.com/en-gb/terms-and-conditions/)).
  After a Boost stopover is approved, regular bookings there are possible "if seats are still
  available" ([BlaBlaCar support: Managing Boost requests](https://support.blablacar.com/en-us/contents/Managing-Boost-requests-OFNOsTV_)).
  We did not find a public description of how BlaBlaCar counts seats per leg.

Our reasoning on cars vs trains: trains assign a *specific* seat, so they need per-seat bitmaps.
In a car nobody is assigned seat 2, so a count per segment is enough. That is exact, not an
approximation: for intervals on a line, the maximum number overlapping at any point equals the
minimum number of seats needed to fit them all (interval graphs are perfect;
[Wikipedia: Interval graph](https://en.wikipedia.org/wiki/Interval_graph)). So "busiest point ≤
capacity" is the correct check.

### What companies do: instant vs approval

- **BlaBlaCar:** booking requests are accepted automatically if the driver chose that when
  posting, otherwise manually; unanswered requests expire automatically and the passenger is
  refunded ([BlaBlaCar T&Cs](https://legal.blablacar.com/en-gb/terms-and-conditions/)). Off-route
  Boost requests always need approval ([BlaBlaCar support: Instant Booking](https://support.blablacar.com/en-gb/contents/OFGoXaJt)).
- **Quick Ride:** historically an invite/accept–reject model ([Quick Ride help](https://quickride.in/help.php)),
  with an **Auto Confirm** option (2019) that confirms matches instantly, scoped to All /
  Verified users / Favourites, with a minimum match % and time range; default was "favourite
  partners" ([Quick Ride blog, 2019-03-01](https://blog.quickride.in/auto-confirm-feature-helps-to-confirm-ride-instantly/)).
- **sRide:** riders send requests to one or more matches and "the first accepted request becomes
  your confirmed ride" ([sRide FAQ](https://sride.co/faqs/)).

### What companies do: editing and no-shows

- BlaBlaCar: stopovers can be added/removed only while no passengers have booked
  ([BlaBlaCar support: Managing Boost requests](https://support.blablacar.com/en-us/contents/Managing-Boost-requests-OFNOsTV_)).
  Drivers must not take more passengers than the seats in the advert ([BlaBlaCar T&Cs](https://legal.blablacar.com/en-gb/terms-and-conditions/)).
- BlaBlaCar no-show rule: a passenger who doesn't show within 15 minutes of the agreed time gets
  no refund; a driver who doesn't arrive within 15 minutes counts as a driver cancellation.
  Cancellation refunds depend on timing (>24 h full; <24 h half) ([BlaBlaCar T&Cs](https://legal.blablacar.com/en-gb/terms-and-conditions/)).
- sRide asks riders to wait at least five minutes and try to contact a no-show co-rider before
  cancelling ([sRide FAQ](https://sride.co/faqs/)).

### Verdict: SUPPORTED

Segment inventory is how railways sell intermediate journeys; BlaBlaCar has the same "legs"
concept. Instant booking for on-route bookings matches BlaBlaCar's model; Quick Ride moved
towards it with Auto Confirm. Locking the route after bookings exist matches BlaBlaCar.

### What we should consider changing

1. **Give drivers a scope on instant booking.** Quick Ride's default was auto-confirm only with
   favourites, and it offered "verified users only" (source above). For a safety-sensitive daily
   commute in India, "instant for verified colleagues, approval for strangers" may be what
   drivers want. Keep instant as the default for the demo, but design the status machine so
   PENDING exists.
2. **Define NO_SHOW precisely**: a grace period (BlaBlaCar uses 15 minutes; sRide suggests 5),
   who can declare it, and that the driver can also be the no-show.
3. **Immutable capacity is stricter than needed.** BlaBlaCar restricts edits only once bookings
   exist. Our reasoning: allow *increasing* capacity at any time (it can't break an existing
   booking), and decreasing only down to the current busiest point.

---

## 5. Concurrency: pessimistic lock on the trip row

**Our decision:** `SELECT … FOR UPDATE` on the trip row, check capacity, insert booking.

### What sources say

- No carpool company publishes its booking concurrency code. The evidence is database docs and
  practitioners.
- **Why a lock is needed at all:** checking "busiest point ≤ capacity" by reading existing
  bookings and then inserting a new one is a read-then-write across many rows. Two transactions
  can both read the same state and both insert (write skew). PostgreSQL's docs show this exact
  pattern (two transactions each read a sum and insert) and say only SERIALIZABLE catches it
  automatically ([PostgreSQL docs: Transaction Isolation](https://www.postgresql.org/docs/current/transaction-iso.html)).
  Locking a parent row that every booking must go through turns it into a plain conflict.
- **FOR UPDATE semantics:** it blocks other writers/lockers on that row until the transaction
  ends; it does not block plain reads; waiting can be indefinite, so "it is a bad idea for
  applications to hold transactions open for long periods" ([PostgreSQL docs: Explicit Locking](https://www.postgresql.org/docs/current/explicit-locking.html)).
- **When to pick pessimistic:** Vlad Mihalcea (Hibernate maintainer) recommends pessimistic
  locking when retries are costly or contention is high, and optimistic (`@Version`) when
  conflicts are rare; optimistic locking also works across multiple HTTP requests, which
  pessimistic locks can't ([vladmihalcea.com](https://vladmihalcea.com/optimistic-vs-pessimistic-locking)).
- **Alternatives:** SERIALIZABLE isolation with retry on SQLSTATE 40001 ([PostgreSQL docs](https://www.postgresql.org/docs/current/transaction-iso.html));
  or "materialise" the inventory as one row per (trip, segment) with a counter and a
  `CHECK (booked <= capacity)`, updated with a conditional UPDATE — the railway SKU model from
  section 4 ([Yuan & Nie, 2020](https://pmc.ncbi.nlm.nih.gov/articles/PMC7173790/)).

### Verdict: SUPPORTED

Contention is per trip with a handful of riders, transactions are short, and there is no
external I/O inside them. That is the textbook case for a short pessimistic lock. Optimistic
locking with a version on the trip row would also be correct; with this little contention the
difference won't be measurable.

### What we should consider changing

1. Set `lock_timeout` (or `SELECT … FOR UPDATE NOWAIT`) so a stuck transaction can't stall
   bookings forever ([PostgreSQL docs: Explicit Locking](https://www.postgresql.org/docs/current/explicit-locking.html) on indefinite waits).
2. When the PENDING-with-lease status arrives, do **not** hold the row lock during the lease;
   store the hold as a row with an expiry and count unexpired holds in the capacity check.
   Mihalcea's point that pessimistic locks don't span HTTP requests applies here.
3. Good learning experiment: run the same load test with (a) FOR UPDATE, (b) `@Version`, (c)
   SERIALIZABLE, (d) per-segment counter rows. Record the numbers in `docs/experiments/`.

---

## 6. ETA: free-flow × time-of-day factor, then live GPS, plus a Google Maps link

### What companies do

- **Uber DeepETA (2022):** a routing engine using map data *and real-time traffic* produces an
  ETA; an ML model then predicts the residual between that and observed outcomes ("ETA
  post-processing") ([Uber Engineering, 2022-02-10](https://www.uber.com/blog/deepeta-how-uber-predicts-arrival-times/)).
  Uber's help centre says ETAs "are estimates and not guaranteed" ([Uber help](https://help.uber.com/h/6a4dbe13-0a86-4d11-a0ab-cc88f8171fb8)).
- **Google Maps (2020):** combines live traffic with historical patterns, because live data alone
  misses conditions 10–50 minutes into a drive; uses graph neural networks over road
  "supersegments" ([DeepMind blog, 2020-09-03](https://deepmind.google/blog/traffic-prediction-with-advanced-graph-neural-networks/);
  paper: [arXiv 2108.11482](https://arxiv.org/abs/2108.11482)).
- **Google Routes API** exposes uncertainty explicitly: `BEST_GUESS`, `PESSIMISTIC` (historical
  bad days), `OPTIMISTIC` (historical good days). In Google's own Kyoto example the pessimistic
  duration (2436 s) is about twice the optimistic one (1238 s)
  ([Google Routes API: traffic model](https://developers.google.com/maps/documentation/routes/traffic-model)).
- **Lyft** says its average pickup ETA in San Francisco is accurate to within a minute and uses
  live ride speeds to infer traffic on the same roads ([Lyft blog](https://www.lyft.com/blog/posts/how-lyft-uses-ai-to-get-you-where-you-want-to-go-faster)).
- **BlaBlaCar / Quick Ride:** no published ETA method found. Quick Ride offers live tracking of
  all ride participants ([Quick Ride help](https://quickride.in/help.php)). A third-party guide
  suggests BlaBlaCar riders confirm exact pickup time in chat
  ([eathealthy365](https://eathealthy365.com/how-does-the-blablacar-service-work/)) **[secondary]**.
- **Bengaluru traffic:** TomTom's 2025 index ranks Bengaluru second-most congested worldwide,
  average congestion 74.4%, rush-hour speed 16.6 km/h, 168 hours lost per commuter per year
  ([Down To Earth, 2026-01-27](https://www.downtoearth.org.in/urbanisation/bengaluru-kolkata-among-worlds-slowest-cities-as-india-ranks-high-on-congestion-index);
  [TomTom Bengaluru page](https://www.tomtom.com/traffic-index/bengaluru-traffic)).
  Bengaluru Traffic Police disputed the figures as ~10% too slow
  ([Deccan Herald](https://www.deccanherald.com/india/karnataka/bengaluru/slow-traffic-bengaluru-cops-counter-tomtom-traffic-index-survey-numbers-3902490) **[extract]**).
- **Google Maps URLs** need no API key; directions links take origin, destination and waypoints
  (max 3 waypoints on mobile browsers) ([Google Maps URLs](https://developers.google.com/maps/documentation/urls/get-started)).

### Verdict: MIXED

The *shape* is right: everyone starts from a routing-engine baseline and corrects it with
historical patterns, then switches to live data close to the event. Our free-flow × factor is the
simplest possible version of Google's "historical" component, and it's free. What doesn't match:
industry ETAs are segment-level, not one city-wide multiplier, and Google exposes a range, not a
point.

### What we should consider changing

1. **Show a range, not a point.** E.g. "pickup between 8:12 and 8:25". Google's own optimistic vs
   pessimistic example differs by 2×; Bengaluru variance will be large too.
2. **Make the factor depend on more than time of day**: at least per corridor or per area (H3
   cell) × hour × weekday. Same measurement method, finer buckets.
3. **The Google Maps link gives Google's fastest route, not the driver's chosen route.** Add the
   driver's route as waypoints (max 3 on mobile) so the link's ETA follows roughly the same roads.
4. After "Start trip", compute ETA from live GPS position + remaining route × factor and update
   it; that is the "live data close to the event" part, for free.

---

## 7. Privacy

**Our decision:** hide the driver's position within 500 m of their start (riders get only a
countdown); enforced server-side; no location history; real phone numbers shared only between
trip start and drop; number masking deferred (costs money).

### What companies do

- **Strava** hides the start/end of activities. Address zones use a radius up to 1 mile; new users
  get the first and last 200 m hidden by default; hidden parts are visible only to the owner
  ([Strava support: Map Visibility](https://support.strava.com/hc/en-us/articles/115000173384-Privacy-Zones)).
  Strava "slightly tweaks that distance each time" to make zones less predictable
  ([DC Rainmaker, 2021-08](https://dcrainmaker.com/2021/08/privacy-features-options.html)).
- **Research says fixed zones leak.** An attack using where routes enter the zone, the street grid
  and distance metadata found the protected location for up to 85% of zones in 1.4M Strava
  activities; larger zones help (Dhondt et al., 2022, [TU Delft repository](https://repository.tudelft.nl/record/uuid:8618bbb7-f817-4ac6-a8af-5fc52104e8ce);
  PDF named "ccs22" at [lepoch.at](https://lepoch.at/files/epz-inference-attacks-ccs22.pdf)).
  An earlier USENIX Security 2018 paper found 95.1% of regular Strava users at risk
  ([Hassan et al.](https://www.usenix.org/system/files/conference/usenixsecurity18/sec18-hassan_0.pdf)).
- **Uber** stopped collecting rider location for five minutes after trips (2017)
  ([NPR, 2017-08-29](https://www.npr.org/sections/thetwo-way/2017/08/29/547113818/uber-ends-its-controversial-post-ride-tracking-of-users-location)) **[old]**,
  and since 2018 hides exact pickup/drop addresses in drivers' trip history
  ([Uber newsroom, 2018-09-05](https://www.uber.com/newsroom/raisingthebar/); [TNW, 2018-04-23](https://thenextweb.com/apps/2018/04/23/uber-hide-dropoff-locations-sketchy-drivers-dont-know-live/)).
- **Phone numbers:** Uber India has masked rider/driver numbers since 2015
  ([Uber India newsroom](https://www.uber.com/in/en/newsroom/keep-your-number-private-with-phone-anonymisation/)) **[old]**;
  its vendor reports ~2M masked calls/day ([Exotel case study](https://exotel.com/case-studies/uber)).
  **BlaBlaCar** sends each side the other's phone number after booking confirmation, if the
  member consented ([BlaBlaCar T&Cs](https://legal.blablacar.com/en-gb/terms-and-conditions/)).
  **Quick Ride** offers call masking and a "No calls, please!" setting, plus group chat
  ([Quick Ride help](https://quickride.in/help.php)). **sRide** uses in-app chat and call
  ([sRide FAQ](https://sride.co/faqs/)).
- **Trip PIN:** Uber India (2020) added an opt-in 4-digit PIN that the rider tells the driver to
  start the trip, modelled on Ola ([Uber India newsroom](https://www.uber.com/in/en/newsroom/new-safety-features);
  [Inc42](https://inc42.com/buzz/uber-launches-ola-like-pin-verification-other-initiatives-for-safety)).

### Verdict: MIXED

Server-side hiding near home, no location history and limited number sharing all match or exceed
industry practice. But the research on Strava says a fixed-radius zone centred on home leaks the
home over repeated trips, and a daily commute is the worst case: same start point, every weekday.

### Holes we found (our reasoning, backed by the Strava research above)

1. **The countdown is distance metadata.** Dhondt et al. used distance information inside the zone.
   A precise "car leaves the zone in 2:40" countdown, plus the point where the car appears, plus
   the street grid, narrows down the home. Coarsen it ("leaving in about 5 min").
2. **The published route polyline starts at home.** If search results or the booking screen show
   the full route geometry, the 500 m zone is pointless. Trim the first (and last) part of the
   route geometry sent to clients, and show the origin as an area.
3. **Exactly centred, fixed 500 m** is the easiest zone to attack. Use a per-driver random offset
   for the centre and a per-driver radius (Strava tweaks its distance). Our reasoning: keep it
   stable per driver; re-randomising per trip lets an attacker intersect many zones.
4. **Pickups inside the zone** reveal the car near home. Either forbid pickups inside the
   driver's zone or accept that booked riders there see it.
5. **Riders have homes too.** Drivers learn rider pickup points; Uber hides exact addresses in
   driver history (above). Don't keep a browsable history of where riders were picked up.
6. **Number sharing window:** BlaBlaCar shares numbers after booking. Our "start to drop" window
   is stricter, but coordination before the driver taps Start ("I'm running 5 min late") has no
   channel. Free option: in-app chat (Quick Ride, sRide do this). Masking can stay deferred.

---

## 8. Search at scale: naive scan, then H3 cells × 5-minute slots, two-stage

### What companies and papers do

- **BlaBlaCar (2024):** PostgreSQL + PostGIS. Stage 1 is "gross matching (as the crow flies)",
  distance from passenger points to the driver's route line; then exact checks. `ST_DWithin`
  could not use the index because the distance argument varied per trip, so they made it sargable
  (functional/expanded-geometry index); this "divided the cost of matching by a factor of 34".
  Passenger-side matching measured 600 ms–2.5 s under load; reverse matching (drivers looking
  for passengers) was much slower. The author expected no problems "until we reach at least a
  million of users" ([BlaBlaCar tech blog, 2024-06-11](https://medium.com/blablacar/improving-the-matching-performance-for-carpooling-4383a37a9c18) **[extract]**).
- **BlaBlaCar (earlier):** moved trip search from MySQL to Elasticsearch with `geo_distance`
  filters, target < 200 ms ([SlideShare deck, undated](https://www.slideshare.net/sinfomicien/presentation-elastic-searchfeedback)) **[old, probably]**.
- **Waze:** two stages — retrieve geographically relevant drivers, then rank with an ML model
  served at "low double digit millisecond latency" ([Google Cloud blog, 2020](https://cloud.google.com/blog/products/ai-machine-learning/how-waze-predicts-carpools-using-google-cloud-ai-platform)).
- **Uber H3 (2018):** hexagonal hierarchical grid, 16 resolutions, used to bucket supply/demand
  for pricing and dispatch; `kRing`/`gridDisk` returns cells within k steps, approximating a
  circle ([Uber Engineering, 2018-06-27](https://www.uber.com/blog/h3/); [H3 traversal docs](https://h3geo.org/docs/api/traversal)).
  Average edge length: res 8 ≈ 531 m, res 9 ≈ 201 m, res 10 ≈ 76 m ([H3 resolution table](https://h3geo.org/docs/core-library/restable)).
  `gridPathCells` (cells along a line between two cells) may fail near pentagons and its output
  "should not be considered stable across library versions" ([H3 traversal docs](https://h3geo.org/docs/api/traversal)).
  No Uber post found that describes using H3 to index *routes* for pooling.
- **Lyft Line (2016):** started with greedy haversine matching, then moved to geohash-based
  estimates (**[secondary]** [Medium write-up](https://medium.com/@ajmeraniral/the-evolution-of-lyft-line-from-simple-haversine-formula-to-sophisticated-matchmaking-a4e42af92b4f)) **[old]**.
- **T-Share (ICDE 2013):** a grid-based spatio-temporal index retrieves candidate taxis, then a
  scheduler checks each candidate ([Microsoft Research](https://www.microsoft.com/en-us/research/publication/t-share-a-large-scale-dynamic-taxi-ridesharing-service/)) **[old]**.
- **SHAREK (MDM 2015):** prune with cheap Euclidean time/cost bounds first, compute road-network
  shortest paths only for survivors ([UMN PDF](https://www-users.cse.umn.edu/~mokbel/papers/mdm15c.pdf);
  [journal version 2020](https://cse.umn.edu/cs/feature-stories/sharek-scalable-matching-method-dynamic-ride-sharing-journal)) **[old]**.
- **Spatio-temporal hashing:** an LSH-based near-neighbour approach for ride matching
  ([Dutta, arXiv 1809.02680, 2018/2020](https://arxiv.org/abs/1809.02680)).

### Verdict: SUPPORTED for two-stage; MIXED on building our own H3 × time index first

Everyone uses "cheap candidate generation, then exact scoring" (BlaBlaCar, Waze, T-Share,
SHAREK). The closest real system to ours (BlaBlaCar) does stage 1 with a PostGIS spatial index on
the route line, not a custom cell index, and expects it to hold to a million users.

### What we should consider changing

1. **Add a middle step: PostGIS.** Naive scan → PostGIS GiST index on the route `LINESTRING`
   (geography or a metric projection) with `ST_DWithin` + a B-tree on departure time → only
   then H3 × time slots if the load test says so. PostGIS is free and in the Postgres we already
   run. Each step then has a measured reason, which is our workflow rule.
2. **Make the radius sargable.** BlaBlaCar's trap was a distance that varied per row. Ours varies
   per *query* (rider radius), which is fine for `ST_DWithin`. Keep it that way: don't make the
   radius depend on the trip.
3. **If we build the H3 index**, rough sizing (our arithmetic): a 20 km route at res 9 (~200 m
   edges) touches on the order of 100 cells, so 100k trips/day ≈ 10M (cell, trip) rows/day.
   Fine for Postgres. Store the arrival-time *window* per cell, not one 5-minute slot, because
   our own ETA is uncertain (section 6) — a 10-minute ETA error would put the trip in the wrong
   slot. Don't rely on `gridPathCells` between far-apart points; cover the polyline by sampling
   points every ~100 m and calling `latLngToCell`.
4. **Reverse matching** (driver sees potential riders) was BlaBlaCar's slow path. We don't have it
   yet; if we add "riders waiting along your route", expect a second index on rider requests.

---

## Things we haven't thought of

1. **Legality in Karnataka.** In 2023 Karnataka's transport department questioned app-based
   carpooling, including Quick Ride, because it involves commercial use of private (white-plate)
   vehicles; the minister said carpooling isn't banned but platforms need the required
   permissions; two drivers were fined Rs 5,000 each ([Deccan Herald](https://www.deccanherald.com/india/karnataka/bengaluru/no-plans-to-ban-carpooling-but-apps-must-operate-as-per-law-says-minister-2709815) **[extract]**;
   [MediaNama, 2026](https://www.medianama.com/2026/11/223-makemytrip-acquires-quick-ride/)).
   Quick Ride frames payment as cost sharing ("fuel points" that depend on distance and vehicle)
   ([Quick Ride blog, 2020](https://blog.quickride.in/tips-to-match-with-ride-takers-on-quick-ride/)).
   For a demo this doesn't block us, but the problem-framing doc should say: price = capped cost
   share, never profit.
2. **Recurring rides.** Commutes repeat. sRide's recurring rides create entries for the next
   three days ([sRide App Store](https://apps.apple.com/in/app/sride-carpool-taxipool/id921249819) **[extract]**);
   Quick Ride has saved routes and favourite partners (sections 3–4). Our model is one-off trips.
   A "trip template" that publishes daily would change the data volume and the UX.
3. **Trust filters.** Quick Ride offers same-company-only, same-gender-only, verified-users-only
   (corporate email) and ratings ([Quick Ride help](https://quickride.in/help.php)); sRide uses
   work email and LinkedIn ([sRide FAQ](https://sride.co/faqs/)). For Indian commute carpooling
   these look like table stakes, and they become search filters (index impact).
4. **Predict acceptance, not just geometry.** Waze ranked by P(rider requests) × P(driver
   accepts); BlaBlaCar hid low-acceptance requests and got +30% acceptance (sources in section 2).
   With instant booking we skip driver acceptance, but P(rider books) is still a ranking signal
   we can log from day one.
5. **Start-of-trip PIN.** Uber/Ola India use a 4-digit PIN to start a ride (section 7). For us it
   would also *prove* boarding, which makes NO_SHOW disputes and per-stretch seat release
   checkable.
6. **Data protection law.** India's DPDP Rules were notified on 2025-11-13; most operational
   duties (notice, security, breach reporting, retention) apply 18 months later, around May 2027
   ([YourStory, 2025-11](https://yourstory.com/2025/11/digital-personal-data-protection-dpdp-rules-2025-rollout-over-18-months)).
   Our "no location history" choice fits; we should also write down retention for bookings and
   phone numbers.
7. **Commute demand is fragile.** Waze Carpool shut down in 2022, and coverage linked it to
   commuting falling after the pandemic ([TechCrunch, 2022-08-26](https://techcrunch.com/2022/08/26/googles-waze-shutting-down-its-carpool-service/)).
   redBus's rPool carpooling (Bengaluru 2019) was also discontinued ([MediaNama, 2026](https://www.medianama.com/2026/11/223-makemytrip-acquires-quick-ride/)).
   Not an engineering issue, but our retrospective should say that matching quality depends on
   density, and density is not guaranteed.
8. **The match-rate metric.** Stiglic et al. call a high matching rate "a critical success
   factor" ([RePEc](https://ideas.repec.org/p/ems/eureri/77595.html)). We should define and
   measure "% of searches with ≥1 usable result" in our simulated load, not only latency.
