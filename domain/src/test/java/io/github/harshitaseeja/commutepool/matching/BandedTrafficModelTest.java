package io.github.harshitaseeja.commutepool.matching;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BandedTrafficModelTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final BandedTrafficModel model = new BandedTrafficModel(IST, List.of(
            new BandedTrafficModel.Band(LocalTime.of(8, 0), LocalTime.of(11, 0), 1.8),
            new BandedTrafficModel.Band(LocalTime.of(17, 0), LocalTime.of(21, 0), 2.0)
    ), 1.2);

    @Test
    void usesTheBandForTheCitysLocalTime() {
        // 03:00 UTC is 08:30 in Bengaluru (UTC+5:30), inside the morning band.
        assertThat(model.factorFor(Instant.parse("2026-12-14T03:00:00Z"))).isEqualTo(1.8);
    }

    @Test
    void bandStartIsInclusiveAndEndIsExclusive() {
        assertThat(model.factorFor(Instant.parse("2026-12-14T02:30:00Z"))).isEqualTo(1.8); // 08:00 IST
        assertThat(model.factorFor(Instant.parse("2026-12-14T05:30:00Z"))).isEqualTo(1.2); // 11:00 IST
    }

    @Test
    void fallsBackToTheDefaultOutsideBands() {
        assertThat(model.factorFor(Instant.parse("2026-12-14T08:30:00Z"))).isEqualTo(1.2); // 14:00 IST
    }

    @Test
    void bandCanCrossMidnight() {
        BandedTrafficModel night = new BandedTrafficModel(IST, List.of(
                new BandedTrafficModel.Band(LocalTime.of(22, 0), LocalTime.of(2, 0), 1.1)), 1.5);

        assertThat(night.factorFor(Instant.parse("2026-12-14T17:00:00Z"))).isEqualTo(1.1); // 22:30 IST
        assertThat(night.factorFor(Instant.parse("2026-12-14T19:30:00Z"))).isEqualTo(1.1); // 01:00 IST
        assertThat(night.factorFor(Instant.parse("2026-12-14T20:30:00Z"))).isEqualTo(1.5); // 02:00 IST
    }

    @Test
    void overlappingBandsAreRejected() {
        List<BandedTrafficModel.Band> overlapping = List.of(
                new BandedTrafficModel.Band(LocalTime.of(8, 0), LocalTime.of(11, 0), 1.8),
                new BandedTrafficModel.Band(LocalTime.of(10, 0), LocalTime.of(12, 0), 1.5));
        List<BandedTrafficModel.Band> overlappingAcrossMidnight = List.of(
                new BandedTrafficModel.Band(LocalTime.of(22, 0), LocalTime.of(2, 0), 1.1),
                new BandedTrafficModel.Band(LocalTime.of(1, 0), LocalTime.of(3, 0), 1.2));

        assertThatThrownBy(() -> new BandedTrafficModel(IST, overlapping, 1.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BandedTrafficModel(IST, overlappingAcrossMidnight, 1.0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void bandsThatOnlyTouchAreFine() {
        new BandedTrafficModel(IST, List.of(
                new BandedTrafficModel.Band(LocalTime.of(8, 0), LocalTime.of(11, 0), 1.8),
                new BandedTrafficModel.Band(LocalTime.of(11, 0), LocalTime.of(12, 0), 1.5)), 1.0);
    }

    @Test
    void impossibleFactorsAreRejected() {
        assertThatThrownBy(() -> new BandedTrafficModel.Band(LocalTime.of(8, 0), LocalTime.of(9, 0), Double.NaN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BandedTrafficModel(IST, List.of(), 0.9))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BandedTrafficModel.Band(LocalTime.of(8, 0), LocalTime.of(8, 0), 1.2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BandedTrafficModel.Band(LocalTime.of(8, 0), LocalTime.of(9, 0), 3.0))
                .as("above the cap search relies on").isInstanceOf(IllegalArgumentException.class);
    }
}
