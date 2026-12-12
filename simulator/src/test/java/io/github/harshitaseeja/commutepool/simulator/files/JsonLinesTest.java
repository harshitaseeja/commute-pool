package io.github.harshitaseeja.commutepool.simulator.files;

import io.github.harshitaseeja.commutepool.simulator.sampling.Direction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class JsonLinesTest {

    private final JsonLines files = new JsonLines(JsonMapper.builder().findAndAddModules().build());

    private static RouteRecord record(int n) {
        return new RouteRecord(UUID.nameUUIDFromBytes(("t" + n).getBytes()), "HSR", "Manyata", Direction.MORNING,
                LocalTime.of(8, n), 3, List.of(new RouteRecord.Vertex(12.95, 77.6, 0), new RouteRecord.Vertex(12.96, 77.61, 90.5)), null);
    }

    @Test
    void routesSurviveARoundTrip(@TempDir Path dir) {
        Path file = dir.resolve("nested/routes.jsonl");
        List<RouteRecord> written = List.of(record(1), record(2));

        files.write(file, written);

        assertThat(files.read(file, RouteRecord.class)).isEqualTo(written);
    }

    @Test
    void verticesAreWrittenAsCompactArrays(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("routes.jsonl");
        files.write(file, List.of(record(1)));

        assertThat(Files.readString(file)).contains("\"route\":[[12.95,77.6,0.0,null],[12.96,77.61,90.5,null]]")
                .contains("\"departure\":\"08:01:00\"");
    }

    @Test
    void routesWrittenBeforeStopFlagsStillReadAsStoppable(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("old.jsonl");
        files.write(file, List.of(record(1)));
        Files.writeString(file, Files.readString(file).replace(",null]", "]"));

        try (var lines = files.stream(file, RouteRecord.class)) {
            assertThat(lines.toList().getFirst().route()).allMatch(RouteRecord.Vertex::stopAllowed);
        }
    }
}
