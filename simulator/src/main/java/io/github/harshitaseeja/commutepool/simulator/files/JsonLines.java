package io.github.harshitaseeja.commutepool.simulator.files;

import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * JSON Lines files: one JSON object per line. {@link #stream} reads them a line at a time, so a
 * 800 MB routes file never has to fit in memory; k6 splits them the same way.
 */
public final class JsonLines {

    private final JsonMapper json;

    public JsonLines(JsonMapper json) {
        this.json = json;
    }

    public <T> void write(Path file, List<T> items) {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                for (T item : items) {
                    out.write(json.writeValueAsString(item));
                    out.newLine();
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The file's items, read lazily. The caller must close the stream (try-with-resources). */
    public <T> Stream<T> stream(Path file, Class<T> type) {
        try {
            return Files.lines(file, StandardCharsets.UTF_8)
                    .filter(line -> !line.isBlank())
                    .map(line -> json.readValue(line, type));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** All items at once: for small files and tests. */
    public <T> List<T> read(Path file, Class<T> type) {
        try (Stream<T> items = stream(file, type)) {
            return items.toList();
        }
    }
}
