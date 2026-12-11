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
