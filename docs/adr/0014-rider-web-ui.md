# 0014. Rider web UI: a fixed panel beside the map, build-free ES modules, a local place list

- **Status:** Accepted
- **Date:** 2026-12-13
- **Deciders:** Harshit, Claude

## Context

The first map page (M0, grown through M4) was one 290-line HTML file: click the map twice,
search, see a list, book, watch. It worked as a test client but not as a product a visitor would
use: no place names, cramped cards, a straight line where the road should be, and live states
written as debug text. We redesigned it as a portfolio demo, **desktop first, rider side only**
(drivers are the simulator).

The design went through a canvas: three directions for the results screen (A: fixed planner
panel beside the map; B: full-bleed map with floating cards; C: departure timeline), then the
whole flow in the chosen one. Prior art is in `docs/case-studies/rider-ui-prior-art.md`.

Scale: a demo. A few visitors at a time; nothing here should cost money (no paid map, geocoding
or hosting).

## Decision drivers

- A visitor gets from "where to?" to watching a car in under a minute, with no account.
- Honest: every number on screen comes from the API; nothing invented (no fake ride distances or
  arrival times when the rest of the way isn't walkable).
- Zero spend and no new services: free OSM tiles, no geocoding API, static hosting stays trivial.
- Accessible by keyboard and screen reader as drawn.
- Small enough to read: the page is part of the portfolio too.

## Options considered

### Layout

- **A: fixed left panel + map, with B's itinerary inside the selected card (chosen).** The
  desktop norm: Google Maps directions and BlaBlaCar keep a list beside the map; Uber web uses
  columns. None of them floats cards over a full-bleed map on desktop (case study).
- **B: full-bleed map, floating cards:** looks best in a screenshot, but cards cover the map
  and get cramped below ~1280 px.
- **C: departure timeline:** the best way to compare times, but unfamiliar on a first visit and
  squeezes the map. Kept as an idea for a later "compare" view.

### Stack

- **Plain HTML/CSS + native ES modules, no build step (chosen).**
- **React + TypeScript + Vite:** components and types, more frontend portfolio value; adds Node
  tooling, a build, and a deploy step for five screens of mostly static markup.

### Finding places

- **A place list shipped with the page, searched in the browser (chosen):** 2,090 names (areas,
  neighbourhoods, metro and rail stations, tech parks, malls, campuses, offices) from the same
  OSM extract the router uses (`deploy/places/build.sh`), ~30 KB gzipped.
- **Nominatim:** its usage policy forbids autocomplete (search as you type).
- **Public Photon:** meant for occasional use; a demo's typing would lean on someone else's
  server.
- **Map clicks only (the old page):** no names anywhere, so results and trips can't say where.

### The map

Chosen by Harshit from four basemaps drawn side by side on the same real ride:
- **OpenFreeMap's Positron, retinted to the page's palette, drawn with MapLibre GL (chosen).**
  Vector tiles with no key, no registration and no view limits. A quiet basemap (warm ground,
  soft parks and water, amber expressways, muted labels) so the ride, the destination and the car
  read first. Retinted at load with `setPaintProperty`, so there's no style file of our own to host.
- **OSM's standard raster tiles (the first build):** busy and saturated, drawn for mappers; the
  blue route competed with yellow and pink roads. OSM's tile policy also only allows light use.
- **OpenFreeMap Liberty:** familiar, Google-like colours, but yellow roads and bright water
  compete with the ride.
- **CARTO Positron/Voyager raster:** good-looking, but now needs an API key (an account), against
  zero-spend-without-sign-ups.

## Decision

Direction A with B's itinerary, built as native ES modules: pure logic (`format`, `offers`,
`places`, `live-view`, `store`, `polyline`) with no DOM, unit-tested with Node's own test runner
(`node --test app/src/test/js/`, in CI); a MapLibre wrapper (`map.js`); small view functions per
panel (`views/`); and one controller (`main.js`) holding the state and redrawing the panel from
it. Text always enters the DOM as text nodes (`dom.js`), the map's stop labels and the car chip
included, so place names and server messages can't inject markup. Places come from the local
list or a pin on the map; "Set on the map instead" is always the last suggestion.

An independent review after the first build found the controller doing too much; it was split
so each failure it found has one owner:
- `show(view)` is the only way to change view: it keeps the hash in step and cleans up what the old
  view left (a search in flight is aborted, a live stream closed, the map redrawn for the new view).
- `LiveSession` keeps a trip's stream open through hiccups. EventSource gives up for good on any
  non-200, a 502 during a redeploy included; the session asks the server what the status really
  is and only treats 404/403 as "gone" (the booking is forgotten only then), else reopens with a
  doubling wait up to 30 s.
- Results keep the query they answered (`state.query`), so the summary, the "no rides" hints and
  the booking's seat count can't drift from what was searched.
- A booking id is kept per trip until an answer arrives, so a retry after a lost response gets the
  same booking and its PIN instead of "Already booked".
- Generic OSM names ("5th Block", "Sector 2") are labelled with their nearest area, and same-named
  places over 1 km apart are both kept, labelled.
- A Content-Security-Policy pins scripts to the page and unpkg; input borders meet 3:1 contrast.

Supporting server changes, each small: offers carry the road between pickup and drop (ADR-0011
amendment); `GET /features` says whether replays exist, so the page never shows a button that
404s; static files are sent `Cache-Control: no-cache` so a deploy is never hidden behind a stale
page; responses over 2 KB are gzipped (event streams excluded); CORS exposes `Retry-After`.

## Why not the others

- B: the map is the product's evidence, and floating cards hide it.
- C: novel at the cost of the first visit; revisit as an optional view.
- React/Vite: a build and toolchain for a page this size buys less than it costs; the module
  split gives the same separation.
- Nominatim/Photon: policy (autocomplete) and courtesy (shared public server).

## Consequences

- **Good:** the whole rider flow works end to end, including replay, car hidden in the privacy
  zone, on board and dropped, and the busy, no-rides and seat-taken states. The logic that decides
  what to show is tested without a browser.
- **Bad / accepted risk:**
  - The place list misses unnamed streets and new buildings; a pin on the map covers them, but
    a pin has no name, only coordinates.
  - The first search in a fresh area on a cold server can hit the 2 s search budget (routes not
    cached yet). The page retries after Retry-After, which hides it, but the first answer takes
    a few seconds.
  - MapLibre and fonts load from public CDNs (unpkg with SRI, Google Fonts); the page has no
    offline mode. MapLibre is ~270 KB gzipped (Leaflet was ~45 KB) and needs WebGL.
  - The basemap is OpenFreeMap's public instance, offered as-is and free of charge by one
    maintainer: if it goes, we self-host its tiles (it's open source) or move to a keyed provider.
    Its styles log a few "found null" warnings in the console; they're the style's, and harmless.
  - No accounts: bookings live in this browser's localStorage for a day after the drop.
- **Revisit when:** OpenFreeMap changes its terms or uptime (self-host the tiles), there's a driver UI (the same modules, a second set of views), or the page
  grows past a handful of views and state, when a framework starts paying for itself.

## References

- `docs/case-studies/rider-ui-prior-art.md` (Google Maps, Uber web, BlaBlaCar; Nominatim and
  Photon usage policies)
- Design canvas: "commute-pool rider UI" (directions A, B, C and the full flow in A)
- WAI-ARIA Authoring Practices, combobox pattern: https://www.w3.org/WAI/ARIA/apg/patterns/combobox/
- Google Maps URLs (key-free directions links): https://developers.google.com/maps/documentation/urls/get-started
- Encoded polyline format: https://developers.google.com/maps/documentation/utilities/polylinealgorithm
