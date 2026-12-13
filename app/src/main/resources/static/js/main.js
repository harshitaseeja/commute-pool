// The page's controller: one state object, actions that change it, and render() and drawMap()
// that redraw the panel and the map from it. Panels live in views/; logic without the DOM in the
// other modules; the live stream in live-session.js.
//
// Views and tabs: "search", "results" and "booked" are under the Find tab (#find); "trips" and
// "live" under My trips (#trips). show(view) is the one way to change view: it keeps the hash in
// step, cleans up what the old view left (a search in flight, a live stream, the map), and draws.
import { api, problemText } from "./api.js";
import { addMinutes, clock, distance, instantToIstLocal, istLocalToInstant, pinName, tomorrowAtIst } from "./format.js";
import { describeLiveUpdate } from "./live-view.js";
import { LiveSession } from "./live-session.js";
import { RideMap } from "./map.js";
import { walkAfter } from "./offers.js";
import { loadPlaces } from "./places.js";
import { decodePolyline } from "./polyline.js";
import { bookingIdFor, forgetBooking, loadBookings, riderId, saveBooking, settleBookingId, splitBookings } from "./store.js";
import { bookedView } from "./views/booked.js";
import { liveView } from "./views/live.js";
import { resultsView } from "./views/results.js";
import { searchView } from "./views/search.js";
import { tripsView } from "./views/trips.js";

const VIEWS = { search: searchView, results: resultsView, booked: a => bookedView(a, a.state.booked), trips: tripsView, live: liveView };
const TAB_OF = { search: "find", results: "find", booked: "find", trips: "trips", live: "trips" };
/** Searches the server turns away (503) are retried this many times, after its Retry-After. */
const BUSY_RETRIES = 3;

class App {
    constructor() {
        this.rider = riderId();
        this.places = [];
        this.features = { replays: false };
        this.state = {
            view: "search", from: null, to: null, leaveLocal: tomorrowAtIst("08:30"), radius: 1000, seats: 1,
            pickingField: null,
            searching: false, query: null, results: null, searchError: null, sort: "best", selectedTripId: null,
            booking: false, bookError: null, booked: null,
            live: null
        };
        this.searchSeq = 0;
        this.searchAbort = null;
        this.busyRetries = 0;
        this.timer = null;
        this.session = null;
        this.focusNext = null;
        this.shownView = null;
        this.el = { view: document.getElementById("view"), announcer: document.getElementById("announcer"),
            hint: document.getElementById("map-hint"), legend: document.getElementById("map-legend") };
        this.map = new RideMap(document.getElementById("map"));
    }

    start() {
        this.map.onPick(p => this.mapPicked(p));
        window.addEventListener("hashchange", () => this.route());
        window.addEventListener("popstate", () => this.route());
        for (const tab of document.querySelectorAll("[data-tab]")) {
            tab.addEventListener("click", e => this.tabClicked(tab.dataset.tab, e));
        }
        document.addEventListener("keydown", e => { if (e.key === "Escape" && this.state.pickingField) this.cancelPicking(); });
        // Neither of these redraws the search form: that would wipe what the visitor is typing.
        loadPlaces("data/places.json").then(p => { this.places = p; })
            .catch(() => this.announce("Place suggestions are unavailable; set places on the map."));
        api.features().then(r => {
            if (r.ok) {
                this.features = r.body;
                if (["booked", "trips"].includes(this.state.view)) this.render();
            }
        });
        this.show(location.hash === "#trips" ? "trips" : "search");
    }

    // ---- views and tabs ----

    /** The one way to change view: hash, clean-up, panel and map together. */
    show(view) {
        const from = this.state.view;
        this.cancelPicking(false);
        if (from === "live" && view !== "live") {
            this.endLive();
        }
        if (TAB_OF[view] !== "find") {
            this.cancelSearch(); // nothing should land in a Find view the visitor has left
        }
        this.state.view = view;
        const hash = TAB_OF[view] === "trips" ? "#trips" : "#find";
        if (location.hash !== hash) {
            history.pushState(null, "", hash); // no hashchange event: we've already moved
        }
        this.render();
        this.drawMap();
    }

