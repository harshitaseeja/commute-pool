package io.github.harshitaseeja.commutepool.simulator.command;

import io.github.harshitaseeja.commutepool.simulator.SimulatorProperties;
import io.github.harshitaseeja.commutepool.simulator.files.JsonLines;
import io.github.harshitaseeja.commutepool.simulator.files.RouteRecord;
import io.github.harshitaseeja.commutepool.simulator.routing.GraphHopper;
import io.github.harshitaseeja.commutepool.simulator.sampling.PlannedTrip;
import io.github.harshitaseeja.commutepool.simulator.sampling.Planner;
import io.github.harshitaseeja.commutepool.simulator.scenario.Scenario;
import org.springframework.boot.ApplicationArguments;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * {@code routes [--out=FILE]}: plans the scenario's driver trips and routes each through
 * GraphHopper, writing one {@link RouteRecord} per line. Trips GraphHopper can't route, or that
 * take longer than the API accepts, are left out and counted; if more than
 * {@link #MAX_LEFT_OUT} of them are, something is wrong with the setup and the run fails.
 */
public final class RoutesCommand implements Command {

    /** The API refuses longer trips (PublishTrip.MAX_FREE_FLOW); checked here to fail early. */
    static final Duration MAX_FREE_FLOW = Duration.ofHours(2);

    static final double MAX_LEFT_OUT = 0.01;

    private final Scenario scenario;
    private final GraphHopper graphHopper;
    private final JsonLines files;
    private final SimulatorProperties properties;

    public RoutesCommand(Scenario scenario, GraphHopper graphHopper, JsonLines files, SimulatorProperties properties) {
        this.scenario = scenario;
        this.graphHopper = graphHopper;
        this.files = files;
        this.properties = properties;
    }

    @Override
    public String name() {
        return "routes";
    }

    @Override
    public Set<String> options() {
        return Set.of("out");
    }

    @Override
    public void run(ApplicationArguments args) {
        Path out = Path.of(Command.option(args, "out", "data/routes/" + scenario.name() + ".jsonl"));
        List<PlannedTrip> planned = Planner.trips(scenario);
        long started = System.nanoTime();
        List<RouteRecord> routed = Parallel.map(planned, properties.parallelism(), this::route).stream()
                .flatMap(Optional::stream)
                .toList();
        files.write(out, routed);
        int leftOut = planned.size() - routed.size();
        System.out.printf("routes: %d planned, %d routed, %d left out, %.1f s -> %s%n", planned.size(), routed.size(),
                leftOut, (System.nanoTime() - started) / 1e9, out);
        if (leftOut > MAX_LEFT_OUT * planned.size()) {
            throw new IllegalStateException(leftOut + " of " + planned.size() + " trips couldn't be routed: check the scenario's places");
        }
    }

    private Optional<RouteRecord> route(PlannedTrip trip) {
        return graphHopper.route(trip.from(), trip.to())
                .filter(points -> points.size() >= 2)
                .map(points -> RouteRecord.of(trip, points))
                .filter(r -> r.durationSeconds() > 0 && r.durationSeconds() <= MAX_FREE_FLOW.toSeconds());
    }
}
