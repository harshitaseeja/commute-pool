# Open-source Java / Spring Boot repos: carpool, ride-hailing, seat booking, reference architectures

Surveyed 2026-12-11 using `gh search repos`, `gh search code`, and by reading the source files linked below
through the GitHub API and raw.githubusercontent.com. Star counts and "last push" dates are from the GitHub API on
that day. Every claim links to the file it comes from.

**Caveat about the landscape.** There is no well-starred, production-grade, open-source Java *carpool* backend.
The repos with many stars are either train ticketing (12306, train-ticket), Android clients, or ride-hailing
teaching projects. The carpool backends that look most like ours are new projects with 0–1 stars (2025–2026).
I picked repos for the patterns they show, not for their popularity, and I mark the stars so we keep that in mind.

---

## 1. Domain repos

### 1.1 Summary table

| Repo | Stars | Last push | Domain | Structure | Seats / segments model | Booking concurrency | Geo matching | Tests |
|---|---|---|---|---|---|---|---|---|
| [nageoffer/12306](https://github.com/nageoffer/12306) | 3804 | 2026-03-12 | Train tickets (China 12306 clone) | Spring Cloud microservices, layered (`controller/service/dao`), MyBatis-Plus | One row **per seat per adjacent station hop** (`t_seat`: train, carriage, seat_no, start_station, end_station, status) | Redis token bucket (Lua) per station pair → per-train+seat-type local `ReentrantLock` **and** Redisson fair lock → `@Transactional` DB update of every hop row | n/a (station graph) | Few |
| [FudanSELab/train-ticket](https://github.com/FudanSELab/train-ticket) | 934 | 2025-11-21 | Train tickets (microservice **benchmark**) | ~40 Spring Boot services over REST | Sold tickets per (train, date, seat class); seat chosen relative to station index | **None**: read sold tickets over REST, pick a random free seat number | n/a | Benchmark harness; designed to contain faults |
| [weiguangli-io/rydr](https://github.com/weiguangli-io/rydr) | 638 | 2026-03-09 (created 2020) | Ride-hailing (Chinese course project) | Spring Cloud Netflix (Eureka, Hystrix), layered | Order grabbed by one driver | Side-by-side variants: no lock, JVM lock, MySQL insert-a-lock-row, Redis SETNX, Redisson, RedLock | Map vendor API | Almost none |
| [ZhuofanWu/TaxiAgent](https://github.com/ZhuofanWu/TaxiAgent) | 131 | 2026-09-13 | Ride-hailing + LLM agent | Single Spring Boot app, layered, MyBatis-Plus | Order assigned to one driver | Redis Lua pre-check + **conditional UPDATE in DB as the final word** (`WHERE status = CREATED AND driver_id IS NULL`) | **Redis GEO** (`GEOSEARCH`, 3 km) for online drivers and open orders | Some |
| [ride-austin/server](https://github.com/ride-austin/server) | 16 | 2019-10-03 | Ride-hailing; code of the real non-profit RideAustin | ~40-module Maven build, layered; Spring StateMachine for ride flow | One ride per driver | `@Lock(PESSIMISTIC_WRITE) findOneForUpdate` on `Ride`, wrapped with `@Retryable` | **Redis GEO** for active drivers + polygon areas for queues and surge | ~420 integration-test files (`app-itests`, Docker) |
| [GiroeStefanBogdan/rideshare-backend](https://github.com/GiroeStefanBogdan/rideshare-backend) | 1 | 2026-11-23 | **BlaBlaCar clone** (Spring Boot 4.1.1, Postgres, Flyway) | Layered (`controller/service/repository/model`), JPA | `RideStop(stop_order, available_seats, cumulative_price)`; `Booking(from_stop, to_stop, seats)`; a **counter on every leg** | `SELECT … FOR UPDATE` on ride + `PESSIMISTIC_WRITE` on all its stops + `@Version` on stops; check every leg in `[from,to)`, decrement each | PostGIS `ST_DistanceSphere` from admin-unit points (no index used in the filter) | Unit + controller contract tests |
| [Marcin-Kwiatkowski-NA/VamosTam](https://github.com/Marcin-Kwiatkowski-NA/VamosTam) ("vamigo") | 0 | 2026-07-13 | **Intercity carpool** | Package-by-feature (`ride`, `match`, `seat`, `booking` …), JPA + hibernate-spatial, ArchUnit | **`Ride` aggregate owns `RideBooking`s**; free seats on a stretch = `totalSeats − max over legs of occupied seats` (the same idea as our `peakLoad`) | `findByIdForUpdate` (PESSIMISTIC_WRITE) on `Ride`, then `ride.addBooking(...)` enforces capacity | PostGIS geography via hibernate-spatial predicates (`withinRadius`, sum-of-distances score) | **`BookingConcurrencyIT`**: two threads race for the last seat (Testcontainers Postgres) |
| [nh-phu/carpool](https://github.com/nh-phu/carpool) | 0 | 2026-10-29 | Carpool | Layered, small | Whole-trip `availableSeats` counter (no segments) | `findByIdForUpdate` then decrement | **Route corridor in SQL**: route stored as PostGIS `geography` LineString; `ST_DWithin(route, pickup)` and `ST_DWithin(route, drop)` plus `ST_LineLocatePoint` so pickup comes before drop | Minimal |

Also looked at (patterns only, not ranked):

- [Dogwoods04/taximate](https://github.com/Dogwoods04/taximate) (0★, 2026-12-01). Taxi-share matching. Each module has `api / application / domain / web` packages, Spring Modulith-style by convention only, without the dependency. Outbound ports (`RoutePort`, `WalkingRoutePort`) sit in `externalmobility/api`, with Kakao/Tmap/mock adapters. PostGIS `ST_DWithin` on origin **and** destination `geography` columns ([TripSpatialQuery](https://github.com/Dogwoods04/taximate/blob/HEAD/backend/src/main/java/kr/siheung/taximate/trip/application/TripSpatialQuery.java)). Has a `DistributedLock` interface with local and Redisson implementations.
- [vidhika-anjne/Ride-Mate](https://github.com/vidhika-anjne/Ride-Mate) (0★). Turns a route into a set of **H3 res-8 cells**, filling in points every 250 m ([H3Service](https://github.com/vidhika-anjne/Ride-Mate/blob/HEAD/src/main/java/com/vidhika/ridemate/service/H3Service.java)). It stores the cell set in a **JSON column** (`LongSetJsonConverter`), which no index can use. Take the idea, not the storage.
- [kopytovskiy/companero-bot](https://github.com/kopytovskiy/companero-bot) (17★). Hitchhiking Telegram bot on MongoDB `$nearSphere` ([DriverCollection](https://github.com/kopytovskiy/companero-bot/blob/HEAD/src/main/java/com/companerobot/misc/DriverCollection.java)). Static helper classes, no layering.
- [vishnupriyas2006/dynamic_ride_sharing_and_carpooling](https://github.com/vishnupriyas2006/dynamic_ride_sharing_and_carpooling) (23★). The usual tutorial **anti-pattern**: read `ride.getAvailableSeats()`, compare, `setAvailableSeats(x − n)`, `save()`, with no transaction, no lock and no `@Version` ([BookingController](https://github.com/vishnupriyas2006/dynamic_ride_sharing_and_carpooling/blob/HEAD/Desktop/project%20for%20pep/backend/src/main/java/com/example/demo/BookingController.java)). Matching is `from_city = ? AND to_city = ?`. This is a lost-update bug; it is the "naive version" our load test should break.

### 1.2 Notes per repo

**12306 (nageoffer/12306): segment seats at extreme contention.**
- Seat model: [`SeatDO`](https://github.com/nageoffer/12306/blob/HEAD/services/ticket-service/src/main/java/org/opengoofy/index12306/biz/ticketservice/dao/entity/SeatDO.java) has one row per (seat, adjacent hop). To book A→D, the code works out the hops A→B, B→C, C→D and sets each row to LOCKED in [`SeatServiceImpl.lockSeat`](https://github.com/nageoffer/12306/blob/HEAD/services/ticket-service/src/main/java/org/opengoofy/index12306/biz/ticketservice/service/impl/SeatServiceImpl.java). This is the train version of our half-open `SeatInterval`, made discrete by station.
- Fast path: a Redis hash holds the remaining count per (start, end, seat type). A Lua script checks every requested pair and decrements **every pair that overlaps the journey** in one atomic step ([ticket_availability_token_bucket.lua](https://github.com/nageoffer/12306/blob/HEAD/services/ticket-service/src/main/resources/lua/ticket_availability_token_bucket.lua)). Only requests that get a token go on to the locks and the DB ([`TicketServiceImpl.purchaseTicketsV2`](https://github.com/nageoffer/12306/blob/HEAD/services/ticket-service/src/main/java/org/opengoofy/index12306/biz/ticketservice/service/impl/TicketServiceImpl.java)). V1 is simpler: one Redisson lock per train around a `@Transactional` method.
- Cache stays in sync through Canal (MySQL binlog) consumers, e.g. `TicketAvailabilityCacheUpdateHandler`.
- Relevance: built for millions of people competing for one train at Chinese New Year. That is our flash-sale project, not commute-pool (≤ 6 seats per trip, few riders per trip). What we can take is the **segment model**, not the Redis machinery.

**train-ticket (FudanSELab): a counter-example.** [`SeatServiceImpl.distributeSeat`](https://github.com/FudanSELab/train-ticket/blob/HEAD/ts-seat-service/src/main/java/seat/service/SeatServiceImpl.java) fetches sold tickets from another service over REST, then picks `rand.nextInt(range)+1` until it finds a free seat number. Nothing stops two concurrent requests from picking the same seat. It is a research benchmark that ships with deliberate faults, so read it as a list of what goes wrong, not as a design.

**rydr: lock strategies side by side.** [`service-order/.../service/impl`](https://github.com/weiguangli-io/rydr/tree/HEAD/rydr/service-order/src/main/java/com/rydr/order/service/impl) has `GrabNoLock`, `GrabJvmLock`, `GrabMysqlLock` and others. [`MysqlLock`](https://github.com/weiguangli-io/rydr/blob/HEAD/rydr/service-order/src/main/java/com/rydr/order/lock/MysqlLock.java) takes a lock by inserting a row with a unique key, and on failure sleeps 10 ms and calls itself again. Useful for teaching, but every variant is an *external* mutex around code that reads and then writes. A row lock or a conditional update inside the DB transaction is simpler and is what the better repos use.

**TaxiAgent: the DB has the final word.** The Javadoc on [`OrderGrabService`](https://github.com/ZhuofanWu/TaxiAgent/blob/HEAD/src/main/java/com/fancy/taxiagent/service/base/OrderGrabService.java) says the Redis Lua step only speeds things up. The optimistic DB update is the one authority, and the Redis reservation must be undone if the DB update affects 0 rows. The DB step in [`RideOrderServiceImpl`](https://github.com/ZhuofanWu/TaxiAgent/blob/HEAD/src/main/java/com/fancy/taxiagent/service/impl/RideOrderServiceImpl.java) is a conditional `UPDATE … WHERE order_status = CREATED AND driver_id IS NULL`, followed by a check of the affected row count. Geo uses Redis `GEOSEARCH` over a shared `driver:geo:online` key.

**RideAustin: a production ride-hailing codebase.**
- A ~40-module Maven reactor ([pom.xml](https://github.com/ride-austin/server/blob/HEAD/pom.xml)): `domain` (JPA entities and repositories), `ride-dispatch`, `active-drivers`, `locations`, `surge-pricing`, `payments`, and others. Modules are layers and technical slices, not hexagonal.
- Ride lock: [`RideRepository.findOneForUpdate`](https://github.com/ride-austin/server/blob/HEAD/domain/src/main/java/com/rideaustin/repo/jpa/RideRepository.java) uses `@Lock(PESSIMISTIC_WRITE)`. It is called through [`RideLoadService.findOneForUpdateWithRetry`](https://github.com/ride-austin/server/blob/HEAD/domain/src/main/java/com/rideaustin/service/ride/RideLoadService.java), which has `@Retryable(maxAttempts=5)` and `@Transactional`. Lesson: a row lock is only held while the **caller's** transaction is open, so the method that reads and then writes must own the transaction.
- Live driver positions in Redis GEO ([`ActiveDriverLocationService`](https://github.com/ride-austin/server/blob/HEAD/locations/src/main/java/com/rideaustin/service/ActiveDriverLocationService.java)). The ride life cycle is a Spring StateMachine with guards and actions, persisted to Redis (`ride-dispatch/.../dispatch`).
- Testing: a large `app-itests` module of dispatch and redispatch scenarios against Docker, named after test-case IDs.

**rideshare-backend (BlaBlaCar clone, Spring Boot 4.1.1).** The domain repo closest to the problem we have to solve.
- Model: [`RideStop`](https://github.com/GiroeStefanBogdan/rideshare-backend/blob/HEAD/src/main/java/com/example/blablacar/model/ride/RideStop.java) has `stop_order`, `available_seats`, `cumulative_price_per_seat`, `@Version`, and is unique on (ride_id, stop_order). [`Booking`](https://github.com/GiroeStefanBogdan/rideshare-backend/blob/HEAD/src/main/java/com/example/blablacar/model/ride/Booking.java) has `from_stop`, `to_stop` and `seats`.
- [`RideService.reserveSeats`](https://github.com/GiroeStefanBogdan/rideshare-backend/blob/HEAD/src/main/java/com/example/blablacar/service/ride/RideService.java) runs in one transaction:
  1. `rideRepository.findByIdForUpdate`;
  2. `rideStopRepository.findAllByRide` (PESSIMISTIC_WRITE);
  3. keep the legs with `stopOrder >= from && < to`, which is half-open like ours;
  4. throw `NotEnoughSeatsException` if any leg has fewer free seats than requested;
  5. decrement each leg and insert the booking.
- Search: SQL takes `MIN(available_seats)` over the legs in `[from,to)` and ranks by `ST_DistanceSphere` ([RideSearchRepositoryImpl](https://github.com/GiroeStefanBogdan/rideshare-backend/blob/HEAD/src/main/java/com/example/blablacar/repository/ride/RideSearchRepositoryImpl.java)).
- Difference from us: it keeps **per-leg counters** (denormalized; reads are O(1) per leg, but every write touches every leg and cancellations must add the seats back). We **compute** load from the booking rows. Both are correct under the trip-row lock.

**VamosTam / vamigo (intercity carpool).** Its design is the closest to ours.
- [`Ride`](https://github.com/Marcin-Kwiatkowski-NA/VamosTam/blob/HEAD/vamigoApp/src/main/java/com/vamigo/ride/Ride.java) is an aggregate root that owns its bookings. `addBooking(...)` and `confirmBooking(...)` call `getAvailableSeatsForSegment(boardOrder, alightOrder)`, which loops over legs and computes `totalSeats − maxOccupied`. Pending bookings count as occupied (comment: "Booking is still PENDING so its seats are already counted").
- [`BookingServiceImpl.createBooking`](https://github.com/Marcin-Kwiatkowski-NA/VamosTam/blob/HEAD/vamigoApp/src/main/java/com/vamigo/ride/BookingServiceImpl.java) is `@Transactional`: it calls `rideRepository.findByIdForUpdate(rideId)` and then `ride.addBooking(...)`. **That is our planned design, with the capacity check living on the aggregate.**
- [`BookingConcurrencyIT`](https://github.com/Marcin-Kwiatkowski-NA/VamosTam/blob/HEAD/vamigoApp/src/test/java/com/vamigo/ride/BookingConcurrencyIT.java): two threads race for the last seat through the real HTTP endpoint. It asserts exactly one 201 and that the loser gets 409, and repeats the test to catch flakiness.
- Geo: [`GeoMatchPredicates`](https://github.com/Marcin-Kwiatkowski-NA/VamosTam/blob/HEAD/vamigoApp/src/main/java/com/vamigo/match/internal/GeoMatchPredicates.java) keeps SRID 4326, the `geography` cast, metre units and the scoring formula in one place.
- [`LayeringRulesTest`](https://github.com/Marcin-Kwiatkowski-NA/VamosTam/blob/HEAD/vamigoApp/src/test/java/com/vamigo/architecture/LayeringRulesTest.java) (ArchUnit) openly says it leaves out the "domain must not depend on Spring" rule because the code already breaks it. That is the drift our Maven enforcer rule is meant to prevent.

**nh-phu/carpool: route corridor matching in PostGIS.** [`TripRouteRepo`](https://github.com/nh-phu/carpool/blob/HEAD/backend/src/main/java/com/carpool/backend/trip/TripRouteRepo.java) stores the routing-engine polyline as `geography`. Search is `ST_DWithin(route, pickup, r) AND ST_DWithin(route, drop, r)`, then `ST_LineLocatePoint` for both points with `pickup_position < dest_position` (right direction), ordered by total walk distance. It is the PostGIS counterpart to our "densified route points + H3 cells".

---

## 2. Reference architectures

| Repo | Stars | Last push | Shape | Notes |
|---|---|---|---|---|
| [thombergs/buckpal](https://github.com/thombergs/buckpal) | 2575 | 2024-06-03 | Hexagonal, **single module** | Packages `adapter.in.web`, `adapter.out.persistence`, `application.port.in`, `application.port.out`, `application.domain.model`, `application.domain.service` |
| [ddd-by-examples/library](https://github.com/ddd-by-examples/library) | 6084 | 2026-09-17 | Modular monolith, hexagonal inside the complex context, CRUD elsewhere | `lending/patron/{model,application,infrastructure}`; Vavr; Spring Data JDBC and `JdbcTemplate`, **no JPA** |
| [citerus/dddsample-core](https://github.com/citerus/dddsample-core) | 5285 | 2025-06-02 | Classic DDD layers: `domain/application/infrastructure/interfaces` | `Cargo` aggregate with `Itinerary`/`Leg` value objects; domain service **interface** `RoutingService` in `domain.service`, implemented in `infrastructure.routing` |
| [SvenWoltmann/hexagonal-architecture-java](https://github.com/SvenWoltmann/hexagonal-architecture-java) | 242 | 2026-12-10 | Hexagonal, **multi-module Maven**: `model`, `application`, `adapter`, `bootstrap` | Branches `with-spring-boot`, `with-quarkus`, `without-jpa-adapters` |
| [arhohuttunen/hexagonal-architecture-spring-boot](https://github.com/arhohuttunen/hexagonal-architecture-spring-boot) | 191 | 2026-05-16 | Hexagonal, **two modules**: `coffeeshop-application` (plain Java, JUnit 6 + AssertJ only) and `coffeeshop-infrastructure` (Spring Boot) | **The closest structural match to our `domain` + `app` split** |
| [spring-projects/spring-modulith](https://github.com/spring-projects/spring-modulith) (examples) | 1219 | 2026-11-27 | Package per module, `internal` sub-packages, events | `ApplicationModules.of(App.class).verify()` |
| [sivaprasadreddy/spring-modular-monolith](https://github.com/sivaprasadreddy/spring-modular-monolith) | 192 | 2026-12-11 | Spring Modulith; each module has `domain/web/…` and a public `XxxApi` | Good larger Modulith example |
| [xmolecules/jmolecules](https://github.com/xmolecules/jmolecules) + [jmolecules-integrations](https://github.com/xmolecules/jmolecules-integrations) | 1577 / 117 | 2026-11-27 | Annotations and types (`AggregateRoot`, `Identifier`, `@Port`, `@DomainLayer`) plus ArchUnit rules | `JMoleculesDddRules.all()`, `JMoleculesArchitectureRules.ensureHexagonal()` |
| [TNG/ArchUnit](https://github.com/TNG/ArchUnit) | 3930 | 2026-12-11 | Library | Used by buckpal, library, SvenWoltmann and VamosTam |

### 2.1 What each one does, with evidence

- **Package naming.**
  - buckpal checks the full `adapter.in.web / adapter.out.persistence / application.port.in / application.port.out / application.domain` layout with its own ArchUnit DSL ([DependencyRuleTests](https://github.com/thombergs/buckpal/blob/HEAD/src/test/java/io/reflectoring/buckpal/DependencyRuleTests.java)), plus a rule that `application.domain.model` depends on nothing except `java..` and `lombok..`.
  - SvenWoltmann uses the same `port.in` / `port.out` / `adapter.in.rest` / `adapter.out.persistence.jpa` names, split across Maven modules.
  - arhohuttunen uses shorter names: `application.in`, `application.out` and `adapter.in.rest` / `adapter.out.persistence`.
- **Use-case classes.**
  - buckpal has one interface per use case (`SendMoneyUseCase`) and a service that implements it (`SendMoneyService`). The service carries a custom `@UseCase` meta-annotation that **includes `@Component`** ([UseCase.java](https://github.com/thombergs/buckpal/blob/HEAD/src/main/java/io/reflectoring/buckpal/common/UseCase.java)) and Spring's `@Transactional` ([SendMoneyService](https://github.com/thombergs/buckpal/blob/HEAD/src/main/java/io/reflectoring/buckpal/application/domain/service/SendMoneyService.java)). So buckpal's application layer *does* depend on Spring.
  - arhohuttunen keeps the application module Spring-free. Its `@UseCase` annotation is plain Java ([UseCase.java](https://github.com/arhohuttunen/hexagonal-architecture-spring-boot/blob/HEAD/coffeeshop-application/src/main/java/com/arhohuttunen/architecture/UseCase.java)). Infrastructure picks those classes up with `@ComponentScan(includeFilters = @Filter(type = ANNOTATION, value = UseCase.class))` ([DomainConfig](https://github.com/arhohuttunen/hexagonal-architecture-spring-boot/blob/HEAD/coffeeshop-infrastructure/src/main/java/com/arhohuttunen/coffeeshop/config/DomainConfig.java)). An `@Around("@within(useCase)")` aspect wraps every use-case call in a transaction ([TransactionalUseCaseAspect](https://github.com/arhohuttunen/hexagonal-architecture-spring-boot/blob/HEAD/coffeeshop-infrastructure/src/main/java/com/arhohuttunen/coffeeshop/adapter/out/persistence/config/TransactionalUseCaseAspect.java)).
  - library names application services after the activity (`PlacingOnHold`, `CheckingOutBookOnHold`) and gives each a command record.
- **Port naming.**
  - buckpal uses technical names (`LoadAccountPort`, `UpdateAccountStatePort`).
  - arhohuttunen uses domain words (`Orders`, `Payments`), and so does library (`Patrons`, `FindAvailableBook`).
  - DDDSample's `RoutingService` is a domain-service *interface* in the domain layer, implemented by an external graph-traversal adapter ([RoutingService](https://github.com/citerus/dddsample-core/blob/HEAD/src/main/java/se/citerus/dddsample/domain/service/RoutingService.java)).
- **Where ports live.**
  - buckpal, SvenWoltmann and arhohuttunen put them in the application layer or module.
  - library puts repository interfaces next to the aggregate in `model` (e.g. `lending/book/model/BookRepository.java`).
  - DDDSample puts both repository and domain-service interfaces in `domain`.
  - So both conventions are well established.
- **Domain vs persistence model.**
  - Separate JPA entities plus mappers: buckpal (`AccountJpaEntity` + `AccountMapper`), SvenWoltmann (`CartJpaEntity` + `CartMapper`), arhohuttunen (`OrderEntity`).
  - library separates them too but uses JDBC. Its README explains why it drops JPA: small aggregates don't need lazy loading or dirty checking ([README "(No) ORM"](https://github.com/ddd-by-examples/library#no-orm)).
  - Annotating the domain class directly: DDDSample (`@Entity` on `Cargo`, see [Cargo.java](https://github.com/citerus/dddsample-core/blob/HEAD/src/main/java/se/citerus/dddsample/domain/model/cargo/Cargo.java)), VamosTam and rideshare-backend.
- **Typed IDs.**
  - Records: SvenWoltmann (`public record ProductId(String value)` with validation in the compact constructor, [ProductId](https://github.com/SvenWoltmann/hexagonal-architecture-java/blob/HEAD/model/src/main/java/eu/happycoders/shop/model/product/ProductId.java)) and the Modulith example (`record OrderIdentifier(UUID id) implements Identifier`, [Order.java](https://github.com/spring-projects/spring-modulith/blob/main/spring-modulith-examples/spring-modulith-example-full/src/main/java/example/order/Order.java)).
  - Lombok `@Value` classes: buckpal and library.
- **Records vs classes.**
  - In every reference repo, value objects and IDs are records (`Money` is a record in SvenWoltmann).
  - **Entities and aggregates are classes** with identity and behaviour: `Cart`, `Product` and `CartLineItem` (SvenWoltmann), `Account` (buckpal), `Order` (arhohuttunen), `Patron` (library), `Cargo` (DDDSample), `Ride` (VamosTam). None of the reference repos makes an entity a record.
- **Transactions.**
  - In the application service: buckpal uses `@Transactional`; library uses Spring config in `infrastructure`.
  - Around the use case through an aspect in infrastructure: arhohuttunen.
  - Inside the repository adapter: SvenWoltmann's JPA adapter calls `entityManager.getTransaction().begin()/commit()` per save. That would **not** cover a read-check-write booking.
- **Locks as ports.** buckpal declares an outbound `AccountLock` port, but its only adapter is [`NoOpAccountLock`](https://github.com/thombergs/buckpal/blob/HEAD/src/main/java/io/reflectoring/buckpal/adapter/out/persistence/NoOpAccountLock.java), which does nothing. Concurrency is the part reference architectures leave as an exercise.
- **Policies as strategies.**
  - library writes policies as functional interfaces returning `Either<Rejection, Allowance>`, collected in `allCurrentPolicies()` ([PlacingOnHoldPolicy](https://github.com/ddd-by-examples/library/blob/HEAD/src/main/java/io/pillopl/library/lending/patron/model/PlacingOnHoldPolicy.java)).
  - DDDSample has a `Specification` pattern in `domain/shared`.
- **Enforcing the architecture.**
  - Plain ArchUnit: buckpal, SvenWoltmann (`bootstrap/src/test/.../archunit/DependencyRuleTest.java`), library and VamosTam.
  - Modulith: `ApplicationModules.verify()` ([ModularityTests](https://github.com/spring-projects/spring-modulith/blob/main/spring-modulith-examples/spring-modulith-example-full/src/test/java/example/ModularityTests.java)).
  - jMolecules: rules such as "aggregates refer to other aggregates only by ID" ([JMoleculesDddRules](https://github.com/xmolecules/jmolecules-integrations/blob/main/jmolecules-archunit/src/main/java/org/jmolecules/archunit/JMoleculesDddRules.java)).
  - Maven module boundaries (SvenWoltmann, arhohuttunen) are the strongest guard. They are what we use.

---

## 3. Conventions summary

| Topic | Most common in the surveyed repos | Alternatives seen |
|---|---|---|
| Module split | One module with packages (buckpal, library, Modulith) | Multi-module: model/application/adapter/bootstrap (SvenWoltmann); application/infrastructure (arhohuttunen) |
| Package names | `adapter.in.web`, `adapter.out.persistence`, `application.port.in/out`, `domain.model` | `in`/`out` without `port`; per-module `api/application/domain/web` (taximate, sivaprasadreddy) |
| Use case | Interface + service class per use case | One class with several use-case interfaces (arhohuttunen `CoffeeShop implements OrderingCoffee`) |
| Transaction boundary | Application service / use case | Aspect on `@UseCase` (keeps the domain free of Spring) |
| Persistence model | Separate entity + mapper | JPA on the domain (DDDSample, carpool repos); JDBC without ORM (library) |
| IDs | Typed ID per aggregate (record or `@Value`) | Raw `Long` (most domain repos) |
| Entities | Mutable classes with behaviour, equality by ID | — |
| Value objects | Records | Lombok `@Value` |
| Segment seat check | Integer stop/station index, legs `[from,to)` | Per-seat-per-hop rows (12306) |
| Booking concurrency (carpool) | `SELECT … FOR UPDATE` on the ride/trip row, then check, then write (VamosTam, rideshare-backend, nh-phu, RideAustin) | Conditional `UPDATE … WHERE` (TaxiAgent); Redis Lua + distributed locks (12306); none (tutorials, train-ticket) |
| Geo for scheduled rides | PostGIS `geography` + `ST_DWithin` (taximate, nh-phu, VamosTam) | H3 cells (Ride-Mate, stored badly); Mongo `$nearSphere` |
| Geo for live drivers | Redis GEO (RideAustin, TaxiAgent) | — |
| Concurrency test | Rare. VamosTam's two-thread last-seat IT is the only explicit one found | — |
| Property-based tests | **None found in any surveyed repo** | — |

---

## 4. What this means for commute-pool

### Already matching good practice

1. **Locking the trip row before the seat check** (`SELECT … FOR UPDATE`, check the stretch, insert) is exactly what VamosTam, rideshare-backend, nh-phu and RideAustin do. No surveyed carpool repo needed Redis or distributed locks; those appear only at 12306's ticket-rush scale and in ride-hailing "grab order" demos. Even TaxiAgent says the DB is the only authority. Keep it.
2. **Computing load from booking rows** (`peakLoad`) is VamosTam's `getAvailableSeatsForSegment` (max occupied over legs). Our "only check booking start points" trick is a small improvement on its loop over every leg. rideshare-backend's per-leg counters are the other valid design, at the cost of a write per leg and carefully adding seats back on cancellation.
3. **Half-open `[from, to)`** matches rideshare-backend (`stopOrder >= from && < to`), VamosTam (`leg < alightOrder`) and 12306 (adjacent-hop rows).
4. **A Spring-free domain enforced by Maven** is stronger than buckpal's package rules. It also avoids VamosTam's drift, where the ArchUnit test had to skip the "no Spring in domain" rule because the code already broke it.
5. **Typed IDs as records** (`TripId`, `BookingId`, `RiderId`) match SvenWoltmann's `ProductId` and the Modulith `OrderIdentifier`.
6. **Policy ports named in domain words** (`WalkingDistance`, `StopPolicy`, `TrafficModel`) in the domain match DDDSample's `RoutingService` and arhohuttunen's `Orders`/`Payments` style, rather than buckpal's `LoadXPort`. One-method interfaces with a constant default (`StopPolicy.ANYWHERE`, `TrafficModel.EMPTY_ROADS`) are the same idea as library's `PlacingOnHoldPolicy` lambdas.
7. **jqwik property tests** for the seat algorithm go further than any surveyed repo.

### Recommendations, most important first

1. **Make the trip the aggregate that guards capacity, and lock that aggregate.** (Sources: VamosTam `Ride.addBooking` + `findByIdForUpdate`; library's README on aggregates; jMolecules DDD rules.)
   - Today `SeatAvailability.fits(bookings, interval, seats, capacity)` is a public static helper. Nothing stops a caller from passing another trip's bookings or the wrong capacity, so the invariant "peak load ≤ trip capacity" has no owner.
   - Add a domain type, e.g. `Trip` with its bookings or a small `TripSeats(trip, bookings)`, with a `book(rider, interval, seats)` method. It returns a new `Booking` or a rejection, and checks `booking.tripId() == trip.id()`.
   - Keep `SeatAvailability` as the package-private algorithm behind it.
   - The aggregate root is then also the row we lock and the transaction boundary: one aggregate per transaction, which is what VamosTam does.
   - It stays small (≤ 6 seats, a handful of bookings per trip), so the library's "small aggregates" advice holds.
2. **Add the missing application layer and decide now where the transaction lives.** (Sources: arhohuttunen `@UseCase` + `TransactionalUseCaseAspect`; SvenWoltmann's `application` module; buckpal `@Transactional` services.)
   - We have domain ports for *policies* but no use cases (`BookSeat`, `PublishTrip`, `SearchRides`) and no repository ports (`Trips`, `Bookings`).
   - The pessimistic lock only works if "load trip FOR UPDATE → read bookings → check → insert" all runs in **one** transaction owned by the use case. RideAustin's `@Transactional findOneForUpdateWithRetry` shows how easily the lock ends up scoped to the wrong method.
   - Because the enforcer bans Spring from `domain`, pick one of:
     - (a) arhohuttunen's pattern: our own `@UseCase` annotation in the domain or application code, plus an aspect or `TransactionTemplate` wrapper in `app`;
     - (b) a third module, `application`, that may depend on `spring-tx` only.
   - Record the choice in an ADR. Option (a) keeps today's two-module split.
3. **Write the "last seat" concurrency integration test before the lock.** (Sources: VamosTam `BookingConcurrencyIT`; the vishnupriyas2006 and train-ticket anti-patterns.)
   - Testcontainers Postgres is free and local, so it fits the zero-spend rule.
   - Start with the naive version (no `FOR UPDATE`), show N threads overselling, then add the lock and show exactly `capacity` winners. Repeat the test to catch flakiness.
   - This is our workflow's "break it, then fix it with a measured reason".
4. **Keep persistence models separate, and consider JDBC (`JdbcClient` or Spring Data JDBC) over JPA.** (Sources: library "(No) ORM"; buckpal, SvenWoltmann and arhohuttunen mappers.)
   - The enforcer already forces separate models. With record entities, JPA adds friction (no-arg constructors, mutable proxies) and its benefits (lazy loading, dirty checking) are not needed for a trip with ≤ 6 bookings.
   - The `FOR UPDATE` and PostGIS/H3 queries will be hand-written SQL anyway.
5. **Store seat intervals as route-point indices (ints), not metre offsets (doubles).** (Sources: every segment system surveyed uses discrete stops: 12306 stations, rideshare-backend `stop_order`, VamosTam `stopOrder`, train-ticket station index.)
   - Our routes are already densified into numbered 50 m points.
   - Integer indices give exact boundary equality, which the half-open "drop at Silk Board, pick up at Silk Board" rule depends on. They map to Postgres `int4range`, and they rule out float drift if an offset is ever recomputed. Metres can still be derived for display or pricing.
6. **Before choosing H3 × time-slot cells, benchmark PostGIS corridor search as a candidate.** (Sources: nh-phu `TripRouteRepo` (`ST_DWithin` on the route LineString + `ST_LineLocatePoint` for direction); taximate `TripSpatialQuery`; Ride-Mate's H3 rasterising.)
   - PostGIS is free and local, and a GiST index on the route geography may be enough for Bengaluru's scale. Then H3 earns its place only if a measurement says so.
   - If we do use H3, store `(cell, slot, trip_id, point_index)` rows with a B-tree index. Do not use a JSON set of cells as Ride-Mate does.
7. **Return a reason, not just `Optional.empty()`, from `Matcher.match`.** (Source: library's `Either<Rejection, Allowance>` policies.)
   - Six early returns that all collapse into `Optional.empty()` make it impossible to tell a rider, or a test, *why* a trip was rejected (walk too long, wrong direction, no seat, ETA outside window).
   - A Java 25 sealed `MatchResult` (`Matched` | `Rejected(reason)`) costs little and helps debugging and the search UX.
8. **Add ArchUnit rules inside the domain module now, and Spring Modulith `verify()` in `app` later.** (Sources: buckpal `DependencyRuleTests`; SvenWoltmann `DependencyRuleTest`; Modulith `ModularityTests`.)
   - The enforcer stops Spring at the module edge. It does not stop `booking` depending on `matching`, or cycles between packages.
   - A short ArchUnit test can pin the direction: `geo` ← `trip` ← `booking` ← `matching`, with no cycles.
9. **Don't add Redis GEO, distributed locks or token buckets to commute-pool.** (Sources: 12306, rydr, TaxiAgent, RideAustin.)
   - They solve live-driver tracking or thousands of buyers competing for one inventory item.
   - A scheduled commute trip with ≤ 6 seats has neither problem. Those patterns belong in `flash-sale-engine`.

### Unusual or risky in our current design

- **Entities as records (`Trip`, `Booking`).** No reference repo does this. Records get equality from all their fields. Two `Booking`s with the same `BookingId` but different `status` (CONFIRMED vs NO_SHOW) are therefore *not equal*, which breaks entity semantics, for example in `Set<Booking>` or test assertions after a status change.
  - Acceptable if we treat them strictly as immutable snapshots, change state only through `withStatus(...)`, and never compare whole entities.
  - Otherwise make them final classes with `equals`/`hashCode` on the ID and keep records for value objects (`SeatInterval`, `GeoPoint`, `RoutePoint`, IDs). Worth an ADR line either way.
- **`SeatAvailability` / `Distance` as static utilities.** Fine for pure math (`Distance` is like a library function). For `SeatAvailability` it is the reason the capacity invariant has no owner (recommendation 1).
- **`Matcher` receives `Trip` and `Collection<Booking>` as separate arguments**, so it can be handed bookings that belong to a different trip. Recommendation 1 fixes this too.
- **Double-valued `SeatInterval`.** All segment systems we looked at use integer stops (recommendation 5).
- **The planned locking design is correct, with two conditions:**
  - read the bookings **after** `FOR UPDATE`, in the same transaction;
  - stay on Postgres' default READ COMMITTED, or, under REPEATABLE READ, make `FOR UPDATE` the first statement so the snapshot is taken after the lock.
- **Optional extra guard in the database (not seen in any repo, our own idea; needs an ADR):** give each booking a virtual seat number and add `EXCLUDE USING gist (trip_id WITH =, seat_no WITH =, int4range(from_idx, to_idx) WITH &&)` (needs `btree_gist`). Caveat: assigning seats online can fragment, so a booking can fail even though peak load < capacity. Example: with capacity 2, A=[0,2) has seat 1 and B=[2,4) has seat 2; C=[1,3) fits by load but no single seat is free for its whole stretch, so seats have to be reassigned. Our "peak load ≤ capacity" check under the row lock does not have this problem.
