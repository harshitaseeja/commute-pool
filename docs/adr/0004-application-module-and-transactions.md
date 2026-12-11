# 0004. A Spring-free application module owns use cases and transaction boundaries

- **Status:** Accepted
- **Date:** 2026-12-11
- **Deciders:** Harshit, Claude

## Context

The domain (ADR-0001, ADR-0002) knows the rules but not the steps of a request. Booking a seat
is a sequence: lock the trip row, load its bookings, `trip.book(...)`, save. The row lock only
protects anything if all four steps run in **one** database transaction
([oss-java-spring-repos.md](../case-studies/oss-java-spring-repos.md) §2.1, §4 rec. 2: RideAustin's
lock ended up scoped to the wrong method; SvenWoltmann's adapter commits per save, which would
not cover a read-check-write).

So something must own "one use case = one transaction", and it must not drag Spring into the
domain (the enforcer rule forbids it).

## Decision drivers

- The booking transaction is obviously correct when read top to bottom.
- Use cases testable without Spring or a database.
- Boundaries checked by the build, not by convention.
- Little ceremony for a Java beginner.

## Options considered

### Option A: `@Transactional` services in the Spring `app` module (buckpal)
- **Pros:** the most common style; least code.
- **Cons:** use cases depend on Spring; the transaction is an annotation whose proxy rules
  (self-invocation, checked exceptions) are a classic source of "the lock didn't work" bugs.

### Option B: plain-Java use cases in `app` + an aspect around a custom `@UseCase` (arhohuttunen)
- **Pros:** use cases Spring-free; one transaction per use case automatically.
- **Cons:** AOP is invisible when reading the code; packages, not modules, keep Spring out.

### Option C: a third Maven module `application` with plain-Java use cases and a `Transactions` port
- **Pros:** the transaction is a visible call (`transactions.inTransaction(() -> ...)`) in the use
  case; the module's enforcer rule allows only the `domain` dependency, so Spring can't creep in;
  use cases are unit-tested with in-memory fakes. Matches the multi-module layout of
  SvenWoltmann/hexagonal-architecture-java.
- **Cons:** one more `pom.xml`; a little wiring code in `app`.

## Decision

**Option C.** Modules: `domain` ← `application` ← `app`. `application` holds the use cases
(`PublishTrip`, `SearchRides`, `BookSeat`) and the outbound ports they need (`Trips`,
`Transactions`), named in domain words as library and arhohuttunen do. `app` implements the ports
(JDBC, Spring `TransactionTemplate`) and the REST adapter, and wires everything in one
`@Configuration`. The application layer may use `java.time.Clock`; the domain still may not.

## Why not the others

- **A:** puts the most important correctness property behind proxy semantics, and Spring into the use cases.
- **B:** sound, but the transaction boundary is invisible in the code, which is the thing we most
  want a reader (and a reviewer) to see.

## Consequences

- **Good:** `BookSeat` reads as the four steps of framing §7; a fake `Trips` makes it unit-testable.
- **Bad / accepted risk:** a use case that forgets `inTransaction` gets one transaction per
  statement. Mitigated by the race test, which fails if the lock is outside the transaction.
- **Revisit when:** we need cross-cutting concerns on every use case (metrics, retries); then an
  aspect (Option B) over the same classes is cheap to add.

## References

- [oss-java-spring-repos.md](../case-studies/oss-java-spring-repos.md) §2, §3, §4
- ADR-0001 (Java, modules), ADR-0002 (Trip aggregate)
