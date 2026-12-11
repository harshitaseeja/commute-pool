# 0001. Build commute-pool in Java with Spring Boot and Maven

- **Status:** Accepted
- **Date:** 2026-12-11
- **Deciders:** Harshit, Claude

## Context

The learn-backend convention (`../CLAUDE.md`) is "Python, unless a hard blocker forces a switch",
and project 1 (flash-sale-engine) was built in Python with FastAPI.

For project 2, Harshit wants Java. Nothing technical forces the switch: everything we have
decided about the product (see [00-problem-framing.md](../00-problem-framing.md)) is
language-neutral. So this ADR records a **deliberate exception** to the convention, made for
learning and career reasons, and amends the convention instead of pretending a blocker exists.

Scale assumption: design for Tier B (all of Bengaluru, ~100k trips a day, ~1–3k live location
writes a second at peak), deploy a demo at Tier A volume on free hosting.

Harshit has very little Java experience, so the stack also has to be learnable.

## Decision drivers

- **Learning value:** a new language, runtime and concurrency model, not a repeat of project 1.
- **Job-market relevance:** most Indian backend teams run Java and Spring Boot.
- **Portfolio range:** two projects in two ecosystems.
- **Ecosystem fit for this problem:** routing, geometry, H3 and WebSockets.
- **Free-hosting footprint:** the fallback host (Render free) has 512 MB RAM.

## Options considered

### Option A: Python + FastAPI (as project 1)
- **Pros:** Harshit already knows it; fastest to build; small memory footprint; reuse of project 1 patterns.
- **Cons:** teaches nothing new at the language and runtime level; weaker portfolio range.

### Option B: Java + Spring Boot
- **Pros:** the industry default in India; huge ecosystem and documentation; first-class WebSocket
  support; virtual threads for the live-location path; fits the geo libraries below.
- **Cons:** heaviest option (a Spring Boot app typically uses ~250–400 MB); a lot of "magic"
  (auto-configuration, dependency injection, annotations) that hides how things are wired, which
  is a real cost for someone new to Java.

### Option C: Java + a lighter framework (Javalin, Helidon SE)
- **Pros:** little magic, so the wiring is visible; smaller memory footprint.
- **Cons:** far less common in Indian companies; fewer tutorials; less job-market value.

### Option D: Kotlin + Spring Boot
- **Pros:** more concise, modern language on the same platform.
- **Cons:** adds a second new thing (Kotlin) on top of the JVM and Spring; less common in Indian backend hiring than Java.

## Decision

**Java 25 (the current LTS, Temurin build) + Spring Boot, built with Maven.**

The three goals (learning, portfolio range, the Indian job market) all point to Java with
Spring Boot. The ecosystem also fits this problem better than Python does:

- **GraphHopper** is a Java routing engine with route alternatives and per-segment road
  environment (bridge, tunnel) details, which our later "can stop here" check needs.
- **JTS** is the reference geometry library (Python's shapely wraps GEOS, a C++ port of JTS).
- **h3-java** is Uber's official H3 binding.

**Build tool: Maven, not Gradle.** Both download dependencies from Maven Central, compile, test and
package. Maven's fixed, declarative `pom.xml` gives one obvious way to do each thing, and it is what
most Spring tutorials and Indian codebases use. We use the Maven wrapper (`./mvnw`), so the only
machine install is the JDK.

**Hexagonal layout enforced by the build.** A Maven multi-module project: `domain` (plain Java, no
Spring dependency) and `app` (Spring Boot, adapters). If Spring leaks into the domain, the build
fails. In project 1 the domain stayed clean by discipline; here the build guarantees it.

### Positions recorded

- **Harshit:** Java + Spring for learning, portfolio range and job relevance.
- **Claude:** agreed that Java is a sound choice here and pointed out the convention says "hard
  blocker", which this is not, so the convention itself should be amended (done in `../CLAUDE.md`).
  Claude leaned towards a lighter framework (option C) *if* the goal were mainly learning the JVM;
  since job relevance is a primary goal, Spring Boot wins. Claude first suggested Gradle, then
  switched to Maven given Harshit's Java experience.

## Why not the others

- **A (Python):** fails the learning and portfolio-range goals; nothing technical requires it.
- **C (light framework):** good for seeing the wiring, but loses the job-relevance goal.
- **D (Kotlin):** two new things at once; Java first, Kotlin is an easy step later.

## Consequences

- **Good:**
  - A new runtime and concurrency model to learn (JVM, threads and virtual threads vs asyncio).
  - Native fit with GraphHopper, JTS and h3-java.
  - Domain purity enforced by Maven modules.
- **Bad / accepted risk:**
  - **Memory on the fallback host:** Spring Boot in 512 MB is tight. Mitigations: heap tuning,
    keeping routing out of the API process (separate container), or a GraalVM native image.
    Not a concern on the Oracle VM (primary host).
  - **Slower start:** Harshit is new to Java and Spring, so M0 takes longer. Claude explains each
    Java and Spring concept the first time it appears, and new concepts go into `docs/learnings.md`.
  - **Spring magic hides wiring:** we keep the domain free of Spring and prefer explicit
    configuration (constructor injection, explicit `@Bean` methods) where it aids understanding.
- **Revisit when:**
  - the API cannot fit the free fallback host even after tuning (consider a native image or a lighter framework);
  - Spring's abstractions block understanding of a concept we are trying to learn (drop to plain Java for that piece).

## References

- [Problem framing](../00-problem-framing.md)
- [GraphHopper](https://github.com/graphhopper/graphhopper)
- [JTS Topology Suite](https://github.com/locationtech/jts)
- [h3-java](https://github.com/uber/h3-java)
- [Maven wrapper](https://maven.apache.org/tools/wrapper/)
