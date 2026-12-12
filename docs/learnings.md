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
