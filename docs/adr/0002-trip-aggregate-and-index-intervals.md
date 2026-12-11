# 0002. Trip is the aggregate; seats are counted over route-point indices

- **Status:** Accepted
- **Date:** 2026-12-11
- **Deciders:** Harshit, Claude

## Context

M0's first domain model had `Trip` and `Booking` as Java records and a static
`SeatAvailability.fits(bookings, interval, seats, capacity)` that anyone could call with any list
of bookings. Seat intervals were `[fromOffset, toOffset)` in metres, stored as `double`.

An independent code review and a survey of Java carpool/booking repos
([oss-java-spring-repos.md](../case-studies/oss-java-spring-repos.md)) found three problems:

1. **Nothing tied the seat rule to the locked row.** The booking path (framing §7) locks the trip
   row with `FOR UPDATE`, then checks seats. If the check is a free function, any caller can run
   it on a list of bookings loaded *before* the lock, and the lock protects nothing.
2. **Exact `double` equality decided seat reuse.** "Rider A gets off where rider B gets on" only
   works if both offsets are bit-for-bit equal. A route with a repeated vertex produced two points
   with the same offset, and `SeatInterval` threw.
3. **Records compare by value.** Two bookings with the same fields are "equal" even if they are
   different bookings; a booking whose status changes is a different value. Entities have identity.

Scale: Tier B is ~100k trips a day, a handful of bookings each. Per-trip work is tiny; correctness
under concurrency is what matters.

## Decision drivers

- No oversell, ever, including under concurrent bookings of the last seat.
- The seat rule lives in one place that the booking transaction can't bypass.
- Future features (cancellations, driver approval with a lease) add states, not new algorithms.
- Readable for a Java beginner; idiomatic for a Java interviewer.

## Options considered

### Option A: keep records and a static `fits()`
- **Pros:** least code; already tested.
- **Cons:** problems 1–3 above stay.

### Option B: `Trip` aggregate class owning its bookings; intervals over route-point indices
- **Pros:** `trip.book(...)` is the only way to add a booking, so the check and the insert are
  one operation on the object the repository loaded under the lock (the VamosTam
  `findByIdForUpdate` → `ride.addBooking()` shape). Index intervals make seat reuse exact.
  Entities get identity equality.
- **Cons:** more code; the persistence adapter must map the aggregate (rehydrate with bookings).

### Option C: a separate `SeatInventory` aggregate per trip (like railway seat ledgers)
- **Pros:** booking writes don't touch the trip row; fits very high contention.
- **Cons:** two aggregates to keep consistent; contention here is a handful of riders per trip,
  so the extra machinery buys nothing at our scale.

## Decision

**Option B.** `Trip` is a class with identity equality that owns its route, capacity and bookings.

- `book(bookingId, rider, interval, seats, now)` checks and adds in one step and throws
  `NoSeatsLeftException` if the stretch is full. The **caller supplies the booking id**, which
  makes booking idempotent: a retry with the same id and request returns the existing booking;
  the same id with a different request is refused. It also keeps seeded demos reproducible (the
  domain never generates ids or reads the clock; an ArchUnit rule enforces it).
- `markNoShow(bookingId, now)` is refused before departure, so a seat can't be freed and resold
  in advance. The finer rule (driver's GPS at the pickup, grace period over) comes with live trips.
- `restore(...)` rebuilds a stored trip and checks route and capacity in one pass.
- `SeatMap` is a public, read-only snapshot of seats taken at each point (a difference array).
  Matching reads it; only `Trip` creates it and only `Trip` can change bookings.
- `SeatInterval` is `[fromIndex, toIndex)` over the route's densified points.
- Whether a booking holds a seat is `occupiesSeatAt(now)`. In v1 it ignores `now`; that is a
  deliberate, documented seam for the planned `PENDING` status with a lease (framing §7), so
  adding it changes one method, not every caller.

## Why not the others

- **A:** leaves the lock and the rule separable, which is the exact bug the lock exists to prevent.
- **C:** solves contention we don't have; revisit only if one trip sees many concurrent bookings.

## Consequences

- **Good:** seat reuse is an integer comparison; the property test checks the aggregate never
  exceeds capacity whatever order bookings arrive in.
- **Bad / accepted risk:** a booking's interval only means something together with its route, so
  the route's points must never be re-densified after publishing (routes are immutable anyway).
- **Bad / accepted risk:** loading a `Trip` loads its bookings. Search must filter trips by
  geometry and time *before* loading aggregates.
- **For the persistence adapter:** `Trip` doesn't track which bookings are new or changed, so the
  `Trips` port has explicit writes (`addIfAbsent(trip)`, `addBooking(tripId, booking)`) instead of
  "save this trip". An earlier "upsert all bookings" design was dropped after review: a booking id
  already used on another trip made the upsert write nothing while the client was told "201"
  (ADR-0005). Status changes (no-shows) will get their own explicit write when that use case exists.
- **Revisit when:** one trip regularly sees concurrent booking conflicts (then Option C), or we
  allow editing a published route.

## References

- [oss-java-spring-repos.md](../case-studies/oss-java-spring-repos.md) §1, §4 (VamosTam, 12306, ddd-by-examples/library)
- [industry-carpool-practices.md](../case-studies/industry-carpool-practices.md) §4, §5
- Vaughn Vernon, *Implementing Domain-Driven Design*, ch. 10 "Aggregates"
