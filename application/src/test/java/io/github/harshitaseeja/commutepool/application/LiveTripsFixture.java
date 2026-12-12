package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.geo.ServiceArea;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.Booking;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.StopPolicy;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.util.SplittableRandom;
import java.util.UUID;

import static io.github.harshitaseeja.commutepool.application.Fixtures.DEPARTURE;
import static io.github.harshitaseeja.commutepool.application.Fixtures.DRIVER;
import static io.github.harshitaseeja.commutepool.application.Fixtures.EASTBOUND;

/**
 * The whole live-trip use-case set over fakes: one eastbound trip with one booking (pickup at
 * route point 40, ~2 km in; drop at 190), and a clock that starts at the departure.
 */
final class LiveTripsFixture {

    static final SeatInterval STRETCH = new SeatInterval(40, 190);

    final FakeTransactions transactions = new FakeTransactions();
    final InMemoryTrips trips = new InMemoryTrips(transactions);
    final LiveFakes.Zones zones = new LiveFakes.Zones();
    final LiveFakes.Positions positions = new LiveFakes.Positions();
    final LiveFakes.Feed feed = new LiveFakes.Feed();
    final LiveFakes.MovableClock clock = new LiveFakes.MovableClock(Fixtures.NOW);
    final LiveTripRegistry registry = new LiveTripRegistry(trips, zones, TrafficModel.EMPTY_ROADS, clock, 100);
    final StartTrip startTrip = new StartTrip(trips, transactions, zones, registry, feed, new SplittableRandom(3), clock);
    final ReportPosition reportPosition = new ReportPosition(registry, positions, feed, ServiceArea.BENGALURU, clock);
    final RiderBoarding boarding = new RiderBoarding(trips, transactions, positions, feed, TrafficModel.EMPTY_ROADS, clock);
    final WatchTrip watchTrip = new WatchTrip(trips, registry, positions, clock);

    final TripId tripId = Fixtures.tripId();
    final RiderId rider = new RiderId(UUID.randomUUID());
    final BookingId bookingId = new BookingId(UUID.randomUUID());
    final Booking booking;

    LiveTripsFixture() {
        new PublishTrip(trips, transactions, StopPolicy.ANYWHERE, ServiceArea.BENGALURU, clock)
                .publish(new PublishTrip.Command(tripId, DRIVER, EASTBOUND, DEPARTURE, 2));
        booking = new BookSeat(trips, transactions, TrafficModel.EMPTY_ROADS, new SplittableRandom(5), BookingLimit.NONE, clock)
                .book(new BookSeat.Command(tripId, bookingId, rider, STRETCH, 1)).booking();
        clock.set(DEPARTURE);
    }
}
