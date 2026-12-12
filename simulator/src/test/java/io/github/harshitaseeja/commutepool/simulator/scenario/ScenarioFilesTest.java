package io.github.harshitaseeja.commutepool.simulator.scenario;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.FileSystemResource;

import java.io.IOException;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The real scenario files bind to {@link Scenario} the way the app reads them, with nothing silently missing. */
class ScenarioFilesTest {

    @ParameterizedTest
    @ValueSource(strings = {"tier_a", "tier_b"})
    void scenarioFilesBindCompletely(String name) throws IOException {
        Scenario s = bind("../simulator/scenarios/" + name + ".yaml");

        assertThat(s.name()).isEqualTo(name);
        assertThat(s.drivers()).isPositive();
        assertThat(s.riders()).isPositive();
        assertThat(s.eveningShare()).isEqualTo(0.8);
        assertThat(s.seatWeights()).containsOnlyKeys(1, 2, 3, 4);
        assertThat(s.morning().mean()).isEqualTo(LocalTime.of(8, 45));
        assertThat(s.homes()).hasSize(12).allSatisfy(p -> assertThat(p.radiusMeters()).isPositive());
        assertThat(s.hubs()).hasSize(10);
        // Every place inside the Bengaluru extract GraphHopper routes on (routing/README.md).
        assertThat(s.homes()).allSatisfy(ScenarioFilesTest::insideExtract);
        assertThat(s.hubs()).allSatisfy(ScenarioFilesTest::insideExtract);
    }

    private static void insideExtract(Place p) {
        assertThat(p.lat()).isBetween(12.75, 13.25);
        assertThat(p.lon()).isBetween(77.35, 77.90);
    }

    private static Scenario bind(String path) throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader().load("scenario", new FileSystemResource(path));
        return new Binder(ConfigurationPropertySources.from(sources)).bind("scenario", Scenario.class).get();
    }
}
