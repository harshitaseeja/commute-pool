package io.github.harshitaseeja.commutepool.simulator.command;

import io.github.harshitaseeja.commutepool.simulator.SimulatorProperties;
import io.github.harshitaseeja.commutepool.simulator.files.JsonLines;
import io.github.harshitaseeja.commutepool.simulator.files.RouteRecord;
import io.github.harshitaseeja.commutepool.simulator.live.LiveLoad;
import io.github.harshitaseeja.commutepool.simulator.scenario.Scenario;
import org.springframework.boot.ApplicationArguments;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * {@code live [--trips=N] [--watchers=W] [--interval=2s] [--duration=180s] [--speedup=1] [--out=FILE]
 * [--watch-url=URL]}:
 * load-tests the live path (experiment 004). Publishes, books and starts {@code trips} trips on
 * the scenario's real routes, opens {@code watchers} rider streams per trip, then has every
 * driver report every {@code interval} for {@code duration}. Prints and writes the numbers. With
 * {@code --watch-url}, riders watch on another server than drivers report to.
 */
public final class LiveCommand implements Command {

    private final Scenario scenario;
    private final JsonLines files;
    private final JsonMapper json;
    private final SimulatorProperties properties;

    public LiveCommand(Scenario scenario, JsonLines files, JsonMapper json, SimulatorProperties properties) {
        this.scenario = scenario;
        this.files = files;
        this.json = json;
        this.properties = properties;
    }

    @Override
    public String name() {
        return "live";
    }

    @Override
    public Set<String> options() {
        return Set.of("in", "trips", "watchers", "interval", "duration", "speedup", "out", "watch-url");
    }

    @Override
    public void run(ApplicationArguments args) {
        Path in = Path.of(Command.option(args, "in", "data/routes/" + scenario.name() + ".jsonl"));
        int trips = Integer.parseInt(Command.option(args, "trips", "1000"));
        LiveLoad.Plan plan = new LiveLoad.Plan(trips, Integer.parseInt(Command.option(args, "watchers", "1")),
                Duration.parse("PT" + Command.option(args, "interval", "2s")),
                Duration.parse("PT" + Command.option(args, "duration", "180s")),
                Double.parseDouble(Command.option(args, "speedup", "1")), properties.parallelism());
        try {
            List<RouteRecord> routes;
            try (Stream<RouteRecord> all = files.stream(in, RouteRecord.class)) {
                // Trips under 10 minutes have hardly a stop away from both doorsteps (300 m each).
                routes = all.filter(r -> r.durationSeconds() >= 600).limit(trips).toList();
            }
            String watchUrl = Command.option(args, "watch-url", properties.apiUrl());
            Map<String, Object> summary = new LiveLoad(properties.apiUrl(), watchUrl, json).run(plan, routes);
            String text = json.writerWithDefaultPrettyPrinter().writeValueAsString(summary);
            System.out.println(text);
            String out = Command.option(args, "out", "");
            if (!out.isEmpty()) {
                Files.writeString(Path.of(out), text);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        } catch (Exception e) {
            throw new IllegalStateException("live load failed: " + e.getMessage(), e);
        }
    }
}
