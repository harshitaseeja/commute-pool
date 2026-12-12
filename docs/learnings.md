# Learnings log

Concepts we picked up along the way, in our own words, newest first.

<!-- Format: ## Concept — one-paragraph explanation, where it showed up, link to ADR/code -->

## A test runner can silently skip your tests
Maven's test runner (Surefire) only runs classes whose names end in `Test`, `Tests` or
`TestCase`. Our first property test was called `SeatAvailabilityProperties`, compiled fine, and
never ran; the build was green anyway. Renamed to `SeatAvailabilityPropertyTest`. Lesson: after
adding a test, check it appears in the "Tests run" output, and break the code once on purpose to
see the test fail (we did: removing the inner check in `SeatAvailability.peakLoad` was caught by
both an example test and the property test).

## Property-based testing in Java (jqwik)
jqwik is Java's Hypothesis. `@Property` methods get hundreds of generated inputs (`@ForAll`); a
`@Provide` method builds custom generators. When a case fails, jqwik **shrinks** it to the smallest
failing input, e.g. "one booking on [1, 2), you want [0, 2), capacity 1". We compare the fast
`fits()` against a slow version that checks every point. Code:
`domain/src/test/.../trip/SeatMapPropertyTest.java` and `TripBookingPropertyTest.java`.

## Seat counting is about the busiest point, not the number of bookings
A 3-seat car can carry 10 riders over a trip if no more than 3 are in it at once. Intervals are
half-open, `[pickup, drop)`, so a seat freed at a stop is reused there. We count with a
**difference array**: +seats where a booking starts, −seats where it ends, then a running sum
gives the load at every point in one pass. Intervals are route-point **indices**, not metres in a
`double`, because "same stop" must be an exact comparison and floating-point equality isn't.
Code: `trip/SeatMap.java`, framing §7, ADR-0002.

## Interfaces as ports
A Java `interface` declares methods without code. `WalkingDistance`, `StopPolicy` and
`TrafficModel` are ports: the matcher depends only on them, and adapters (live foot routing, a
precomputed H3 table, a time-of-day factor) plug in from outside. A one-method interface can be
filled in with a lambda: `StopPolicy.ANYWHERE = point -> true`.

