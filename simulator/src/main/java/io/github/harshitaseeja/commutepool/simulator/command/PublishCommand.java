package io.github.harshitaseeja.commutepool.simulator.command;

import io.github.harshitaseeja.commutepool.simulator.SimulatorProperties;
import io.github.harshitaseeja.commutepool.simulator.files.JsonLines;
import io.github.harshitaseeja.commutepool.simulator.files.RouteRecord;
import io.github.harshitaseeja.commutepool.simulator.publish.TripPublisher;
import io.github.harshitaseeja.commutepool.simulator.scenario.Scenario;
import org.springframework.boot.ApplicationArguments;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * {@code publish [--in=FILE] [--day=YYYY-MM-DD]}: publishes every trip in the scenario's routes
 * file through the API on the given day (default: tomorrow in Bengaluru). Publishing twice on a
 * day is a harmless retry (200 instead of 201); publishing on another day makes new trips.
 * Fails (non-zero exit) if any trip got another status.
 */
public final class PublishCommand implements Command {

    static final ZoneId BENGALURU = ZoneId.of("Asia/Kolkata");

    /** Trips read and published per batch, so a Tier B file never sits in memory whole. */
    static final int BATCH = 2_000;

    private final Scenario scenario;
    private final JsonLines files;
    private final TripPublisher publisher;
    private final SimulatorProperties properties;

    public PublishCommand(Scenario scenario, JsonLines files, TripPublisher publisher, SimulatorProperties properties) {
        this.scenario = scenario;
        this.files = files;
        this.publisher = publisher;
        this.properties = properties;
    }

    @Override
    public String name() {
        return "publish";
    }

    @Override
    public Set<String> options() {
        return Set.of("in", "day");
    }

    @Override
    public void run(ApplicationArguments args) {
        Path in = Path.of(Command.option(args, "in", "data/routes/" + scenario.name() + ".jsonl"));
        LocalDate day = LocalDate.parse(Command.option(args, "day", LocalDate.now(BENGALURU).plusDays(1).toString()));
        long started = System.nanoTime();
        Map<Integer, Long> statuses = new TreeMap<>();
        try (Stream<RouteRecord> trips = files.stream(in, RouteRecord.class)) {
            Iterator<RouteRecord> it = trips.iterator();
            while (it.hasNext()) {
                publishBatch(next(it), day).forEach(s -> statuses.merge(s, 1L, Long::sum));
            }
        }
        report(in, day, statuses, (System.nanoTime() - started) / 1e9);
    }

    private List<Integer> publishBatch(List<RouteRecord> batch, LocalDate day) {
        return Parallel.map(batch, properties.parallelism(), t -> publisher.publish(t, day, BENGALURU));
    }

    private static List<RouteRecord> next(Iterator<RouteRecord> it) {
        List<RouteRecord> batch = new ArrayList<>(BATCH);
        while (it.hasNext() && batch.size() < BATCH) {
            batch.add(it.next());
        }
        return batch;
    }

    private static void report(Path in, LocalDate day, Map<Integer, Long> statuses, double seconds) {
        long total = statuses.values().stream().mapToLong(Long::longValue).sum();
        System.out.printf("publish: %d trips from %s on %s in %.1f s (%.0f/s), HTTP statuses %s%n", total, in, day,
                seconds, total / seconds, statuses);
        long failed = statuses.entrySet().stream().filter(e -> e.getKey() != 200 && e.getKey() != 201)
                .mapToLong(Map.Entry::getValue).sum();
        if (failed > 0) {
            throw new IllegalStateException(failed + " trips were not published; see the statuses above");
        }
    }
}
