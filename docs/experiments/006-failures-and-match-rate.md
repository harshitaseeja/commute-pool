# 006 · What breaks, how it degrades, and how often a rider finds a ride

- **Date:** 2026-12-13
- **What:** M5's validation.
  1. The match rate: the share of searches that find at least one bookable offer (framing §14:
     "a fast search that finds nothing is not a working product"), and why the rest don't.
  2. Failure injection: break each dependency during load and record, second by second, what
     riders and drivers get.
- **Tools:**
  - [`006-results/searches.py`](006-results/searches.py) runs 500 seeded searches.
  - [`loadtest/failure/timeline.py`](../../loadtest/failure/timeline.py) runs search and live
    load with a per-second record.
  - [`loadtest/failure/phases.py`](../../loadtest/failure/phases.py) splits a run into
    before / during / after.
  - The failure itself is a shell command run at a set second: `kill -STOP` on GraphHopper,
    `docker compose pause`, or `docker update --cpus`. Raw timelines are in `006-results/`.
  - Outcomes are bucketed by the second a request *finished*.
  - In the runs with live trips (§3, §4), the shell's clock started before the tool's, which
    first spent a few seconds setting up trips. So the outages appear at second 38 (§3) and 37
    (§4) of the timeline, not 40, and the tables use those windows. The code review found this;
    `timeline.py` now runs the failure command itself (`--fail-at`) so the clocks agree.

## 1. Match rate (Tier A, the demo's density)

Tier A: 3,632 trips on 2026-12-14, 500 rider searches from the same scenario. M3's full
configuration: footpath walks, traffic bands, default settings (walk ≤ 1 km, pickup 15 min early
to 30 min late, match ≥ 50%, 1 seat).

| Rider's settings | Found a ride | Median offers | Top offer's walk (median) |
|---|---|---|---|
| **Defaults** | **93.0%** | 9 | 318 m |
| Walk ≤ 500 m | 74.4% | 2 | 209 m |
| Walk ≤ 2 km | 98.4% | 20 | 384 m |
| Window −5 / +10 min | 81.6% | 3 | 442 m |
| Match ≥ 70% | 90.4% | 6 | 319 m |
| 2 seats | 92.2% | 7 | 358 m |

**Why trips don't match** (shares of all rejections, defaults):
- **60%** not passing at a time that works;
- **30%** going the other way;
- **6%** not getting close enough to the destination;
- **3%** no route within walking distance;
- **1%** too much of the progress on foot.

With 2 seats, 21% of rejections are "full where they pass you".

**What it means:**
- Timing is the main reason a nearby car doesn't work, not distance. A rider who widens the walk
  from 1 to 2 km goes from 93% to 98%; one who narrows the window to −5/+10 drops to 82%.
- Tier B (90k trips) finds an offer for essentially every search (experiment 005).
- **These are optimistic.** Simulated riders come from the same ten home areas and go to the same
  ten hubs as the drivers. Real riders are spread more widely, and the demo would show it.

## 2. GraphHopper frozen (walks fall back to the straight line)

Searches at 20/s (Tier A); GraphHopper `kill -STOP` for 40 s (it accepts connections but never
answers: the nastiest case).

| | Answered | Shed (503) | p50 | p95 | max |
|---|---|---|---|---|---|
| Before | 593 | 0 | 16 ms | 41 ms | 132 ms |
| **During, first version** | 787 | 20 | 10 ms | **1,010 ms** | 1,026 ms |
| **During, half-open probe** | 802 | 5 | 11 ms | **29 ms** | 1,024 ms |
| After | 800 | 0 | 15 ms | 36 ms | 71 ms |

Search kept working throughout: walks became straight line × 1.3. In the first version, every
time the 10 s cool-off ended, all searches arriving in the next second asked GraphHopper and each
waited out the 1 s timeout. That gave the p95 of 1 s and 20 shed searches. **Fix:** a half-open
state. After the cool-off, one request probes and everyone else keeps the fallback until it
answers. During the outage, p95 went from 1,010 ms to 29 ms.

