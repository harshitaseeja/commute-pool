# Rider UI: how ride and carpool products design rider-facing screens

Researched 2026-12-13 to inform a desktop-first redesign of the demo rider page (plain HTML/CSS/JS,
Leaflet, OSM tiles, no build step, zero spend). The page has since moved to MapLibre GL on
OpenFreeMap tiles (ADR-0014); the Leaflet notes below are kept as researched. Conventions:

- **[observed]** means we loaded the live page in a 1440×900 browser on 2026-12-13 and looked at it.
  Logged out, so anything behind login (Uber prices, booking, live trips) was not seen.
- **[extract]** means only a search-engine extract or third-party summary was seen, not the page.
- "Our reasoning" marks our own inference, not a source.

---

## 1. Page layout: side panel, floating card, or list first

| Product | Layout | Source |
|---|---|---|
| Google Maps directions (web) | Fixed left panel (~400 px at 1440 wide) with the from/to inputs, mode tabs that each show a duration, a "Leave now" time picker, then a scrolling list of options. The map fills the rest. A "Collapse side panel" handle sits on the panel edge. | [observed] `google.com/maps/dir/Indiranagar…/Whitefield…` (transit mode) |
| Uber web (m.uber.com/go) | Home: a small "Get a ride" card on the left (pickup, dropoff, "Pickup now", "For me", Search). The map is an inset rounded panel, not full-bleed. After Search the page becomes **three columns**: form, "Choose a ride" list, then the map squeezed into a narrow right column. Ride options are behind a "Log in to see ride options" modal. | [observed] `m.uber.com/go/home` → `/go/product-selection` |
| Uber web (rationale) | The 2019 rebuild was "desktop first", after "about 30%" of m.uber.com users were found to book mainly from desktop. The map shows routes and pickup points, and riders can switch it off to save bandwidth. | [Uber blog, 2019-07-25](https://www.uber.com/blog/web-booking-flow/) |
| BlaBlaCar search (web) | **List first.** Search bar across the top. Left sidebar has a small map thumbnail with a "Show on map" button, then Sort and Filters. The results list is in the centre. "Show on map" switches to a narrow list on the left and a large map with one pin per ride. | [observed] `blablacar.co.uk/search?...`, `blablacar.fr/search?...` |
| BlaBlaCar trip page | No map by default. Itinerary card and driver card on the left, sticky summary on the right with seats, price and the "Réserver" (Book) CTA. Each stop has a small map icon. | [observed] `blablacar.fr/trip?...` |
| Citymapper | citymapper.com has no web journey planner. It only promotes the apps. | [observed via fetch] [citymapper.com](https://citymapper.com/) |
| Quick Ride, sRide, Ola, Rapido | We found no desktop web rider flow to inspect. sRide has a booking site (search by start, destination and date). We did not explore it. | [book.sride.co](https://book.sride.co) [extract] |

Takeaway: none of the three desktop products we inspected puts floating cards over a full-bleed map.
All three use a **solid side panel and map** split. Uber adds a third column once results exist.
BlaBlaCar keeps the list as the main view and treats the map as an alternative view.

## 2. Entering start and destination

- **Uber [observed]:** focusing "Pickup location" opens a dropdown before you type. The first row is
  **"Set location on map"**, then nearby places (bold name and a grey address line), then
  "Search in a different city". Typing "Indiranagar" gives about 5 suggestions, then "Set location on
  map", "Search in a different city" and "See more results for…". Choosing the pickup **moves focus to
  dropoff** and centres the map on a "From Indiranagar ›" label. Once both are set, the route is drawn.
- **Google Maps [observed]:** two stacked inputs with an origin dot and a destination pin, a swap (⇅)
  button, and "Leave now ▾" for the departure time.
- **BlaBlaCar [observed]:** one horizontal bar with From ⇄ To, Departure date, Passengers and Search.
- **Uber, new users:** "Where would you like to be picked up?" with suggested popular pickup points, so
  riders depend less on the map ([Uber blog, 2019](https://www.uber.com/blog/web-booking-flow/)).

### Free geocoding: constraints

| Service | Rules that matter to us | Source |
|---|---|---|
| Nominatim public server | At most 1 request/s. Send an identifying User-Agent or Referer. Cache results. **Autocomplete is forbidden** ("must not build client-side autocomplete"). Show attribution (ODbL). Bulk geocoding is discouraged. | [OSMF Nominatim policy](https://operations.osmfoundation.org/policies/nominatim/) |
| Photon demo server (photon.komoot.io) | Built for search-as-you-type. The README says the demo server is fine for "very occasional searches", otherwise "set up your own instance". No availability guarantee. No published rate limit (the R client defaults to 1 request/s). | [photon README](https://raw.githubusercontent.com/komoot/photon/master/README.md), [photon R pkg](https://rdrr.io/cran/photon/man/photon-package.html) [extract] |
| Photon API | `/api?q=&lat=&lon=` for location bias (with `zoom`, `location_bias_scale`), plus `bbox=minLon,minLat,maxLon,maxLat`, `limit`, `lang`, `layer`. `/reverse?lat=&lon=` | [photon api-v1 docs](https://raw.githubusercontent.com/komoot/photon/master/docs/api-v1.md) |
| OSM tiles (tile.openstreetmap.org) | Visible attribution. Valid Referer. No prefetching or "save offline". Heavy use can be blocked without notice. | [OSMF tile policy](https://operations.osmfoundation.org/policies/tiles/) |

Our reasoning: for a demo, the safest zero-spend design is **(a)** a fixed list of named Bengaluru places
(Koramangala, Whitefield, ORR tech parks and so on) filtered on the client as you type, which needs no
API, **(b)** "Set on map" clicking as a fallback, as Uber does, and **(c)** optionally one Photon request
when the user presses Enter, debounced, with a Bengaluru `bbox` and the results cached. Do not call
Nominatim on every keystroke: its policy forbids that.

## 3. Result cards and comparing options

**Google Maps transit card [observed]:** line 1 shows the time range in bold ("8:12 AM—9:11 AM") with the
duration right-aligned ("59 min"). Line 2 is a row of **leg chips** in order: walk icon › metro
"Purple Line" › walk › bus numbers. Clicking a card **expands it in place** (left accent bar). It adds
"8:33 AM from Indiranagar", fare, "🚶 10 min" total walk, "every 30 min" frequency and a "Details" link.
Google's March 2025 redesign makes **duration** the largest element and adds "Arrive hh:mm". Distance
stays on the last line ([9to5Google, 2025-03-31](https://9to5google.com/2025/03/31/google-maps-directions-redesign/)).

**BlaBlaCar ride card [observed]:**
- A horizontal mini-timeline: `03:00 ○──4h30──○ 07:30`, with the pickup and drop place names under the
  two ends. The pickup place often differs from the searched city (for example "Nogent-sur-Marne" for a
  Paris search). That is how a card says "near you, but not exactly where you asked".
- Driver avatar, rating, "Super Driver" badge, amenity icons. Price is the largest text, top right.
- Urgency and fit tags: "Bientôt complet" (almost full) in red, a "Fastest" label on one bus result.
- **Sort options include "Close to departure point" and "Close to arrival point"**, each with a green
  walking-person icon. These are the closest prior art to our walk-metres and km-left numbers.
- Filters are time buckets with **counts** ("06:00–12:00 · 49"). Mode tabs show counts
  ("Carpool · 66 / Bus · 57"). Matching filters show 0 and are greyed out when empty.
- "Load more results" pagination, and a "66 rides available" header.

**Quick Ride:** has a "route match %" concept ([AIM case study](https://analyticsindiamag.com/ai-startups/case-study-how-this-data-powered-ride-sharing-startup-is-revolutionising-bengaluru-traffic) [extract]). In 2018 users could tune a "Route Match %" threshold to see more rides ([Team-BHP thread](https://www.team-bhp.com/forum/street-experiences/171903-ridesharing-carpooling-thread-uberpool-ola-share-blablacar-etc-3.html) [extract], may be outdated). Its guide defines the pickup point ("where you will meet the ride giver") and the drop point ("where the ride giver and you have the same route"). It says some rides need walking "a short distance" ([Quick Ride guide, 2022](https://blog.quickride.in/quick-ride-carpool-app-guide/)). We could not verify how the % is shown on a card.

**Vertical vs horizontal timelines:** a student team at CUAppDev compared layouts for a bus app's route
options screen and found a vertical timeline "scannable" and scaling well for transfers
([Medium](https://medium.com/cuappdev-design/designing-the-upcoming-tcat-bus-app-route-options-screen-be96b8d9110b) [extract], page returned 403).

## 4. Drawing the selected route and keeping map and list in sync

- **Google Maps, options view [observed]:** all options are drawn together. The **selected route** is drawn
  in its line colour (dark purple for the metro), and the alternatives are lighter blue. Each route has a
  duration **chip on the map**: the selected chip is filled blue with white text ("55 min · every 30
  min"), the others are white. Clicking a list card swaps which route and chip are highlighted.
- **Google Maps, details view [observed]:** a vertical itinerary. Clock times sit in a left gutter and
  stops are hollow circles. **Walk legs are a dotted blue connector** ("Walk · About 6 min, 250 m") and
  ride legs are a solid line in the line's colour, labelled "28 min (12 stops)". We did not confirm
  dotted walking lines *on the map* at the zoom we used. A third-party article says walking routes
  draw as a dotted blue line ([MSPoweruser](https://mspoweruser.com/google-maps-blue-line) [extract]).
- **Uber web [observed]:** one solid black route line, a **circle marker at pickup and a square at
  dropoff**, and white label chips "From Indiranagar ›" and "To Whitefield ›" pinned to the ends.
  The map is otherwise monochrome, so the route stands out.
- **BlaBlaCar map view [observed]:** one pin per ride at the pickup, showing the driver avatar and price.
  Nearby rides cluster into "2 trajets" pills. **Hovering a list card turns its pin dark (selected
  style)** and the card gets a blue outline. Clicking a card opens a popover on its pin with "Voir le
  trajet" (see the trip) and "Voir le point d'arrivée" (see the drop-off point).
- **BlaBlaCar trip page [observed]:** the itinerary shows the rider's own segment (pickup → drop) in
  strong ink, and the driver's **continuation beyond the rider's drop is greyed out** ("Val-Cenis").
- **Leaflet:** `L.polyline(..., {dashArray: '1,8', lineCap: 'round'})` is the usual way to draw a
  dotted walk leg. dashArray is a built-in Path option, and the PolylineDecorator plugin's own docs say
  to prefer it for plain dashes ([plugin README](https://www.github.com/bbecquet/Leaflet.PolylineDecorator) [extract];
  [example gist](https://gist.github.com/d3noob/7688787) [extract]). `fitBounds` accepts
  `paddingTopLeft` and `paddingBottomRight`, so a route can be framed clear of an overlapping panel
  ([Leaflet reference](https://leafletjs.com/reference.html)).

## 5. Live trip tracking

- **Uber's iOS Live Activity (2024)** ranked what a glancing rider needs:
  - **P0** time to pickup (or to destination once on the trip).
  - **P1** licence plate and car picture, and driver name and photo.
  - **P2** overall trip progress.

  Lessons from it:
  - Copying the full app screen would have been a mistake.
  - The progress bar is non-linear: "the last 20% of the progress bar represents the last 2 min".
  - The drop-off time took several iterations so it "wasn't going to be mistaken with the system clock".
  - Results: driver cancellations at pickup −2.26%, rider cancellations at pickup −2.13%.

  Source: [Uber blog, 2024-07-25](https://www.uber.com/gb/en/blog/live-activity-on-ios/).
- **Trip phases** that Uber names in that post: "waiting-for-pickup" and "on-trip". Press coverage adds
  states such as the driver already waiting and ride completed ([Yahoo Autos](https://autos.yahoo.com/uber-ride-tracker-iphone-lock-screen-060908235.html) [extract]).
  Grab shows live ETA, status, vehicle type and plate ([Grab](https://grab.com/sg/inside-grab/stories/live-activities-grab-lock-screen-ios-apple) [extract]).
  We found no official step-by-step "stepper" spec from any company.
- **PIN to start the ride:**
  - Ola shows a 4-digit OTP on the **"Track Ride"** screen. The rider shares it after boarding, and it
    "helps ensure that your trips are billed right" ([Ola blog, 2017-01-09](https://blog.olacabs.com/start-your-ola-rides-easily-with-an-otp/)).
  - Uber gives a "unique 4-digit PIN" per request, which the rider tells the driver. The rider gets an
    "in-app confirmation once your driver has successfully entered your PIN" ([Uber, 2020-02-25](https://www.uber.com/en-AU/blog/verify-your-ride)).
  - Uber's rider can tap the PIN to show a **magnified** version, and drivers get 5 attempts
    ([Uber PIN for drivers](https://www.uber.com/blog/pin-verification-drivers/) [extract]).
- **Smooth marker movement:** Gojek's "tips for building smooth live tracking" post (already cited in
  `live-location-practices.md`) could not be re-fetched today, so we make no new claims from it.
- **Driver privacy zone:** we found no public write-up of a rider UI that hides the car near the
  driver's home. Our reasoning: show a status line ("Driver has started · ~N min away") with no
  marker. This is like Uber's P0 time-first ordering, where the map is secondary.

## 6. Empty and error states

- **BlaBlaCar [observed]:** the Carpool tab with 0 results shows an illustration and the headline **"No
  carpools yet, but you can still get there"**. Below it are the counts "0 carpools · 112 buses" and two
  actions: **"Get an alert"** and **"View buses"**. The sidebar filters stay visible, greyed out with 0 counts.
- **NN/g guidelines for no-results pages:**
  - Say clearly that nothing matched, in a large message, not small text.
  - Give a next step: restate the query, keep it editable, suggest changes such as fewer constraints.
  - Don't mock the user.

  Source: [Whitenton, NN/g, 2014-01-05](https://www.nngroup.com/articles/search-no-results-serp/).

Our reasoning: our backend knows *why* there were no matches (no driver within the walk radius, none in
the time window, seats full), so say which constraint failed and offer one-click relaxations such as
"Try 800 m walk" or "Try ±30 min". That goes further than BlaBlaCar's alternatives.

## 7. Accessibility (Leaflet)

From the [Leaflet accessibility guide](https://leafletjs.com/examples/accessibility/):
- The map and markers are keyboard operable by default (Tab, arrows, +/−, Enter or Space opens a
  popup, Esc closes it). Leave that on.
- Give every marker a distinct `alt` or `title`. A `DivIcon` needs its own label in its HTML.
- Nothing on the map tells users the keyboard keys exist, so list them near the map.
- Mark decorative maps `inert`.
- Test with keyboard only and with a screen reader.

Our reasoning: the offer list is the accessible version of the map. Every fact on the map (pickup
time, walk metres, drop point) must also be text in the panel. Status changes during tracking should
also go to an `aria-live="polite"` region (general WAI-ARIA practice, not from the sources above).

## 8. What we could not verify

- Ola and Rapido have no desktop rider web flow that we found. We saw no Quick Ride or sRide screens.
- The Uber web ride list, prices, booking and live-trip screens are behind login.
- We did not confirm Citymapper's result bars ("timeline bars"), because it has no web planner and we
  have no first-hand view of the app.
- We did not confirm Google walk legs drawn as dots *on the map*. Dotted walk legs *in the itinerary
  panel* were confirmed.

## 9. Implications for commute-pool (our reasoning, to discuss)

1. **Layout:** a fixed ~400 px left panel with a full-height map, as Google does. The panel steps
   through form → offers → offer detail → booking → tracking. One panel, with a back arrow, instead of
   Uber's third column.
2. **Offer card:**
   - Line 1: the pickup → drop time range, with the total door-to-door time on the right.
   - Line 2: leg chips "🚶 6 min (420 m) › 🚗 38 min › 1.2 km left".
   - Tags: "Best match", "Least walking", "1 seat left".
   - Sort tabs: earliest, least walking, closest drop, which mirrors BlaBlaCar's "close to
     departure/arrival point".
3. **Map–list sync:** hovering a card highlights its pickup pin and route. Clicking selects and
   expands it in place. Each pin carries a small chip with the pickup time (BlaBlaCar and Google chips).
4. **Route drawing:**
   - Walk legs: dotted line (`dashArray`).
   - In-car leg: solid, thick, cased.
   - Remaining distance after the drop: thin grey dashed, matching BlaBlaCar's greyed continuation.
   - Markers: circle for start, square for destination (Uber). `fitBounds` padding keeps the route
     clear of the panel.
5. **Tracking panel:**
   - Lead with the ETA, as Uber's P0.
   - A 4-digit PIN that is large and tappable to magnify.
   - A vertical stepper: Booked → Driver started → Arriving → On board → Dropped. Terminal states:
     No-show and Missed.
   - While the car is inside the privacy zone, show text with no marker.
6. **Empty state:** name the failed constraint, then offer one-click relaxations.