## Records and typed IDs
A `record` is an immutable data class; the compiler writes the constructor, accessors, `equals`,
`hashCode` and `toString` (Python's frozen dataclass). A "compact constructor" validates fields.
Wrapping a `UUID` in `TripId`, `BookingId`, `RiderId` lets the compiler reject a booking id passed
where a trip id is expected.

## Value objects vs entities, and the aggregate
A **value object** is equal to another with the same fields (`GeoPoint`, `SeatInterval`): a
record fits. An **entity** has an identity that survives change: a booking that becomes a no-show
is still the same booking, so `Booking` and `Trip` are classes whose `equals` compares ids only.
An **aggregate** is a cluster of entities changed only through one root. `Trip` owns its
bookings; `trip.book(...)` is the only way in, so the seat rule runs on exactly the data the
booking transaction loaded under its row lock. A static `fits(bookings, ...)` anyone could call
with stale data was the hole this closes. ADR-0002.

## Sealed results instead of Optional
`Optional<Match>` said "no match" but not why. `MatchResult` is a **sealed interface** with two
permitted kinds, `Offer` and `Rejected(reason)`; a `switch` over it must handle both, and the
compiler checks that. The reasons ("route not nearby", "car full", "not on time"…) are what the
match-rate metric counts.

## Strategy pattern, and the method-object helper
Which pickup to offer is an open question, so it sits behind `PickupStrategy`; v1's
`ShortestWalkPickup` is one implementation, and a new rule is a new class, not an edit to the
matcher. The strategy returns a lazy **iterator** of pickups, best first, and the matcher takes
the first one that leads to a real offer. Our first version committed to the nearest pickup and
then rejected the trip if no drop worked after it; the review caught a U-turn route where the
far leg was a 99% match but the near leg went the wrong way. Inside `TripMatcher`, a private `Attempt` object holds what the steps share (seat map,
schedule, distances) so each step is a short method with few parameters.

## Bounds let you skip expensive work
- **Lower bound:** a walk is never shorter than the straight line. Sort candidate pickups by
  straight-line distance; once the next candidate's straight line is longer than the best walk
  found, no later one can win. On the test road that's 1–5 walking calls instead of 30+.
- **Upper bound:** every match rule gets easier as the drop gets closer to the destination. So a
  pickup that fails even with the best drop it could ever have (ignoring seats) is dropped
  before any walking call.
- **Cheaper filter first:** a lat/lon bounding box (four comparisons) before haversine (trig).
- **Mutation check:** break the code on purpose and see that a test fails. One of ours didn't at
  first. The test walking adapter used the same detour everywhere, so "nearest by straight line"
  always equalled "shortest walk" and the test couldn't tell them apart.

## Time and randomness come in from outside
Domain code never calls `Instant.now()` or creates random ids: `now` is a parameter and the caller
passes the booking id. Tests then control time, seeded demos replay exactly, and a client retrying
with the same booking id gets its existing booking back instead of a second one (idempotency).
An ArchUnit rule enforces it. Passing `now` in also caught a real bug: the first matcher offered
cars that had already driven past, because nothing compared the pickup ETA with the current time.

## Maven: the build tool, and a build that enforces architecture
Java code must be compiled, its libraries put on the classpath, and the result packaged into a
`.jar`. Maven does all of it from `pom.xml` (dependencies come from Maven Central, Java's PyPI).
`./mvnw` downloads the right Maven version itself, so only the JDK is installed. Our code is split
into modules; the `domain` module has an enforcer rule that **fails the build** if it ever gets a
dependency that ships with it (test libraries are fine). ADR-0001. **ArchUnit** goes further: a
test that reads the compiled classes and fails if, say, `trip` imports `matching` or packages
form a cycle. And `-Xlint:all -Werror` turns every compiler warning into a build failure.

## A wider walk can make a pickup "on time"
Found by a failing test, not by design. The time window is measured from when the rider reaches
the pickup. If the nearest point means waiting 32 minutes (over the 30-minute limit), a point
~180 m back along the route qualifies: the car arrives there earlier and the longer walk uses up
time, so the wait falls under 30. It follows our rules, but riders might prefer the short walk and
leaving later. Recorded under open problem 1. Test:
`MatcherTest.longerWalkCanCatchACarThatWouldMeanTooLongAWaitAtTheNearestPoint`.

## Three modules, and why the transaction is a visible call
`domain` (rules) ← `application` (use cases: the steps of a request) ← `app` (Spring: HTTP,
Postgres). Each module's build forbids the frameworks of the next. A use case asks for a
transaction with `transactions.inTransaction(() -> …)` instead of an `@Transactional`
annotation, so the boundary is in plain sight where the booking steps are written. ADR-0004.

## The last-seat race, measured
Twenty threads booked the last seat of a 1-seat trip at once. Without a lock, 2–6 bookings were
stored in 10 out of 10 runs: under READ COMMITTED, every transaction reads "0 bookings" before
anyone commits. `SELECT … FOR UPDATE` on the trip row makes them take turns, and the bookings are
read *after* the lock, so the second rider sees the first one's booking: 1 booking every run. A
lock taken outside a transaction is released at the end of its statement, and oversold just as
badly (up to 8). `docs/experiments/001-last-seat-race.md`.

## Don't trust the framework to classify every database error
Postgres reports a lock timeout as SQLSTATE `55P03`. Spring turned it into a generic
`UncategorizedSQLException`, not its lock exception, so our "503, retry" handler would never have
fired. A test that actually waited out the timeout caught it. The adapter now checks the SQLSTATE
and throws the application's own `TripBusyException`, part of the `Trips` port contract.

## Fakes that behave like the real thing
The in-memory `Trips` used in use-case tests stores *copies*: changing a loaded trip does nothing
until it is saved, just like a database. And its `lockById` throws if called outside a
transaction. A fake that is too forgiving lets the exact bugs through that the real adapter would
expose.

## Idempotent PUT with client-chosen ids
Trips and bookings are created with `PUT /trips/{id}` and `PUT /trips/{id}/bookings/{id}`. The
client makes the UUID, so a retry after a timeout hits the same resource: 201 the first time, 200
after, never a duplicate. Same id with a different body is a 400.

## A write that did nothing must not look like success
The first booking adapter "upserted" every booking with `ON CONFLICT (id) DO UPDATE … WHERE
booking.trip_id = excluded.trip_id`. When a client reused a booking id from another trip, the
`WHERE` was false, nothing was written, and the API still said "201 Created". Now inserts use
`ON CONFLICT DO NOTHING` and check the row count. Zero rows is an answer ("id taken"), not a success.

## Check-then-insert races too, even for "idempotent" requests
"Does trip X exist? No, then insert" lets two identical retries both see "no" and both insert;
one hits the primary key and the user gets a 500. Insert-if-absent first, then compare. The
database's unique index does the arbitration, and the second request waits for the first to commit.

## Values must survive the round trip
Java's `Instant` has nanoseconds; Postgres `timestamptz` keeps microseconds. A retry compared the
nanosecond value it was sent with the rounded value stored, decided they differed, and refused
its own retry. We now keep departures to the second at the boundary.

## Bound every input that sizes work
A `laterMinutes=1000000000` search scanned every trip in the database. Each request parameter
that decides how much work happens (radius, time window, route length) now has a cap. A
`TrafficModel.MAX_FACTOR` lets search work out how long ago a trip could have left and still
reach the rider.

## Measure before you optimise, and look at the profile, not the guess
The naive search broke as planned: it holds ~5 searches/s at Tier A (with a p95 18× over target)
and serves almost nothing at Tier B, against a target of 100/s. The surprise was *why*. A Java Flight Recorder profile (built into the JDK:
`jcmd <pid> JFR.start`, then `jfr print`) showed over 70% of CPU spent decoding route arrays from
Postgres, and under 5% in the matching we had worried about. The fix is to load fewer trips
(filter by place in the database), not to match faster. `docs/experiments/002-naive-search-tier-b.md`.

## An open load model doesn't wait for the server
k6's `constant-arrival-rate` starts N requests a second whatever happens. A closed model (each
virtual user waits for its last response) slows down when the server does, so it under-reports
latency ("coordinated omission"). Real riders don't wait for each other.

## Seeded simulation
The simulator draws everything from one `SplittableRandom` seed (its algorithm is fixed by the
JDK spec), keeps results in input order even when the HTTP calls run in parallel, and derives
trip ids from scenario + seed + index. Same scenario, same seed: the same files, the same
database, the same load test. Publishing twice is a retry, not a duplicate.

## A load test can lie in small ways
The first write-up of experiment 002 had to be redone after review. Its "achieved rate" divided
by a duration that included k6's graceful stop, so it looked as if the server capped
throughput. k6 itself dropped 9% of arrivals for lack of virtual users. Latency percentiles mixed
in fast 503s, which flattered the median. And "CPU pinning" isolated nothing, because the API ran
outside Docker. The conclusion survived; the numbers needed fixing. Report what the generator
delivered (`dropped`), latency of successes separately, and every setup limit next to the
results.

## Check exit codes, especially in pipelines
`simulator/sim.sh tier_b routes | tail -1` printed an empty line and exited 0, because the pipe
reports `tail`'s status, not the simulator's. The routing run had failed (rightly) on a
zero-length route, and the old routes file got published. Tools should fail loudly (non-zero
exit, refuse unknown options, refuse more than 1% unroutable trips), and scripts must look.

## A filter is only safe if the rules say so
Search may skip trips in the database only if no skipped trip could have been offered. Instead
of picking radii that "look right", the matcher now states its own necessary conditions: every
pickup lies within the walk radius (no walk is shorter than the straight line), and every drop
lies within `(1 − minMatch) × distance(start, destination)` of the destination (that's what a
match of at least minMatch means). The database filter is built from those, widened for its own
approximations, and a property test checks every offer against them. Then we ran the old and new
search side by side on the same data and compared all 3,764 offers.

## Geography is convenient, not free
PostGIS `geography` measures on the Earth's spheroid, so it works anywhere with metres. On our
~460-point routes the same `ST_DWithin` was 17× slower than on lines projected to UTM metres. For
one city, project once (UTM zone 43N for Bengaluru) and measure in metres; the price is that
another city needs its own projection.

## Index the shape you need, not the shape you have
A route needs ~460 points for booking (seat indices) but only ~31 to answer "does it pass within
1 km?". A Douglas–Peucker copy at 25 m tolerance is 14× smaller, fits in the row instead of a
TOAST table, and made the exact check 7× faster. It stays safe because every search radius is
widened by the same 25 m. Postgres keeps the copy in a generated column, so it can't drift.

## Splitting big geometries isn't always the fix
PostGIS's advice for long lines is to split them so their bounding boxes are tight. It didn't help
here: the trips found weren't false hits, they really do pass the rider, because Bengaluru's
commutes share a few corridors. Know which problem you have (loose boxes, or genuinely many
matches) before applying the standard fix.

## A timeout for requests also times out migrations
The 5 s `statement_timeout` sits on every pooled connection, Flyway's too. The first migration
that rewrote 93k rows was cancelled (and rolled back cleanly). `SET LOCAL statement_timeout = 0`
inside the migration lifts it for that transaction only; putting it in Flyway's connection setup
would have left the pooled connection without its cap afterwards.

## Shed load early, and say so
Spring Framework 7's `@ConcurrencyLimit` caps how many searches run at once. Its default *blocks*
the next caller, which is just a hidden queue; `policy = REJECT` refuses it immediately, and we
answer 503 with `Retry-After`. Size it with Little's law: in-flight requests = throughput ×
latency.

## Ties need a rule too
Comparing the old and new search showed the same offers in different orders. Many drivers share a
road, so scores tie exactly, and the order of tied offers (and which ones made the top 20)
depended on the order the database returned rows. A comparator used to cut a list must be a
total order: score, then earlier pickup, then trip id.

## Find the best twenty without scoring everything
When hundreds of trips match and we show twenty, most of the work is wasted. If each candidate
comes with a cheap upper bound on its score, load them best bound first and stop once the
twentieth best real score beats every bound left: the answer is exact, and the rest is never
touched. Search engines do the same (Lucene's block-max WAND). The bound must be provably
never too low; we test that with properties, and test the stop rule with a case where the bound
is loose on purpose, because a test where bound order equals score order can't tell "stop when
twenty are in hand" from the real rule. It couldn't: the mutation passed the first test.

## Lower bounds are widening in reverse
The filter widens radii so it never misses a trip; the ranking needs distances that never
overstate. Same reasoning backwards: a route point is no nearer than the simplified corridor less
its tolerance, and haversine is no shorter than UTM metres divided by the projection margin.

## Enforce the contract you depend on, at the boundary
"No walk is shorter than the straight line" started as a comment on the walking port. Once
search skipped trips because of it, a future adapter (a precomputed grid table) that undershoots
would silently hide offers. So the matcher now floors walks and drop distances at the straight
line, and the property test runs with deliberately dishonest adapters. A rule that only lives in
Javadoc is a hope, not a guarantee.

## Size caches from what you measured, not what you guessed
The route cache was sized from an estimate (~37 KB a route). A heap histogram said ~44 KB, and
`GC.heap_info`'s "used" (3 GB) was mostly garbage, not cache. Now the cache takes a share of
whatever heap the JVM has, at the measured size, so the same build fits a 4 GB laptop and a
512 MB free host.

## The bottleneck moves; follow it
M1 took five fixes, each aimed at what the last measurement blamed: the scan (filter in
PostGIS), then the number of trips loaded (top-k), then Postgres sending routes (cache), then the
cache being too small (compact routes). Each fix made the next bottleneck visible. Tier B went from
1 search in 61 at 1/s to 96% at 100/s. Guessing the final design up front would likely have built
H3 cells, and missed that most of the cost was moving bytes, not finding trips.

## Objects cost more than their data
A route point is 33 bytes of data. As a `RoutePoint` plus a `GeoPoint` it cost ~80 bytes: two
object headers, references, padding. Five primitive arrays brought a cached route from 44 KB to
17 KB, which is what let the whole morning fit in memory.

## Throwaway data doesn't belong in the system of record
A live position is useful for ten seconds and must not be kept at all (framing §8.3). Writing
3,000 a second to Postgres would put load on the database search already strains, and leave a
history we'd then have to delete. Gojek moved driver pings out of Postgres for this reason: every
write re-indexed. We keep the latest fix per trip in memory or Redis with a TTL. A report never
reaches Postgres, and the server used half a core at 3,000/s (experiment 004).

## State goes in the database, events only announce it
Start, boarding and no-show change who sits where, so they go through the `Trip` aggregate under
the row lock and are stored. The live events that tell riders about them can be lost (Redis
pub/sub is at most once) without harm: a rider who reconnects reads the current state. Only
positions, which the next report replaces, travel as events alone.

## Never let a slow reader slow the writer
One rider on a bad connection must not delay the driver's report or the other riders. Each SSE
stream has its own virtual thread, and the feed only drops the event into a "latest wins" slot
and wakes that thread. A rider who falls behind skips to where the car is now, which is what
they want anyway. Redis would otherwise build up a per-server output buffer and, past its limit,
disconnect every trip on that server.

## A privacy zone is only as good as what leaks inside it
The first version showed a countdown that ticked down as the car moved inside the zone. That is
the in-zone distance, the main input of the attack that beat 85% of Strava's zones. Now the
countdown runs from the schedule, and the zone's centre is offset and kept per driver, so many
trips can't be averaged. One leak remains and is written down: the time from Start to the car
appearing at the edge.

## A reconnect storm is a load test you forgot to run
6,000 riders opened their streams in the same second, and 977 got 503: each open loaded the whole
trip with its route, only to check whose booking it was. That is also what a server restart looks
like, since every browser reconnects at once. Opening a stream now reads one booking row.

## The load generator is part of the system under test
On one laptop, the generator's 6,000 streams and 6,000 driver threads share the CPU with the API.
They are probably most of the p99 (158 ms, against a p50 of 5 ms). The first runs also failed at
TCP connect: the generator opened 6,000 connections in 2 s, and the listen queue overflowed.
Ramping drivers in over 20 s, as real trips start across a morning, fixed it. A test that starts
everyone at once tests the startup burst, not the steady state.

## Adding a generated column rewrites the table
`expected_departure` is a stored generated column, so adding it rewrote all 97k trips while
holding the table's lock for 66 s. On a live system that is an outage. The usual way: add a
plain nullable column, backfill in batches, then `CREATE INDEX CONCURRENTLY`.

## An index that ignores time gets slower every day you keep
M1's GiST index held route corridors, and the departure filter came after it. With one day
stored that looked fine; with three, the index returned 14k nearby trips of every day for 404
useful ones, and the search answered half as many riders. One GiST index on (departure, corridor)
(`btree_gist`) fixed it: 5–20 ms. A test that holds one day of data can't show a problem that
grows with the days.

## Profile before you optimise, and again after
Real walking made search 3–4× slower under load. The CPU profile pointed at the walking tree's
own index (haversine over boxed hash-grid cells), and rewriting it helped a lot. The next two
guesses (a global lock, `Math.asin`) changed nothing measurable. What was left was Postgres
running at its 3 cores, where a little more work tips the queue over. Each guess cost a load
test, and only the profile said which ones were worth making.

## One at a time is not under load
One search at a time, real walking was 15% slower. At 80 searches/s it answered a quarter fewer
riders, because a system near its knee turns small extra work into long queues. Measure at the
rate you care about, and back to back against a baseline: run-to-run spread on a shared laptop
was ±10 points.

## A routing engine's nodes are junctions, not the road
The walking tree first measured walks to the nearest node. But nodes are junctions, and 5% of
pickups sat mid-block, more than 75 m from any, so they looked unreachable on foot. Keeping each
node's parent turns nodes into edges, and the walk can end at the point on the road nearest the
pickup.

## Use the data the client already has
Whether a car may stop depends on which road it's on: the flyover, or the road beneath it, a
metre away in 2D. Only the route knows. The routing engine that drew the route already returns
road tags along it, so the driver's app sends a flag with each vertex. The server never has to
guess from geometry.

## A longer timeout hides a bug; find out why first
A concurrency test began failing in the full suite. The first fix tripled its timeout, and it
still failed. The real cause: the JDK's HTTP client defaults to HTTP/2, and over plain HTTP it
can hold a second request until the first connection's upgrade settles. The first request was
deliberately stuck, so the second never started. HTTP/1.1, one connection per request, fixed it.

## Defaults are decisions someone else made
A Redis client that waits 60 s, and a JDBC driver with no socket timeout. Both are reasonable
defaults for someone, and both turned a 30 s outage into hung requests and stale data for us.
Every remote call needs a timeout chosen for what's on the other end of the request: half a
second for a cache on the same network, a few seconds for a database query, and a breaker in
front of anything optional.

## A breaker that reopens to everyone isn't much of a breaker
After its cool-off, our walking circuit breaker let every search through to a still-frozen
GraphHopper, and each waited out the full timeout: p95 1 s every 10 s. Half-open means one
request probes and everyone else keeps the fallback until it answers.

## Keep the live path independent of the slow, precious thing
Positions never touch Postgres, so with Postgres paused for 30 s, cars kept reporting and riders
already watching kept seeing them, without a single error. Only new streams failed (opening one
reads the booking). That was a design choice in M2 for load; in M5 it
turned out to be a resilience choice too.

## Shedding is what lets a system come back
With Postgres at a sixth of its CPU, search answered half the riders and told the others to
retry at once. When the CPU came back, there was no queue to drain, so it was healthy in the
next second. A system that queues everything during an overload spends the time after it
answering requests whose callers have already left.
