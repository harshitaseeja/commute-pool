# Live location: what production systems and OSS projects do

Researched 2026-12-13. Scope: check eight "live trips" choices against published practice from
ride-hailing, delivery and carpool companies, plus open-source Java/Spring code. Conventions are the
same as `industry-carpool-practices.md`: every claim has a URL. **[extract]** means only a search-engine
extract or third-party summary was seen, not the page itself. **[old]** means the source is from before
2018. "Our reasoning" marks our own inference. Verdicts: SUPPORTED, CONTRADICTED, MIXED, NO EVIDENCE.

Context: Tier B is about 1–3k position writes/s at a 10 s interval, so about 10–30k drivers sending at
once. Everything runs on one laptop, with no paid services.

---

## 1. Ingest: driver POSTs GPS every ~10 s over plain HTTP

**Verdict: SUPPORTED on transport. MIXED on interval: 10 s is the slow end of what is published.**

| Company | Interval | Transport | Source |
|---|---|---|---|
| Uber | 4 s | phone "posts" to server, which replies with a state digest | [InfoQ, 2015-03-15](https://www.infoq.com/news/2015/03/uber-realtime-market-platform) **[old]** |
| Uber (partner webhook) | 4 s default, not in all regions | webhook to B2B partners during the trip | [Uber developer docs](https://developer.uber.com/docs/guest-rides/references/api/webhooks/driver-location) |
| SafeBoda | "typically" 5 s | apps publish to Kafka topic `driver_location_updates`, cached in Redis | [SafeBoda blog, 2024-04-11](https://www.safeboda.com/safeboda-blog/millions-of-rides-minimal-lag-how-safeboda-manages-real-time-data-with-apache-kafka) |
| Gojek | "regular intervals", ingested "via a continuous stream" | not specified | [Gojek tech blog, 2020-05-22](https://web.archive.org/web/20240618063652/https://blog.gojek.io/tips-for-building-smooth-live-tracking/) |
| Gojek | 10 s ("6 million pings per minute") | — | Google Cloud customer story, quoting the group CTO **[extract]**; the page would not render for us |
| Grab | GPS sampled at 1 s (open dataset collected from driver phones, Apr 2019) | not stated; sampling rate ≠ upload rate | [Grab engineering: Grab-Posisi](https://engineering.grab.com/grab-posisi) |
| Swiggy | "every few seconds" while an order is active | not stated | YourStory interview, 2019 **[extract]** |
| Zomato | not stated | moved delivery-partner and consumer apps from HTTP polling to MQTT ("Pulse", on Eclipse Paho); direction of location flow not stated | [Eternal/Zomato blog, 2026-06-23](https://www.eternal.com/blog/pulse) |
| Lyft, Ola, DoorDash, BlaBlaCar | no evidence found | no evidence found | — |

Notes:
- Uber's 4 s figure set its geospatial design target of about 1M writes/s ([InfoQ](https://www.infoq.com/news/2015/03/uber-realtime-market-platform)).
  At 10 s our load per driver is 2.5× lower.
- Zomato says what MQTT did not solve: "networks dropping or switching between WiFi and mobile data,
  OEM battery optimisation, and background execution limits" ([Pulse](https://www.eternal.com/blog/pulse)).
  Those are client problems, and an HTTP POST client faces them too.
- Gojek first built its driver geo index on Postgres. It "was not scaling due to the high write load
  from driver location pings", which caused "re-indexing on every update", so Gojek moved it to Redis
  ([Gojek, 2022-07-15](https://web.archive.org/web/20241109160324/https://blog.gojek.io/scaling-our-geo-search-service-for-10x-load/)).

## 2. Rider receives the driver's position over SSE

**Verdict: MIXED, leaning supported.** The largest published system started on SSE and left it for
reasons that mostly don't apply to us. Others poll or use MQTT.

- **Uber RAMEN, generation 1, was SSE over HTTP/1.1.** It peaked above 70k msgs/s over 600k streams,
  later 1.5M connections and 250k msgs/s. Heartbeats came every 4 s, and 7 s of silence meant a dead
  connection. Delivery was at-least-once, with TTLs from seconds to 30 min. Before RAMEN, "80% of
  requests" to the gateway were polls ([Uber, 2020-12-18](https://www.uber.com/en-US/blog/real-time-push-platform/)).
  The pushed data includes ETAs, route lines and nearby drivers. Trip-driver location is not named
  explicitly.
- **Uber moved RAMEN to gRPC bidirectional streaming over QUIC** for four reasons:
  - Acks were sent every 30 s, so "the delivery state of a message is unknown for up to 30 seconds".
  - Faking a return channel needed two HTTP/1.1 connections.
  - Heartbeats suffered head-of-line blocking behind large messages.
  - SSE carries text only.

  Results: p95 connection latency improved by at least 45%, and push success rose 1–2%
  ([Uber, 2022-08-16](https://www.uber.com/en-IT/blog/ubers-next-gen-push-platform-on-grpc)). *Our
  reasoning:* we need no acks (the next position replaces the last), our payloads are under 200 bytes
  of JSON, and we have no binary data. None of Uber's reasons applies at our scale.
- **Gojek's customer app polled** the driver-location and route API "every few seconds" (2020), then
  animated the marker along the route ([Gojek](https://web.archive.org/web/20240618063652/https://blog.gojek.io/tips-for-building-smooth-live-tracking/)).
- **Zomato** replaced polling with MQTT. Polling's overhead was larger than the payloads, and markers
  "jump rather than glide" ([Pulse](https://www.eternal.com/blog/pulse)).
- **Lyft, Grab, Swiggy:** no primary evidence found on rider-side transport.
- **Public guidance on SSE vs WebSocket:**
  - Browsers on HTTP/1.1 allow only 6 SSE connections per domain, and Chrome and Firefox marked
    raising the limit "Won't fix". HTTP/2 removes the limit ([MDN](https://developer.mozilla.org/en-US/docs/Web/API/Server-sent_events/Using_server-sent_events)).
  - Spring MVC docs: "The Servlet API does not provide any notification when a remote client goes
    away", so send periodic data (for example comment-only events) to detect dead clients. The same
    docs point to STOMP/WebSocket as the alternative ([Spring Framework: async requests](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-async.html)).
  - Spring Boot's default `server.tomcat.max-connections` is **8192**. `server.tomcat.threads.max`
    "doesn't have an effect if virtual threads are enabled" ([Spring Boot properties](https://docs.spring.io/spring-boot/appendix/application-properties/index.html)).
    *Our reasoning:* SSE connections use async servlet requests, so they don't hold a thread, but
    they do count toward the 8192 connection limit. At Tier B, with 10–30k live trips and 1–3 riders
    watching each, a single instance passes 8192.

## 3. Latest position only (Redis key with TTL), with fan-out over Redis pub/sub, one channel per trip

**Verdict: SUPPORTED for latest-only Redis. MIXED for pub/sub.** It works for positions but is a known
trap for trip-state events.

- **Latest position in Redis is common:**
  - Gojek uses Redis as the "primary persistence layer as durability of the data isn't a concern"
    and explicitly trades location freshness for availability ([Gojek](https://web.archive.org/web/20241109160324/https://blog.gojek.io/scaling-our-geo-search-service-for-10x-load/)).
  - SafeBoda caches locations in Redis behind Kafka ([SafeBoda](https://www.safeboda.com/safeboda-blog/millions-of-rides-minimal-lag-how-safeboda-manages-real-time-data-with-apache-kafka)).
- **Fan-out varies:** Uber runs a custom push tier (RAMEN), SafeBoda uses Kafka, and Zomato uses MQTT.
  We found no company blog describing Redis pub/sub for rider fan-out. It shows up only in OSS
  projects (section 8).
- **Pitfalls, from the Redis docs:**
  - Pub/sub is **at-most-once**: "If ... a network disconnect [happens] the message is forever lost"
    ([Redis pub/sub](https://redis.io/docs/latest/develop/pubsub/)).
  - The default `client-output-buffer-limit pubsub 32mb 8mb 60` disconnects a subscriber whose
    buffer passes 32 MB, or stays above 8 MB for 60 s ([redis.conf](https://raw.githubusercontent.com/redis/redis/unstable/redis.conf);
    [Redis client handling](https://redis.io/docs/latest/develop/reference/clients/)). One slow
    subscriber connection drops **every** trip that instance relays, not just one.
  - In Redis Cluster, plain PUBLISH goes to every node. Sharded pub/sub (`SPUBLISH`, Redis 7.0+)
    routes by slot instead ([Redis pub/sub](https://redis.io/docs/latest/develop/pubsub/)). This
    doesn't matter on one laptop.
- **What OSS projects do:**
  - RideNow publishes every position to **one** global channel. Each pod drops positions for trips
    it has no stream for ([RedisSubscriberConfig](https://github.com/alixblu/RideNow/blob/HEAD/realtime-gateway/src/main/java/cloudnative/microservices/realtime/config/RedisSubscriberConfig.java)).
  - ridex hands the socket send to the broker's outbound pool, "so the ping that triggered it does
    not wait on any rider's socket" ([TripLocationBroadcaster](https://github.com/kumarprince06/ridex-platform/blob/HEAD/ridex-backend/src/main/java/com/ridex/trip/TripLocationBroadcaster.java)).
- *Our reasoning on channel layout:*
  - Per-trip channels mean SUBSCRIBE/UNSUBSCRIBE churn as riders connect, but each instance receives
    only what it needs.
  - A global channel costs every instance the full 1–3k msgs/s to parse and filter. That's cheap with
    2–3 instances.
  - Either is defensible. Per-trip channels with reference counting scale better.

## 4. Route progress: project GPS onto the planned polyline, monotonic, for ETA and "drop passed"

**Verdict: SUPPORTED for v1.** Industry's heavier tool is HMM map matching against the road graph.

- **Gojek does exactly our v1, on the client.** It checks whether the new location is within a few
  metres of a route segment (`PolyUtil.isLocationOnPath` with a tolerance), projects it onto the
  segment (Mercator plane, perpendicular foot), and then animates along each intermediate segment.
  Speed comes from the along-route distance divided by the time between the two fixes, because the
  speed reported by `FusedLocationProvider` is "highly unreliable". A changed route means a redraw
  ([Gojek, 2020](https://web.archive.org/web/20240618063652/https://blog.gojek.io/tips-for-building-smooth-live-tracking/)).
- **HMM map matching is the industry standard:**
  - Uber's CatchME runs HMM/Viterbi over trip traces to find map errors. It is offline, aggregated
    over many trips, on S2 cells ([Uber, 2019-04-25](https://www.uber.com/blog/mapping-accuracy-with-catchme/)).
  - Lyft researchers published a forward filter for real-time tracking that combines HMM map
    matching with Kalman-style free-space tracking ("sIMM") ([Murphy, Pao, Yuen, arXiv 1809.09755](https://arxiv.org/abs/1809.09755)).
  - OSRM's `match` service splits traces on gaps over 60 s. Its default GPS radius is a 5 m standard
    deviation, and the docs recommend passing the device's reported accuracy instead
    ([OSRM API](https://project-osrm.org/docs/v5.24.0/api/#match-service)).
  - GraphHopper's map matching (Java, Newson & Krumm HMM, Viterbi) is a Maven artifact. It is built
    around batch GPX, not streaming ([GraphHopper map-matching](https://github.com/graphhopper/graphhopper/tree/master/map-matching)).
- **GPS error is large:** in dense urban areas, GPS has "a margin of error of 50 meters or more"
  ([Uber, 2018-04-19](https://www.uber.com/blog/rethinking-gps/)).
- **Off-route handling:** the Mapbox Navigation SDK detects off-route and re-requests a route by
  default ([Mapbox docs](https://docs.mapbox.com/android/legacy/navigation/guides/off-route.md)).
  Default thresholds are not published on the pages we read.

## 5. Driver "arrived", grace period, no-show

**Verdict: MIXED.** Grace periods are well published. The "arrived" geofence radius has NO EVIDENCE
for any ride-hailing company.

| Service | Free wait after arrival | No-show / cancel rule | Source |
|---|---|---|---|
| Uber (global help) | 2 min, then per-minute fee (Black: 5 min) | no wait fee if a no-show fee is charged | [Uber help](https://help.uber.com/h/22b6db22-0f86-4765-ac72-da549a2302d7) |
| Uber 2016 pilot (uberX) | 2 min | no-show fee after 5 min | [TechCrunch, 2016-04-26](https://techcrunch.com/2016/04/26/no-you-cant-go-to-the-bathroom-first) **[old]** |
| **Uber Pool (UK)** | **2 min** | auto-cancel and £4 fee after 2 min | [Uber UK, 2019-11-04](https://www.uber.com/gb/en/blog/uberpool-cancellations) |
| Uber India (older city posts) | 5 min, then ₹1.5–2/min | — | [Uber India Hyderabad](https://www.uber.com/en-IN/blog/hyderabad/updates-to-your-pickup-experience) **[old]** |
| Ola India | — | driver may cancel with fee after **5 min** waiting; no fee if driver >5 min late | [Ola FAQ](https://www.olacabs.com/info/faqs) |
| Ola UK | — | no-show after 8 min | [Ola UK FAQ](https://ola.co.uk/faq/how-does-your-cancellation-fee-work/) |
| BlaBlaCar | — | 15 min either side (from `industry-carpool-practices.md`) | [BlaBlaCar T&Cs](https://legal.blablacar.com/en-gb/terms-and-conditions/) |
| Careem | 5–10 min before captain may cancel | — | [Careem help](https://help.careem.com/hc/en-us/articles/360001587348-How-long-should-my-Captain-wait-for-me) |
| Quick Ride, Rapido | no evidence found (Rapido: only user reports of wait fees after 5 min) | — | — |

On the geofence: Uber's pickup page mentions a 200 m radius only for adjusting the pickup pin
([Uber](https://www.uber.com/us/en/ride/how-it-works/pickups)) **[extract]**. Logistics vendors that do
gate "arrived" default to about 400 m and offer warn-or-block modes **[extract]**. That is too coarse
for a kerbside pickup.

## 6. Ride PIN / OTP at boarding

**Verdict: SUPPORTED. Lockout behaviour is NO EVIDENCE.**

- **Uber:** a 4-digit PIN that the rider says aloud and the driver enters. "You'll have 5 attempts to
  enter the correct PIN" ([Uber driver blog, 2019-12-02](https://www.uber.com/us/en/blog/pin-verification-drivers)).
  What happens after the fifth failure is not published. In India it is opt-in, either every ride or
  only at night ([Uber India newsroom, 2020-01-09](https://www.uber.com/in/en/newsroom/new-safety-features)).
- **Ola:** a 4-digit OTP on the "Track Ride" screen, shared "once you board your cab", on all ride
  types including Ola Share ([Ola blog, 2017-01-09](https://blog.olacabs.com/start-your-ola-rides-easily-with-an-otp/)) **[old]**.
  No published retry limit or lockout.

## 7. Privacy zone around the driver's home; hiding start/end in search

**Verdict: MIXED, with a design flaw.** Our planned countdown inside the zone feeds the published attack.

- **Dhondt et al., CCS 2022** ([TU Delft](https://repository.tudelft.nl/record/uuid:8618bbb7-f817-4ac6-a8af-5fc52104e8ce);
  [PDF](https://lepoch.at/files/epz-inference-attacks-ccs22.pdf)):
  - **How the attack works:** it combines where tracks enter the zone, the street grid, and the
    **distance covered inside the zone**. It found the protected location for up to 85% of zones in
    1.4M Strava activities, and still 55% at a 1 km radius.
  - **Countermeasures, from the paper's section 7, tested on 400 m zones:**
    - Rounding reported distances works best: the attack "fully breaks down" at about 500 m rounding.
    - Truncation, which removes everything inside the zone including its distance, "would
      effectively thwart our attack".
    - Random noise or shifts get "averaged out across activities".
    - Larger radii help only partly.
    - **Regenerating the zone makes the attack better**, because it creates more entry points.
  - *Our reasoning:* a daily commute from the same home is the attack's best case: many trips with the
    same endpoint.
- **Strava** hides the first and last 200 m by default and allows address zones up to 1 mile (see
  `industry-carpool-practices.md` section 7).
- **Carpool apps hiding the start:**
  - BlaBlaCar tells drivers to pick a specific public meeting point (stations, transit stops,
    car parks), but frames it as convenience, not privacy ([BlaBlaCar blog, 2016](https://blog.blablacar.com/blog/blablalife/travel-tips/ridesharing-meeting-points)) **[old]**.
  - Liftshare says outright: "We advise members not to meet at a home address for security reasons"
    ([Liftshare](https://hub.liftshare.com/en/knowledge/where-should-i-arrange-to-meet-my-car-share-partner)).
  - No evidence found on whether BlaBlaCar search results blur the driver's exact start. Reports say
    BlaBlaCar added live driver tracking to the meeting point ("Ease Pickup") ([dev.ua](https://dev.ua/news/blablacar-ease-pickup-1790680985)) **[extract]**.
  - Uber hides exact addresses in drivers' trip history (see the earlier case study).

## 8. Open-source Java/Spring projects with live location

**Finding: no well-starred Java/Spring project implements per-trip location fan-out.** The projects
that do are tiny and from 2025–26. The best-starred ones have none. Stars as of 2026-12-13.

| Repo | ★ | Live-location design | Copy / avoid |
|---|---|---|---|
| [weiguangli-io/rydr](https://github.com/weiguangli-io/rydr) | 638 | Spring Cloud; no SSE/WebSocket/STOMP code | — |
| [ZhuofanWu/TaxiAgent](https://github.com/ZhuofanWu/TaxiAgent) | 131 | HTTP report into Redis GEO with heartbeat expiry; no rider push | Copy: TTL "online" state |
| [xuchuangye/online-taxi-public](https://github.com/xuchuangye/online-taxi-public) | 15 | Course project: driver POSTs points to a map vendor; `SseController` keeps emitters in a static `HashMap`, uses `new SseEmitter(0L)` (never times out), registers no completion or error callbacks, and pushes via GET with content in the query string | **Avoid all of it**: not thread-safe, leaks emitters, single-instance only |
| [alixblu/RideNow](https://github.com/alixblu/RideNow) | 1 | SSE `GET /live/trips/{id}/location` plus one global Redis pub/sub channel | **Copy:** 403 unless the caller is the trip's passenger, 410 when the trip isn't tracked; jittered `retry:`; `X-Accel-Buffering: no`; **no event id, so reconnects don't replay and the client re-reads a REST snapshot**; per-trip stream cap and send throttle ([LocationStreamController](https://github.com/alixblu/RideNow/blob/HEAD/realtime-gateway/src/main/java/cloudnative/microservices/realtime/controller/LocationStreamController.java), [LocationRelay](https://github.com/alixblu/RideNow/blob/HEAD/realtime-gateway/src/main/java/cloudnative/microservices/realtime/service/LocationRelay.java)). Avoid: `userId` taken from the query string (a gap the author documents) |
| [kumarprince06/ridex-platform](https://github.com/kumarprince06/ridex-platform) | 0 | Java 21, Spring Boot 4.1, STOMP over WebSocket, `/topic/trips/{id}/location`, Spring's in-memory simple broker (the code comment says to switch to a Redis or RabbitMQ relay before running two instances); rider polling kept as fallback | Copy: sends off the ingest path, polling fallback |
| [Ayushraj06-bit/TripEngine](https://github.com/Ayushraj06-bit/TripEngine) | 0 | Spring Boot 4 modular monolith, STOMP user queue; ingest pipeline with stateless checks (range, accuracy, service area) in Java and stateful checks (sequence, throttle, implied speed, minimum move) in one Redis Lua script; a counter per outcome; circuit breaker on Redis; route points recorded only after pickup ([LocationIngestService](https://github.com/Ayushraj06-bit/TripEngine/blob/HEAD/backend/src/main/java/com/rideflow/location/internal/LocationIngestService.java)) | **Copy the validation pipeline** |

---

## What this means for us

Numbers below are our reasoning unless a source is named.

1. **Ingest: keep HTTP POST, batch and adapt.**
   - The phone samples every 1–2 s (as Grab's dataset does) and POSTs every 10 s with all samples
     (`accuracy`, `recordedAt`, per-trip `seq`).
   - Within ~1 km of the next stop it POSTs every 3–5 s (Uber, SafeBoda). The load test must model
     this.
   - Validate as TripEngine does (range, accuracy ≤ ~100 m, `seq` order, implied speed ≤ ~120 km/h)
     and count each outcome.
2. **SSE: keep it, made robust.**
   - Send a snapshot (state + latest position) on connect, with no event ids and no replay.
   - Heartbeat comment every 15 s; finite timeout with cleanup callbacks; jittered `retry:`;
     `X-Accel-Buffering: no`; check the caller belongs to the trip.
   - Add a polling fallback `GET /trips/{id}/live` (Gojek ran on polling alone).
   - Raise `server.tomcat.max-connections` (default 8192) and the OS file-descriptor limit, then
     measure open connections under load.
3. **Redis.**
   - Store the latest position as `SET trip:{id}:pos … EX 60`, never in Postgres (Gojek's
     reindexing lesson). Pub/sub carries positions only.
   - Write trip-state events (arrived, onboard, drop passed, ended) to Postgres first. Clients read
     them from the connect snapshot, so pub/sub is only a hint.
   - Never `send` on the Redis listener thread. Use a latest-wins slot per trip, drained by a virtual
     thread, so one slow phone can't trip the 32 MB pubsub buffer limit and drop the whole instance.
   - Per-trip channels with ref-counted SUBSCRIBE/UNSUBSCRIBE. Record the comparison with a single
     global channel in an ADR.
4. **Route progress v1 stays, with explicit parameters.**
   - Search window: last progress + `vmax·Δt` + accuracy. Tolerance: max(75 m, 1.5 × accuracy),
     because urban GPS error is 50 m+.
   - Off-route: 3 points in a row outside tolerance → `OFF_ROUTE`, ETA falls back to straight-line
     distance.
   - Drop passed: progress ≥ 30 m past the drop on 2 points in a row.
   - Speed comes from along-route distance over Δt (Gojek). Upgrade path: GraphHopper HMM.
5. **Arrival and no-show.**
   - "Arrived" only within 150 m of the pickup with accuracy ≤ 100 m.
   - The wait clock starts at max(arrivedAt, scheduled time).
   - Grace **3 min**, configurable: between Uber Pool's 2 min and Ola India's 5 min.
   - No rider penalty if the driver is more than 5 min late.
6. **PIN.** 4 digits, one per booking, checked server-side. After 5 wrong attempts (Uber's number),
   entry locks and the rider confirms "I'm in" in the app. A correct PIN moves the booking to ONBOARD,
   which is the evidence no-show disputes need.
7. **Privacy: change the design.**
   - **Remove the in-zone countdown**: it leaks the in-zone distance, the attack's main input.
   - **Truncate** in-zone route geometry in every rider-facing response.
   - Search returns only the rider's own pickup and drop points, never the driver's origin.
   - Pick a random zone offset once and **never regenerate it**.
   - Nudge drivers toward public start points (Liftshare).
8. **OSS.** Nothing is worth copying wholesale. Take RideNow's SSE endpoint hygiene and TripEngine's
   ingest validation. Treat online-taxi-public as the anti-pattern list.