    /** Back and Forward (or a typed hash): the tab's main view, unless we're already in that tab. */
    route() {
        const tab = location.hash === "#trips" ? "trips" : "find";
        if (TAB_OF[this.state.view] !== tab) {
            this.show(this.rootOf(tab));
        }
    }

    /** A tab click, including on the tab you're in: back to its main view (from "Seat booked", say). */
    tabClicked(tab, e) {
        e.preventDefault();
        this.show(this.rootOf(tab));
    }

    rootOf(tab) {
        const s = this.state;
        return tab === "trips" ? "trips" : s.query ? "results" : "search";
    }

    set(patch) {
        Object.assign(this.state, patch);
        this.render();
    }

    // ---- places ----

    setPlace(field, place) {
        this.cancelSearch();
        // Keyboard users go on to the next empty box, or to the search button once both are set.
        this.focusNext = field === "from" && !this.state.to ? '[aria-label="To"]'
            : field === "to" && !this.state.from ? '[aria-label="From"]' : 'button[type="submit"]';
        Object.assign(this.state, { [field]: place, results: null, query: null, searchError: null, selectedTripId: null });
        this.show("search");
        this.map.fitEnds(this.state.from, this.state.to);
    }

    /** The visitor typed over a chosen place: it's no longer chosen. No redraw, they're typing. */
    placeCleared(field) {
        this.state[field] = null;
        this.refreshSearchButton();
        this.drawMap();
    }

    swapPlaces() {
        this.cancelSearch();
        Object.assign(this.state, { from: this.state.to, to: this.state.from, results: null, query: null, searchError: null });
        this.show("search");
    }

    pickOnMap(field) {
        this.state.pickingField = field;
        this.map.setPicking(true);
        this.render();
    }

    cancelPicking(render = true) {
        if (!this.state.pickingField) {
            return;
        }
        this.state.pickingField = null;
        this.map.setPicking(false);
        if (render) {
            this.render();
        }
    }

    /** A click on the map (or Enter on it while picking) sets the next empty place. */
    mapPicked({ lat, lon }) {
        const s = this.state;
        if (s.view !== "search") {
            return;
        }
        const field = s.pickingField ?? (!s.from ? "from" : !s.to ? "to" : null);
        if (field) {
            this.setPlace(field, { name: pinName(lat, lon), lat, lon });
        }
    }

    markerDragged(field, { lat, lon }) {
        const again = this.state.view === "results";
        this.setPlace(field, { name: pinName(lat, lon), lat, lon });
        if (again) {
            this.search();
        }
    }

    /** No redraw: the control already shows the value, and a redraw would take its focus. */
    setOption(key, value) {
        this.state[key] = value;
        this.refreshSearchButton();
    }

    canSearch() {
        const s = this.state;
        return Boolean(s.from && s.to && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(s.leaveLocal ?? ""));
    }

    refreshSearchButton() {
        const button = this.el.view.querySelector('button[type="submit"]');
        if (button) {
            button.disabled = !this.canSearch();
        }
    }

    // ---- search ----

    /** Whatever search is in flight or waiting to retry, its answer is no longer wanted. */
    cancelSearch() {
        this.searchSeq++;
        this.searchAbort?.abort();
        this.searchAbort = null;
        clearInterval(this.timer);
        this.state.searching = false;
        if (this.state.searchError?.busy) {
            this.state.searchError = null;
        }
    }

