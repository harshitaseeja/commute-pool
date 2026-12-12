package io.github.harshitaseeja.commutepool.simulator.command;

import io.github.harshitaseeja.commutepool.simulator.SimulatorProperties;
import io.github.harshitaseeja.commutepool.simulator.files.JsonLines;
import io.github.harshitaseeja.commutepool.simulator.scenario.Place;
import io.github.harshitaseeja.commutepool.simulator.scenario.Scenario;
import io.github.harshitaseeja.commutepool.simulator.scenario.TimeBand;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import tools.jackson.databind.json.JsonMapper;

import java.io.UncheckedIOException;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandOptionsTest {

    private static final TimeBand BAND = new TimeBand(LocalTime.of(8, 0), 30, LocalTime.of(7, 0), LocalTime.of(10, 0));
    private static final Place PLACE = new Place("P", 12.95, 77.6, 500, 1);
    private static final Scenario TIER_X = new Scenario("tier_x", 1, 1, 0, 1, Map.of(1, 1.0), BAND, BAND,
            List.of(PLACE), List.of(PLACE));

    private final JsonLines files = new JsonLines(JsonMapper.builder().build());
    private final PublishCommand publish = new PublishCommand(TIER_X, files, null, new SimulatorProperties("", "", 1, ""));

    @Test
    void aMisspelledOptionIsRefusedNotIgnored() {
        assertThatThrownBy(() -> Command.rejectUnknownOptions(publish, new DefaultApplicationArguments("publish", "--dya=2026-12-14")))
                .hasMessageContaining("dya");
    }

    @Test
    void springsOwnOptionsAreAllowed() {
        assertThatCode(() -> Command.rejectUnknownOptions(publish,
                new DefaultApplicationArguments("publish", "--spring.config.import=file:x.yaml", "--day=2026-12-14")))
                .doesNotThrowAnyException();
    }

    @Test
    void publishReadsTheScenariosOwnRoutesFileByDefault() {
        assertThatThrownBy(() -> publish.run(new DefaultApplicationArguments("publish")))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessageContaining("data/routes/tier_x.jsonl");
    }
}
