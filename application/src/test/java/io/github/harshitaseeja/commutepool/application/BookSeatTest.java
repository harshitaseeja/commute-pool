package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.geo.ServiceArea;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.NoSeatsLeftException;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.StopPolicy;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static io.github.harshitaseeja.commutepool.application.Fixtures.CLOCK;
import static io.github.harshitaseeja.commutepool.application.Fixtures.DEPARTURE;
import static io.github.harshitaseeja.commutepool.application.Fixtures.EASTBOUND;
import static io.github.harshitaseeja.commutepool.application.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookSeatTest {

    private final FakeTransactions transactions = new FakeTransactions();
    private final InMemoryTrips trips = new InMemoryTrips(transactions);
    private final BookSeat bookSeat = new BookSeat(trips, transactions, TrafficModel.EMPTY_ROADS, CLOCK);
    private final TripId tripId = Fixtures.tripId();

    @BeforeEach
    void oneSeatTrip() {
        new PublishTrip(trips, transactions, StopPolicy.ANYWHERE, ServiceArea.BENGALURU, CLOCK)
                .publish(new PublishTrip.Command(tripId, EASTBOUND, DEPARTURE, 1));
        trips.bookingWrites = 0;
    }

    private static BookSeat.Command command(TripId trip, BookingId id, RiderId rider) {
        return new BookSeat.Command(trip, id, rider, new SeatInterval(40, 190), 1);
    }

    private static BookingId bookingId() {
        return new BookingId(UUID.randomUUID());
    }

    private static RiderId riderId() {
        return new RiderId(UUID.randomUUID());
    }

    @Test
    void bookingIsStored() {
        BookSeat.Result result = bookSeat.book(command(tripId, bookingId(), riderId()));

        assertThat(result.created()).isTrue();
        assertThat(trips.findById(tripId, NOW).orElseThrow().bookings()).containsExactly(result.booking());
    }

    @Test
    void retryReturnsTheSameBookingWithoutSavingAgain() {
        BookSeat.Command command = command(tripId, bookingId(), riderId());
        bookSeat.book(command);

        BookSeat.Result retry = bookSeat.book(command);

        assertThat(retry.created()).isFalse();
        assertThat(trips.bookingWrites).isEqualTo(1);
    }

    @Test
    void fullStretchIsRefusedAndNothingIsSaved() {
        bookSeat.book(command(tripId, bookingId(), riderId()));

        assertThatThrownBy(() -> bookSeat.book(command(tripId, bookingId(), riderId())))
                .isInstanceOf(NoSeatsLeftException.class);
        assertThat(trips.bookingWrites).isEqualTo(1);
    }

    @Test
    void bookingIdAlreadyUsedOnAnotherTripIsRefused() {
        TripId other = Fixtures.tripId();
        new PublishTrip(trips, transactions, StopPolicy.ANYWHERE, ServiceArea.BENGALURU, CLOCK)
                .publish(new PublishTrip.Command(other, EASTBOUND, DEPARTURE, 1));
        BookingId shared = bookingId();
        bookSeat.book(command(tripId, shared, riderId()));

        assertThatThrownBy(() -> bookSeat.book(command(other, shared, riderId())))
                .isInstanceOf(BookingIdInUseException.class);
    }

    @Test
    void driverAlreadyPastThePickupCannotBeBooked() {
        // Point 40 is ~2 km along, reached ~200 s after the 03:00 departure.
        Instant afterThat = DEPARTURE.plusSeconds(201);
        BookSeat late = new BookSeat(trips, transactions, TrafficModel.EMPTY_ROADS,
                Clock.fixed(afterThat, ZoneOffset.UTC));

        assertThatThrownBy(() -> late.book(command(tripId, bookingId(), riderId())))
                .isInstanceOf(PickupPassedException.class);
    }

    @Test
    void trafficCanKeepThePickupBookableForLonger() {
        Instant afterThat = DEPARTURE.plusSeconds(201);
        BookSeat inTraffic = new BookSeat(trips, transactions, departure -> 2.0, Clock.fixed(afterThat, ZoneOffset.UTC));

        assertThat(inTraffic.book(command(tripId, bookingId(), riderId())).created()).isTrue();
    }

    @Test
    void unknownTripIsNotFound() {
        assertThatThrownBy(() -> bookSeat.book(command(Fixtures.tripId(), bookingId(), riderId())))
                .isInstanceOf(TripNotFoundException.class);
    }

    @Test
    void locksTheTripInsideOneTransaction() {
        // The fake refuses lockById outside a transaction, so this passing means the use case
        // took the lock inside one.
        bookSeat.book(command(tripId, bookingId(), riderId()));
        assertThat(transactions.count).isEqualTo(2); // publish + book
    }
}