    async search() {
        if (!this.canSearch()) {
            return;
        }
        this.cancelSearch();
        const s = this.state;
        const seq = this.searchSeq;
        const query = { from: s.from, to: s.to, leaveAt: istLocalToInstant(s.leaveLocal), radius: s.radius, seats: s.seats };
        const abort = new AbortController();
        this.searchAbort = abort;
        Object.assign(s, { searching: true, query, results: null, searchError: null, bookError: null, selectedTripId: null });
        this.show("results");
        const r = await api.searchRides({ ...query, radiusMeters: query.radius }, abort.signal);
        if (seq !== this.searchSeq) {
            return; // cancelled, or a newer search started
        }
        this.searchAbort = null;
        if (r.ok) {
            this.busyRetries = 0;
            const offers = r.body.offers.map(o => ({ ...o, route: decodePolyline(o.path ?? "") }));
            this.set({ searching: false, results: { ...r.body, offers } });
            this.announce(offers.length ? `${offers.length} rides found.` : "No rides found.");
            if (offers.length) {
                this.selectOffer([...offers].sort((a, b) => b.score - a.score)[0].tripId);
            }
        } else if (r.status === 503 && this.busyRetries < BUSY_RETRIES) {
            this.busyRetries++;
            this.countdown(seq, r.retryAfter ?? 2);
        } else {
            this.busyRetries = 0;
            this.set({ searching: false, searchError: { message: problemText(r.body) } });
            this.announce(`Search failed. ${problemText(r.body)}`);
        }
    }

    /** Waits out a Retry-After, showing the seconds, then searches again (unless cancelled). */
    countdown(seq, seconds) {
        let left = seconds;
        this.set({ searching: false, searchError: { busy: true, retryIn: left } });
        this.announce(`The server is busy. Trying again in ${left} seconds.`);
        this.timer = setInterval(() => {
            if (seq !== this.searchSeq) {
                clearInterval(this.timer);
                return;
            }
            left--;
            if (left <= 0) {
                clearInterval(this.timer);
                this.search();
            } else {
                this.set({ searchError: { busy: true, retryIn: left } });
            }
        }, 1000);
    }

    /** "No rides" suggestions: search again walking further, leaving earlier, or at another time. */
    retryWith({ radius, shiftMinutes, at }) {
        const q = this.state.query;
        Object.assign(this.state, { from: q.from, to: q.to, seats: q.seats, radius: radius ?? q.radius,
            leaveLocal: instantToIstLocal(shiftMinutes ? addMinutes(q.leaveAt, shiftMinutes) : q.leaveAt) });
        if (at) {
            this.state.leaveLocal = this.state.leaveLocal.slice(0, 11) + at;
        }
        this.search();
    }

    editSearch() {
        this.cancelSearch();
        this.show("search");
    }

    setSort(sort) {
        this.set({ sort });
    }

    offer(tripId) {
        return this.state.results?.offers.find(o => o.tripId === tripId) ?? null;
    }

    selectOffer(tripId) {
        this.set({ selectedTripId: tripId, bookError: null });
        this.drawMap();
    }

    hoverOffer(tripId) {
        const o = tripId && tripId !== this.state.selectedTripId ? this.offer(tripId) : null;
        if (o) {
            this.map.preview(o.route);
        } else {
            this.map.clearPreview();
        }
    }

    bookings() {
        return loadBookings();
    }

    bookedTrip(tripId) {
        return this.bookings().find(b => b.tripId === tripId);
    }

    // ---- booking ----

