package io.github.harshitaseeja.commutepool.app.adapter.out.live;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.PositionFix;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.BookingStatus;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LiveCodecTest {

    private static final TripId TRIP = new TripId(UUID.randomUUID());
    private static final Instant AT = Instant.parse("2026-12-14T03:00:01.234Z");

    @Test
    void fixesRoundTripExactly() {
        PositionFix fix = new PositionFix(new GeoPoint(12.912345678901234, 77.6543210987654), AT, 123, true);

        assertThat(LiveCodec.decodeFix(LiveCodec.encode(fix))).isEqualTo(fix);
    }

    @Test
    void everyEventRoundTrips() {
        LiveEvent[] events = {
                new LiveEvent.Started(TRIP, AT),
                new LiveEvent.Moved(TRIP, AT, 42, new GeoPoint(12.95, 77.61)),
                new LiveEvent.Moved(TRIP, AT, 3, null),
                new LiveEvent.BookingChanged(TRIP, new BookingId(UUID.randomUUID()), BookingStatus.BOARDED)};

        for (LiveEvent event : events) {
            assertThat(LiveCodec.decodeEvent(LiveCodec.encode(event))).isEqualTo(event);
        }
    }

    @Test
    void aHiddenMoveCarriesNoCoordinatesOnTheWire() {
        String wire = LiveCodec.encode(new LiveEvent.Moved(TRIP, AT, 3, null));

        assertThat(wire).doesNotContain("12.").doesNotContain("77.");
    }

    @Test
    void unknownKindsAreRefused() {
        assertThatThrownBy(() -> LiveCodec.decodeEvent("X|" + TRIP.value())).isInstanceOf(IllegalArgumentException.class);
    }
}
