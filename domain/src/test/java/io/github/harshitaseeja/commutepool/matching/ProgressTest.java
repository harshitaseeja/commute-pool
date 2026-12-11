package io.github.harshitaseeja.commutepool.matching;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class ProgressTest {

    @Test
    void rideAllTheWayIsAFullMatchAllByCar() {
        Progress p = new Progress(10_000, 10_000, 0);
        assertThat(p.matchFraction()).isEqualTo(1.0);
        assertThat(p.carShare()).isEqualTo(1.0);
        assertThat(p.towardsDestination()).isTrue();
    }

    @Test
    void walkingTowardsTheDestinationRaisesTheMatchButNotTheCarShare() {
        // The 700 m walk, 50 m ride case from framing §6.2.
        Progress p = new Progress(1_000, 300, 250);
        assertThat(p.matchFraction()).isCloseTo(0.75, within(1e-9));
        assertThat(p.carShare()).isCloseTo(50.0 / 750, within(1e-9));
    }

    @Test
    void walkingAwayFromTheDestinationIsCappedAtFullCarShare() {
        Progress p = new Progress(1_000, 1_200, 200);
        assertThat(p.carShare()).isEqualTo(1.0);
    }

    @Test
    void endingFurtherAwayThanTheStartScoresZero() {
        Progress p = new Progress(1_000, 1_500, 1_200);
        assertThat(p.matchFraction()).isZero();
        assertThat(p.carShare()).isZero();
    }

    @Test
    void rejectionNamesTheFirstRuleThatFails() {
        assertThat(new Progress(1_000, 900, 950).rejection(0.5)).contains(Rejection.NOT_TOWARDS_DESTINATION);
        assertThat(new Progress(1_000, 1_000, 600).rejection(0.5)).contains(Rejection.BELOW_MIN_MATCH);
        assertThat(new Progress(1_000, 300, 250).rejection(0.5)).contains(Rejection.CAR_SHARE_TOO_SMALL);
        assertThat(new Progress(1_000, 1_000, 100).rejection(0.5)).isEmpty();
    }

    @Test
    void minMatchIsInclusive() {
        assertThat(new Progress(1_000, 1_000, 500).rejection(0.5)).isEmpty();
    }

    @Test
    void zeroMatchIsNeverOfferedEvenWithNoMinimum() {
        assertThat(new Progress(1_000, 1_500, 1_000).rejection(0)).contains(Rejection.BELOW_MIN_MATCH);
    }

    @Test
    void rideAwayFromTheDestinationIsNotTowardsIt() {
        assertThat(new Progress(1_000, 900, 950).towardsDestination()).isFalse();
        assertThat(new Progress(1_000, 900, 900).towardsDestination()).isFalse();
    }
}