    async book(offer) {
        const q = this.state.query;
        // The same id until an answer comes back, so a retry after a lost response is the same
        // booking and gets its PIN, never a second one.
        const bookingId = bookingIdFor(offer.tripId);
        this.set({ booking: true, bookError: null });
        const r = await api.book(offer.tripId, bookingId, {
            riderId: this.rider, pickupIndex: offer.pickup.index, dropIndex: offer.drop.index, seats: q.seats
        });
        if (r.status !== 0) {
            settleBookingId(offer.tripId); // answered, yes or no
        }
        const stillHere = this.state.view === "results" && this.state.selectedTripId === offer.tripId;
        if (!r.ok) {
            this.set({ booking: false, bookError: stillHere ? bookingProblem(r) : null });
            return;
        }
        const after = walkAfter(offer);
        const booking = {
            tripId: offer.tripId, bookingId, pin: r.body.pin, seats: q.seats,
            pickup: offer.pickup, drop: offer.drop, walkMinutes: offer.walkMinutes, walkMeters: offer.walkMeters,
            kmLeft: offer.kmLeft, matchPercent: offer.matchPercent, path: offer.path,
            from: q.from, to: q.to, walkAfter: after ? distance(after.meters) : null
        };
        saveBooking(booking);
        this.state.booking = false;
        this.state.booked = booking;
        this.announce(`Seat booked. Your PIN is ${[...booking.pin].join(" ")}.`);
        if (stillHere) {
            this.show("booked");
        } else {
            this.render(); // they moved on: the booking is in My trips, no yanking them back
        }
    }

    openBooking(booking) {
        this.state.booked = booking;
        this.show("booked");
    }

    backToResults() {
        this.show(this.rootOf("find"));
    }

    showBookingOnMap(b) {
        this.drawRide(b, b.from, b.to, true, false);
    }

    // ---- live ----

    async watch(booking, replay) {
        this.endLive();
        const live = { booking, replay, pin: booking.pin, connection: "connecting", view: describeLiveUpdate({}, null), error: null };
        this.state.live = live;
        this.show("live");
        let tripId = booking.tripId, bookingId = booking.bookingId;
        if (replay) {
            const r = await api.replay({ riderId: this.rider, tripId, bookingId });
            if (this.state.live !== live) {
                return; // they left while the replay started
            }
            if (!r.ok) {
                Object.assign(live, { error: problemText(r.body), connection: "open" });
                this.render();
                return;
            }
            ({ tripId, bookingId, pin: live.pin } = r.body);
        }
        this.session = new LiveSession(api.liveUrl(tripId, bookingId, this.rider), {
            onUpdate: u => this.liveUpdated(live, u),
            onConnection: (state, status) => this.liveConnection(live, state, status)
        });
        this.session.open();
    }

    liveUpdated(live, update) {
        if (this.state.live !== live) {
            return;
        }
        const b = live.booking;
        const before = live.view.headline;
        live.connection = "open";
        // A replay runs on its own clock: tomorrow's pickup time would only confuse.
        live.view = describeLiveUpdate(update, { pickupEta: live.replay ? null : b.pickup?.eta, to: b.to?.name, walkAfter: b.walkAfter });
        if (live.view.car) {
            this.map.showCar(live.view.car, true);
        } else {
            this.map.hideCar();
        }
        if (live.view.ended) {
            this.session?.close();
        }
        if (live.view.headline !== before) {
            this.announce(live.view.headline);
        }
        this.render();
    }

    liveConnection(live, state, status) {
        if (this.state.live !== live) {
            return;
        }
        live.connection = state;
        if (state === "gone") {
            live.error = status === 403 ? "This booking isn't yours on this browser." : "This trip is no longer available.";
            if (!live.replay) {
                forgetBooking(live.booking.bookingId);
            }
            this.map.hideCar();
            this.announce(live.error);
        } else if (state === "lost") {
            this.announce("Connection lost. Reconnecting.");
        }
        this.render();
    }

    /** Closes the stream and forgets the live trip: the car leaves the map. */
    endLive() {
        this.session?.close();
        this.session = null;
        this.state.live = null;
        this.map.hideCar();
    }

    stopWatching() {
        this.show("trips");
    }

    // ---- drawing ----

