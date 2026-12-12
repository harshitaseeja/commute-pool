package io.github.harshitaseeja.commutepool.live;

import io.github.harshitaseeja.commutepool.matching.BandedTrafficModel;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.testing.TestTrips;
import io.github.harshitaseeja.commutepool.trip.Trip;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LiveTripTest {

    private static final Instant DEPARTURE = TestTrips.DEPARTURE;
    private final Trip trip = TestTrips.eastbound(2);

    @Test
    void onlyAStartedTripIsLive() {
        assertThatThrownBy(() -> LiveTrip.of(trip, List.of(), TrafficModel.EMPTY_ROADS))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void etaCountsFromTheStartUntilTheFirstFixThenFromTheFix() {
        Instant late = DEPARTURE.plusSeconds(600);
        trip.start(trip.driverId(), late);
        LiveTrip live = LiveTrip.of(trip, List.of(), TrafficModel.EMPTY_ROADS);
        double secondsTo100 = trip.route().point(100).freeFlowSeconds();
        double secondsTo40 = trip.route().point(40).freeFlowSeconds();

        assertThat(live.etaAt(100, null)).isEqualTo(late.plusMillis(Math.round(secondsTo100 * 1000)));

        Instant fixAt = late.plusSeconds(900); // stuck in traffic: far behind schedule
        PositionFix fix = live.locate(trip.route().position(40), fixAt, null);
        assertThat(live.etaAt(100, fix)).isEqualTo(fixAt.plusMillis(Math.round((secondsTo100 - secondsTo40) * 1000)));
        assertThat(live.etaAt(10, fix)).as("already passed").isEqualTo(fixAt);
    }

    @Test
    void usesTheTrafficFactorAtTheActualStart() {
        trip.start(trip.driverId(), DEPARTURE);
        TrafficModel rushHour = new BandedTrafficModel(ZoneId.of("Asia/Kolkata"),
                List.of(new BandedTrafficModel.Band(LocalTime.of(8, 0), LocalTime.of(11, 0), 1.8)), 1.0);

        LiveTrip live = LiveTrip.of(trip, List.of(), rushHour);

        assertThat(live.trafficFactor()).isEqualTo(1.8);
    }

    @Test
    void progressContinuesFromTheLastFix() {
        trip.start(trip.driverId(), DEPARTURE);
        LiveTrip live = LiveTrip.of(trip, List.of(), TrafficModel.EMPTY_ROADS);
        PositionFix first = live.locate(trip.route().position(50), DEPARTURE.plusSeconds(250), null);

        PositionFix backwards = live.locate(trip.route().position(30), DEPARTURE.plusSeconds(260), first);

        assertThat(backwards.progressIndex()).isEqualTo(50);
    }
}
