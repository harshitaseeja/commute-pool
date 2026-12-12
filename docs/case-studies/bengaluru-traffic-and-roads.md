# Bengaluru traffic by time of day, and how OSM tags its flyovers

Researched December 2026. The goal is a starting **time-of-day traffic factor** for
`ETA = departure + GraphHopper free-flow seconds × factor` (framing §8.2, `BandedTrafficModel`),
and a check on whether OSM tags elevated roads and underpasses well enough for stop rules (§6.4).
Where no source was found, this note says "no evidence".

## 1. TomTom Traffic Index, Bengaluru (2025 edition, published January 2026)

The 2025 edition is the latest one. A 2026 edition would come out around January 2027. The city
page ([tomtom.com/traffic-index/bengaluru-traffic](https://www.tomtom.com/traffic-index/bengaluru-traffic/))
embeds its full dataset in the HTML. The numbers below were read from that data on 13 Dec 2026,
and the headlines match press coverage
([Deccan Herald](https://www.deccanherald.com/india/karnataka/bengaluru/bengaluru-worlds-2nd-most-congested-city-commuters-lose-seven-days-a-year-on-roads-traffic-tom-tom-traffic-index-2025-3870635),
[Down To Earth](https://www.downtoearth.org.in/urbanisation/bengaluru-kolkata-among-worlds-slowest-cities-as-india-ranks-high-on-congestion-index)).
Bengaluru ranked 2nd in the world, after Mexico City.

| 2025 | City (core) | Metro area | Metro, "highways" only |
|---|---|---|---|
| Average congestion | **74.4 %** | **60.0 %** | 22.5 % |
| Average speed / free-flow speed | 16.6 / 29.1 km/h | 18.9 / 30.3 km/h | 51.1 / 62.6 km/h |
| Time per 10 km | **36 min 9 s** (2024: 34 min 10 s) | 31.7 min | 11.7 min |
| Morning rush hour (TomTom picks the worst hour) | 10:00, **94.2 %**, 41 min 6 s / 10 km | 09:00, **76.8 %**, 35.9 min | 11:00, 24.0 % |
| Evening rush hour | 18:00, **115.2 %**, 45 min 27 s / 10 km | 18:00, **96.0 %**, 40.3 min | 18:00, 35.3 % |
| Rush-hour average | 103.9 %, 13.9 km/h | 86.3 %, 15.8 km/h | 29.9 % |

Other figures: 168 hours lost a year in rush hour, and the worst day in the city was Saturday,
17 May 2025, at 101.4 %. Monthly metro congestion ranged from 55.2 % (March) to 66.6 %
(September, monsoon).

**Hourly weekday profile.** The page has a 7 × 24 "weekly driving patterns" grid. TomTom's
method page says it is a year-round average for each hour, weighted by distance driven. The data
uses timezone `Asia/Kolkata`, and its hourly timestamps are `hh:30`, so hour *h* is read here as
the hour from h:00 to h:59 IST (that reading is an inference). Mean of Monday to Friday, 2025:

| Hour (IST) | 0–4 | 5 | 6 | 7 | 8 | 9 | 10 | 11 | 12 | 13 | 14 | 15 | 16 | 17 | 18 | 19 | 20 | 21 | 22 | 23 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Metro, % | 1–9 | 14 | 24 | 47 | 67 | 77 | 75 | 71 | 68 | 62 | 63 | 72 | 79 | 87 | **96** | 83 | 65 | 50 | 34 | 21 |
| City, % | 0–9 | 17 | 29 | 49 | 67 | 88 | 94 | 94 | 92 | 88 | 88 | 93 | 96 | 107 | **115** | 97 | 74 | 57 | 39 | 20 |

Fridays run about 10 points lower in the morning and higher late in the evening. Weekends have
no morning peak. Saturday midday in the metro is about 75 %, Sunday about 55 %.

**How TomTom defines congestion** ([About page](https://www.tomtom.com/traffic-index/about/)):
congestion compares "all the travel times recorded … in a given area" with "the lowest travel
times from when traffic is in a totally free-flowing state". In TomTom's own example, a congestion
level of 40 means journey times were 40 % greater than in free flow. So:

```
congestion = (actual time − free-flow time) / free-flow time × 100
⇒ actual time = free-flow time × (1 + congestion/100)
```

**Is factor = 1 + congestion/100 valid?** Yes, against TomTom's free flow. The data shows it: for
the city as a whole, free-flow speed ÷ actual speed = 29.1/16.6 = 1.753, and 1 + 0.744 = 1.744.
At 18:00 the two give 2.159 and 2.152. Every hourly row agrees within 0.01. The small gap exists
because TomTom averages travel times weighted by distance, not speeds. One catch matters a lot:
TomTom's free flow is *observed* (the fastest real trips), not the speed limit. It is only about
30 km/h across the network. Section 3 shows GraphHopper's free flow is not the same baseline.

## 2. Other public data

| Source | What it says | Usable? |
|---|---|---|
| Bengaluru Traffic Police (ASTraM, which merges Google, MapmyIndia and TomTom feeds), rebuttal to TomTom, Feb 2026 ([NewsKarnataka](https://newskarnataka.com/karnataka/bengaluru/bengaluru-traffic-data-shows-faster-travel-than-tomtom-index/18022026/), [Deccan Herald](https://www.deccanherald.com/india/karnataka/bengaluru/slow-traffic-bengaluru-cops-counter-tomtom-traffic-index-survey-numbers-3902490)) | Peak 10 km takes **34.5 min**, against TomTom's about 38 (metro rush-hour average). Rush-hour speed is **18.2 km/h**, against TomTom's 15.8. | Yes, as a bound: TomTom may overstate peak travel time by about 10 %. |
| Ghosh, Vinay R & Bhattacharyya, *Eco-Routing Using OpenStreetMap*, 2020 ([arXiv 2011.13556](https://arxiv.org/html/2011.13556)) | An OSRM-based router with default road-class speeds, compared with the Google Maps API for weekday 9 AM trips. OSM time ÷ Google time = **0.577 in Bengaluru** (0.533 in Delhi). The authors also say the 3 AM speed is "almost twice" the 9 AM speed. | Yes. This is the only direct OSM-router vs Google comparison for Bengaluru found (see §3). |
| Akbar, Couture, Duranton & Storeygard, *Mobility and Congestion in Urban India*, AER 2023 ([AEA](https://www.aeaweb.org/doi/10.1257/aer.20181662), [Berkeley summary](https://newsroom.haas.berkeley.edu/news-release/traffic-study-identifies-indias-fastest-slowest-and-most-congested-cities/)) | 22 million Google Maps trips in 154 cities, 2016. Bangalore is named among the "most congested" cities. | The method is right, but the Bangalore-specific numbers could not be extracted (the PDF would not parse). No evidence here. |
| Kreindler, *Peak-Hour Road Congestion Pricing*, Econometrica 2024 ([NBER w30903](https://www.nber.org/papers/w30903)) | Bangalore, 2017: 140k GPS trips, delay from Google Maps. Delay rises linearly with traffic density. | No hourly numbers extracted. |
| Uber Movement | Launched for Bengaluru in Oct 2018 ([Business Standard](https://www.business-standard.com/article/news-ians/uber-rolls-out-traffic-movement-tool-for-bengaluru-118101001361_1.html)). | No archived Bengaluru numbers found. No evidence. |
| Ola Mobility Institute, via a BBMP feasibility report (Dec 2024, [OpenCity](https://data.opencity.in/dataset/6f4436f5-e3c2-4db8-a6a0-12cf0d539898/resource/305c1726-cae5-43dc-81c1-c0ae0db22c92/download/r5_final_feasibility_report_19_12_2024-compressed.pdf)) | Peak speed 10–15.5 km/h. | Secondary citation, not checked. |
| MoveInSync IT-corridor report, Q1 2019 ([PDF](https://www.moveinsync.com/wp-content/uploads/2020/03/Travel-Time-Report.pdf)) | Bangalore and Mumbai are the slowest, at ≤ 19 km/h. | Old, and corridor-specific. |
| ORR | BTP study (Oct 2025): ORR and Sarjapur Road volumes run 2–3× capacity, and no speed was given ([DH](https://www.deccanherald.com/india/karnataka/bengaluru/study-by-bengaluru-traffic-police-reveals-vehicle-movement-exceeds-road-capacity-on-orr-sarjapur-road-3774552)). The ORR Companies Association claims a 4.4 km/h peak, undated. | ORR is clearly worse than the citywide average, but there is no reliable ORR hourly speed. |

All sources agree on the rough figure: peak is about 14–18 km/h citywide, and night is about
twice as fast.

## 3. GraphHopper's free flow compared with real free flow

What GH 11 `car` does (source:
[`CarAverageSpeedParser`](https://github.com/graphhopper/graphhopper/blob/master/core/src/main/java/com/graphhopper/routing/util/parsers/CarAverageSpeedParser.java),
`car.json`):
- It uses a fixed speed per road class: motorway 100, trunk 70, primary 65, secondary 60,
  tertiary 50, residential/unclassified 30 km/h. If a `maxspeed` tag exists, it uses 0.9 × maxspeed
  instead.
- It has **no delays for signals, junctions or speed breakers**, and our `routing/graphhopper.yml`
  enables no turn costs.
- In our OSM extract, `maxspeed` covers 90 % of motorway km and 68 % of trunk km, but only 18 % of
  primary and 9 % of secondary. Most arterials therefore get the 60–65 km/h default.

**Measured on our own routes.** On the 240 distinct simulator routes (`data/routes/tier_a.jsonl`,
mean 14.3 km), GH's free flow averages **51.5 km/h** (p10 43, p90 57). A 60-route sample through
the local GH splits the distance as trunk 32 %, primary 26 %, tertiary 23 %, secondary 13 %,
residential 5 %, at 46–57 km/h on everything above residential.

TomTom's observed free flow is **30 km/h** across the metro network and 62.6 km/h on "highways".
Night speeds actually driven (02:00–03:00 metro) are 32 km/h. The two are not directly comparable,
because our routes favour arterials and TomTom's figure includes every street. Still, GH is
plausibly faster than real empty-road driving on arterials with signals.

**Known calibration for India.** The only direct evidence is the 2020 arXiv paper above. Default
OSM speeds gave 0.577 × Google's 9 AM time in Bengaluru, so Google = 1.73 × OSM. TomTom's 09:00
metro factor is 1.77, which would put k (real free flow ÷ OSM-router free flow) at about 1.0. Two
things point to k above 1 for *our* GH setup. Their OSRM profile adds signal and turn penalties,
which our GH profile does not. And our GH route speeds (51 km/h) sit well above anything TomTom
records at night. No published calibration factor for GraphHopper in India was found (no
evidence).

**Working estimate:** factor_GH = **k** × (1 + c/100), with k between 1.0 and 1.5 and a central
guess of **1.2**. k is the biggest unknown in this note, and the sampling protocol below measures
it directly.

## 4. OSM tagging of flyovers, elevated roads and underpasses

Method: `osmium` over our own extract (`data/raw/bengaluru.osm.pbf`, newest edit 2026-12-10), in a
box from 12.80–13.15 N and 77.45–77.80 E. One way was also checked live against the
[OSM API](https://api.openstreetmap.org/api/0.6/way/151675203.json).

| Structure | OSM tagging found |
|---|---|
| Electronic City elevated expressway (Hosur Rd) | `highway=motorway`, `bridge=viaduct`, `layer=2`, name "Electronic City Flyover", split into several ways (8.3 km + 4.3 + 1.9 + 1.9 km). **Tagged.** |
| Hebbal flyover | [w151675203](https://www.openstreetmap.org/way/151675203): `trunk`, `bridge=yes`, `layer=1`, `expressway=yes`, NH44. Its ramps are mostly `bridge=yes`, and one at-grade ramp end is not (correct). **Tagged.** |
| Silk Board junction | [w40696221](https://www.openstreetmap.org/way/40696221) Silk Board Flyover: `trunk`, `bridge=yes`, maxspeed 40. Ragigudda–Silk Board double-decker [w886153772](https://www.openstreetmap.org/way/886153772): `primary`, `bridge=viaduct`. Interchange loop: `layer=2`. **Tagged.** |
| ORR grade separators | Agara [w377106135](https://www.openstreetmap.org/way/377106135), Ecospace/Bellandur [w377104675](https://www.openstreetmap.org/way/377104675), Doddanekundi [w677326077](https://www.openstreetmap.org/way/677326077), Tin Factory [w172886625](https://www.openstreetmap.org/way/172886625): all `trunk`, `bridge=yes`. Nayandahalli flyover: `bridge=viaduct`, `layer=3`. **Tagged.** |
| Peenya / Tumkur Rd elevated | "Goraguntepalya Flyover": `motorway`, `bridge=yes`, 4.4 km each way. Two end ways have `layer=1` but **no** `bridge` tag ([w1161090962](https://www.openstreetmap.org/way/1161090962)). |
| Underpasses | Most use `tunnel=yes` + `layer=-1`: Marathahalli [w380704970](https://www.openstreetmap.org/way/380704970), Kundalahalli [w122424479](https://www.openstreetmap.org/way/122424479), Mekhri Circle, Nayandahalli, KR Circle, Dairy Circle and others. Approach cuttings are usually untagged. A few carry only `layer=-1` with no tunnel tag: Marathahalli [w376784366](https://www.openstreetmap.org/way/376784366), Horamavu [w627046675](https://www.openstreetmap.org/way/627046675). |

Overall counts: bridge-tagged length is 32 of 171 km of motorway, 67 of 373 km of trunk, and 28
of 742 km of primary. Values seen are `bridge=yes` (1,910 ways) and `bridge=viaduct` (35). Inconsistent
ways (a `layer` with neither bridge nor tunnel) are few: about 50 trunk and 12 primary.

GraphHopper's
[`OSMRoadEnvironmentParser`](https://github.com/graphhopper/graphhopper/blob/master/core/src/main/java/com/graphhopper/routing/util/parsers/OSMRoadEnvironmentParser.java)
maps any `bridge` other than `no` (so `viaduct` too) to `BRIDGE`, and any `tunnel` other than `no`
to `TUNNEL`. It ignores `layer`.

**Verdict:** the major structures are tagged well. A stop rule of `road_environment ∈ {BRIDGE,
TUNNEL}` or `road_class ∈ {MOTORWAY}` catches all the big ones. The `layer`-only stragglers would
slip through. Either also use `layer ≠ 0` from our own import, or keep a small 50 m no-stop
buffer at structure ends.

## What this means for us

**Recommended weekday bands (Mon–Fri, IST, chosen by departure time).** The TomTom column is the
mean of the hourly metro congestion over the band. The recommended factor is 1.2 × that,
rounded to 0.05.

| Band | TomTom metro 1 + c | City core (for comparison) | **Recommended factor vs GH** |
|---|---|---|---|
| 00:00–06:00 | 1.06 | 1.06 | **1.25** |
| 06:00–07:00 | 1.24 | 1.29 | **1.50** |
| 07:00–08:00 | 1.47 | 1.49 | **1.75** |
| 08:00–10:00 | 1.72 | 1.77 | **2.05** |
| 10:00–16:00 | 1.69 | 1.91 | **2.00** |
| 16:00–17:00 | 1.79 | 1.96 | **2.15** |
| 17:00–20:00 | 1.89 | 2.06 | **2.25** |
| 20:00–21:00 | 1.65 | 1.74 | **2.00** |
| 21:00–23:00 | 1.42 | 1.48 | **1.70** |
| 23:00–24:00 | 1.21 | 1.20 | **1.45** |

Example: 08:00–10:00 metro is (67.4 + 76.7)/2 = 72.1 %, which gives 1.72, and × 1.2 gives 2.06.
Metro is used rather than city core because our routes cross the whole metro area. Every value
stays under `TrafficModel.MAX_FACTOR = 2.5`, though city-core peak × 1.2 (2.47) comes close.

**Uncertainty, largest first:**
1. **k (GH free flow vs real free flow): 1.0–1.5.** At 18:00 this alone moves the factor from
   1.9 to 2.8.
2. **Route mix.** City core runs about 10–20 % above metro from 10:00 to 20:00. ORR, Silk Board
   and Sarjapur are worse than average, and highway-heavy trips (E-City flyover, NH44) much
   better (highways peak at only 1.35).
3. **Source disagreement.** BTP says TomTom's peak is about 10 % too slow.
4. **Season and day.** Monthly metro congestion varies about ±7 %, and individual bad days reach
   2.0+ at 09:30.
5. **Band choice by departure.** A 40-minute trip leaving at 07:45 mostly drives in the 08:00
   band.

A single factor is an average. Riders downstream see errors grow along the route (framing §8.1).

**Manual sampling protocol (about 1 hour, run once):**
1. Pick 10 home→hub pairs from `data/routes/tier_a.jsonl`, one per corridor: ORR east, Hosur
   Rd/E-City, Bellary Rd/Hebbal, Tumkur Rd, Old Madras Rd/KR Puram, Sarjapur Rd, Bannerghatta Rd,
   Mysore Rd, one crossing the CBD, and Whitefield. Note each pair's GH free-flow seconds.
2. In Google Maps, choose Directions → car → **"Depart at"**, on a normal Tuesday–Thursday at
   least a week ahead (no holiday), at **03:00, 07:30, 09:00, 13:00, 18:00 and 21:30**. That makes
   60 lookups. Make sure Google picks the same corridor as GH, dragging the route if needed.
3. Record the "typically X–Y min" range, then compute `ratio = midpoint ÷ GH time`. Keep
   `Y ÷ GH time` as well, for a conservative variant.
4. The median ratio at 03:00 is **k**. The median at each other time is the band factor to compare
   with the table. If a band is off by more than 15 %, replace its value with the measured one.
5. Record it in `docs/experiments/NNN-traffic-factor.md` with the date, the raw table and the
   medians. Re-run it each monsoon or yearly. Real trip data (predicted vs actual) replaces all of
   this later.