## 3. Postgres paused (searches and live trips together)

Searches at 20/s plus 100 live trips (in-memory live state); `docker compose pause postgres` for
30 s (timeline seconds 38–68).

| | Position reports | Rider updates | Searches |
|---|---|---|---|
| Before | 1,894 OK, p95 2 ms | 549, p95 2 ms | 757 OK |
| **During** | **1,494 OK, p95 3 ms** | **1,235, p95 3 ms** | 589 shed (503); see below |
| After | 2,592 OK | 2,196, p95 2 ms | 1,043 OK, 11 shed; OK again from the first second |

- **The live path doesn't need the database,** by design (ADR-0010). Cars kept reporting and
  riders kept seeing them for the whole outage.
- **New rider streams did fail:** 18 got 503, because opening one reads the booking.
- **Searches were all refused, but not all quickly:**
  - 406 (69%) were shed in under 100 ms: the concurrency limit, with every slot held.
  - 163 (28%) waited out the connection pool's 2 s timeout first.
  - 19 waited ~5 s; one hung until the client's 10 s timeout.
- **Recovery:** the first second after the unpause already answered 23 searches.
- **Gap found:** a query already running when Postgres froze waits on its socket. Postgres can't
  enforce `statement_timeout` while paused, and the driver had no socket timeout. Those requests
  hold a connection and a search slot until Postgres returns. **Fix:** `socketTimeout=10` on the
  API's connections, above the 5 s statement timeout. Flyway gets its own connection without it,
  so long migrations still run. Not re-measured.

## 4. Redis paused (two API servers, live state shared through Redis)

100 live trips: drivers report to server A, riders watch on server B. `docker compose pause redis`
for 30 s (timeline seconds 37–67).

| | Reports during | Rider updates after Redis is back |
|---|---|---|
| **First version** | **400 timed out at the client (5 s)**, 32 OK | **a burst of stale positions: p95 21.5 s old, max 30 s** |
| **500 ms Redis timeout** | **1,199 × 503 in ~0.5 s** (p95 514 ms) | fresh: p95 10 ms |

Before the outage, both versions: reports p95 8–11 ms, updates p95 9–12 ms.

- **First version:** the Redis client's default command timeout is 60 s. Every report hung, the
  phone gave up, and when Redis came back the stuck requests all completed at once. Riders got a
  burst of positions up to 30 s old: worse than nothing, because it shows the car where it was.
- **Fix:** `spring.data.redis.timeout=500ms`. A report now fails in half a second with a 503, and
  the phone's next report, ~10 s later, carries a fresh position.
- Rider streams on server B stayed open through the outage; there's nothing to send without
  positions.
- **Gap:** a stream opened while Redis was down got a 500 instead of a 503 (subscribing failed
  with an exception we don't map). It's also unchecked whether that subscription recovers once
  Redis is back, or stays silent. Noted, not fixed.

## 5. Postgres starved of CPU (load shedding)

Searches at 40/s, Tier B, warm; Postgres limited to half a core (`docker update --cpus 0.5`) for 40 s.

| | Answered | Shed | Answered p50 / p95 |
|---|---|---|---|
| Before | 1,167 | 13 (the throttle took hold at second 29) | 24 / 107 ms |
| **During** | **870 (54%)** | **745 (46%)** | 181 / 1,435 ms |
| After | 1,602 | 0 | 27 / 147 ms |

This is what ADR-0007's shedding is for. With the database at a sixth of its capacity, search
answered about half the riders inside the 2 s budget and told the rest to retry, at once. No
queue built up, so it recovered the moment the CPU came back, with no backlog to drain.

## 6. What we didn't break

- **An API server killed mid-trip:** riders on it would reconnect, through a load balancer, to the
  other server, which needs a load balancer on the laptop. The reconnect logic (`EventSource`,
  and the stream resuming from current state) is the same path as the Redis test's reconnects.
- **Network partitions between servers, and slow clients at scale.**
- **Disk full.**