    /** The map for the current view: what each view shows, and nothing left over from another. */
    drawMap() {
        const s = this.state;
        this.map.clearPreview();
        switch (s.view) {
            case "search":
                this.map.clearRide();
                this.map.setEnds(s.from, s.to, (f, p) => this.markerDragged(f, p));
                this.el.legend.hidden = true;
                break;
            case "results": {
                const o = this.offer(s.selectedTripId);
                if (o && s.query) {
                    this.drawRide(o, s.query.from, s.query.to, true, true);
                } else {
                    this.map.clearRide();
                    this.map.setEnds(s.query?.from ?? s.from, s.query?.to ?? s.to, (f, p) => this.markerDragged(f, p));
                    this.el.legend.hidden = true;
                }
                break;
            }
            case "booked":
                this.drawRide(s.booked, s.booked.from, s.booked.to, true, false);
                break;
            case "live":
                // A replay runs on its own clock, so the booking's times would be wrong there.
                this.drawRide(s.live.booking, s.live.booking.from, s.live.booking.to, !s.live.replay, false);
                break;
            default:
                this.map.clearAll();
                this.el.legend.hidden = true;
        }
    }

    /** The ride of an offer or a booking, between the places it was searched for. */
    drawRide(ride, from, to, withTimes, draggable) {
        this.map.setEnds(from, to, draggable ? (f, p) => this.markerDragged(f, p) : null);
        this.map.showRide({
            path: ride.route ?? decodePolyline(ride.path ?? ""), pickup: ride.pickup, drop: ride.drop,
            pickupLabel: withTimes ? `Pickup ${clock(ride.pickup.eta)}` : "Pickup",
            dropLabel: withTimes ? `Drop ${clock(ride.drop.eta)}` : "Drop"
        }, from, to);
        this.el.legend.hidden = false;
    }

    render() {
        const s = this.state;
        const focusKey = keyOf(document.activeElement, this.el.view);
        this.el.view.replaceChildren(VIEWS[s.view](this));
        this.renderChrome();
        if (this.focusNext) {
            this.el.view.querySelector(this.focusNext)?.focus();
            this.focusNext = null;
        } else if (this.shownView !== s.view) {
            this.el.view.scrollTop = 0;
            this.el.view.focus({ preventScroll: true });
        } else if (focusKey) {
            // Same view, redrawn (a live update, a countdown tick): keep focus where it was.
            [...this.el.view.querySelectorAll("button, a, input, select")].find(e => keyOf(e, this.el.view) === focusKey)?.focus();
        }
        this.shownView = s.view;
    }

    renderChrome() {
        const s = this.state;
        const tab = TAB_OF[s.view];
        for (const a of document.querySelectorAll("[data-tab]")) {
            if (a.dataset.tab === tab) {
                a.setAttribute("aria-current", "page");
            } else {
                a.removeAttribute("aria-current");
            }
        }
        const upcoming = splitBookings(this.bookings()).upcoming.length;
        document.querySelector("[data-trip-count]").textContent = upcoming ? `· ${upcoming}` : "";
        this.el.hint.hidden = !s.pickingField;
        this.el.hint.textContent = s.pickingField
            ? `Click the map to set ${s.pickingField === "from" ? "where you start" : "where you're going"} · Enter picks the centre · Esc cancels`
            : "";
    }

    announce(text) {
        this.el.announcer.textContent = "";
        setTimeout(() => { this.el.announcer.textContent = text; }, 50);
    }
}

/** A focused control's identity across redraws: its kind, label and text. */
function keyOf(element, within) {
    if (!element || !within.contains(element) || element === within) {
        return null;
    }
    return `${element.tagName}|${element.getAttribute("aria-label") ?? ""}|${element.textContent.trim().slice(0, 40)}`;
}

/** A failed booking in the rider's words. */
function bookingProblem(r) {
    const title = r.body?.title;
    if (title === "No seats left") {
        return "That seat just went: someone booked the last seat on this stretch a moment ago. The other rides are still open.";
    }
    if (title === "Already booked") {
        return "You already have a seat on this trip. It's in My trips.";
    }
    if (r.status === 503) {
        return "Too many bookings for this trip at once. Try again in a moment.";
    }
    return problemText(r.body);
}

new App().start();
