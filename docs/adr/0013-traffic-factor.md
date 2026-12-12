# 0013. Traffic factor: weekday time bands from TomTom, corrected for GraphHopper's free flow

- **Status:** Accepted (provisional until the manual Google Maps check is done)
- **Date:** 2026-12-13
- **Deciders:** Harshit, Claude (decided by Claude during the overnight run; see
  `docs/decisions-for-review.md`)

## Context

ETAs are departure + free-flow seconds × a traffic factor (framing §8.2). Until M3 the factor was
1: empty roads, so every ETA was early, increasingly so along the route (framing §8.1, error
source 2). The framing doc asked for a measured factor: TomTom's index for a starting value,
checked against a manual sample of Google Maps "depart at" times.

What we found (case study bengaluru-traffic-and-roads):
- **TomTom's 2025 hourly congestion for the Bengaluru metro area** (c, as % extra time over
  TomTom's own observed free flow) runs from ~1–9% at night to 77% at 09:00 and 96% at 18:00.
- **TomTom's free flow is observed:** about 30 km/h across the network. GraphHopper's is
  road-class speed limits with no signals or turn costs: **51.5 km/h on our routes**. So
  1 + c/100 understates our factor by an unknown k.
- **The only direct Bengaluru comparison** (an OSRM router vs Google at 9 AM, 2020) suggests
  k ≈ 1.0; GraphHopper being faster than that router suggests more. Our estimate is k ≈ 1.2, with
  a plausible range of 1.0–1.5.

## Decision drivers

- An ETA a rider can plan a walk around: being early is the worse error, since the car waits
  then, not the rider.
- Numbers that come from data, and say how uncertain they are.
- Changeable without a build, when the manual check is done.

## Options considered

- **Bands of `k × (1 + c/100)`, from TomTom's hourly metro congestion, k = 1.2 (chosen).**
- **One factor all day:** the factor varies by 2× between 03:00 and 18:00.
- **Learned from our own trips** (actual vs predicted times): the right end state, but we have
  no real trips.
- **A traffic API** (Google, TomTom): costs money (zero spend), and is out of scope (framing §12).

## Decision

Ten weekday bands in `application.yaml` (`commute-pool.traffic.bands`), local time (IST):

| 00–06 | 06–07 | 07–08 | 08–10 | 10–16 | 16–17 | 17–20 | 20–21 | 21–23 | 23–24 |
|---|---|---|---|---|---|---|---|---|---|
| 1.25 | 1.50 | 1.75 | 2.05 | 2.00 | 2.15 | 2.25 | 2.00 | 1.70 | 1.45 |

- Applied by departure time, to the whole trip.
- Applied every day of the week: we have no weekend data, and the demo is weekdays.
- All stay below `TrafficModel.MAX_FACTOR` (2.5), which the search filter assumes.
- `commute-pool.traffic.model=empty-roads` switches it off.

## Why not the others

- One factor: wrong by up to 2× depending on the hour.
- Learned factor: no data yet.
- Traffic API: costs money.

## Consequences

- **Good:** a 9 am pickup 10 km along the route (12 min of GraphHopper free flow) is shown 24 min after the start instead of
  12. Whether that matches real arrivals is untested: we have no real trips.
- **Bad / accepted risk:**
  - k is a judgement: k = 1.0 or 1.5 moves the 18:00 factor from 1.9 to 2.8, past the cap.
  - The core city runs 10–20% above the metro average, and ORR and Silk Board are worse still.
    One factor per band is citywide.
  - Bengaluru Traffic Police say TomTom overstates peak time by ~10%.
  - **The manual check hasn't been done.** The protocol is in the case study's last section:
    10 routes × 6 times, 60 lookups. It's Harshit's to run (it needs a person at Google Maps).
- **Revisit when:**
  - The manual check is done (replace any band off by more than 15%).
  - Real trips exist: learn k per band and per corridor from actual vs predicted.

## References

- [`case-studies/bengaluru-traffic-and-roads.md`](../case-studies/bengaluru-traffic-and-roads.md)
- TomTom Traffic Index 2025, Bengaluru
