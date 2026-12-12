package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.trip.TripId;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StopNumbersTest {

    private final StopNumbers numbers = new StopNumbers("test-secret");
    private final TripId trip = new TripId(UUID.randomUUID());

    @Test
    void roundTripsAndKeepsOrder() {
        assertThat(numbers.toIndex(trip, numbers.toPublic(trip, 42))).isEqualTo(42);
        assertThat(numbers.toPublic(trip, 10)).isLessThan(numbers.toPublic(trip, 11));
    }

    @Test
    void theOffsetDependsOnTheTripAndTheSecret() {
        long distinct = IntStream.range(0, 50).map(i -> numbers.offset(new TripId(UUID.randomUUID()))).distinct().count();

        assertThat(distinct).isGreaterThan(45);
        assertThat(new StopNumbers("other-secret").offset(trip)).isNotEqualTo(numbers.offset(trip));
        assertThat(numbers.offset(trip)).isBetween(0, StopNumbers.MAX_OFFSET - 1);
    }

    @Test
    void numbersBelowTheOffsetAreRefused() {
        int offset = numbers.offset(trip);
        assertThatThrownBy(() -> numbers.toIndex(trip, offset - 1)).isInstanceOf(IllegalArgumentException.class);
    }
}
