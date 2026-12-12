package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class StopPolicyTest {

    private static final GeoPoint HOME = new GeoPoint(12.95, 77.65);
    private static final GeoPoint OFFICE = new GeoPoint(12.93, 77.69);

    @Test
    void awayFromKeepsStopsOffEveryPlace() {
        StopPolicy policy = StopPolicy.awayFrom(List.of(HOME, OFFICE), 300);

        assertThat(policy.canStopAt(Distance.moved(HOME, 0, 299))).isFalse();
        assertThat(policy.canStopAt(Distance.moved(OFFICE, 2, 299))).isFalse();
        assertThat(policy.canStopAt(Distance.moved(HOME, 0, 301))).isTrue();
    }

    @Test
    void andNeedsBothToAgree() {
        StopPolicy nowhere = point -> false;

        assertThat(StopPolicy.ANYWHERE.and(StopPolicy.ANYWHERE).canStopAt(HOME)).isTrue();
        assertThat(StopPolicy.ANYWHERE.and(nowhere).canStopAt(HOME)).isFalse();
        assertThat(nowhere.and(StopPolicy.ANYWHERE).canStopAt(HOME)).isFalse();
    }
}
