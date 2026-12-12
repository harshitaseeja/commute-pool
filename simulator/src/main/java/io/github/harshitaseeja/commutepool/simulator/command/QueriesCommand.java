package io.github.harshitaseeja.commutepool.simulator.command;

import io.github.harshitaseeja.commutepool.simulator.files.JsonLines;
import io.github.harshitaseeja.commutepool.simulator.sampling.Planner;
import io.github.harshitaseeja.commutepool.simulator.sampling.RiderSearch;
import io.github.harshitaseeja.commutepool.simulator.scenario.Scenario;
import org.springframework.boot.ApplicationArguments;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * {@code queries [--out=FILE]}: samples the scenario's rider searches for a load test to replay. The
 * day is chosen by the load test, so only local leave times are written.
 */
public final class QueriesCommand implements Command {

    /** One line of a queries file, in the shape the k6 script reads. */
    record Query(double fromLat, double fromLon, double toLat, double toLon, String leave, String home, String hub) {
        static Query of(RiderSearch s) {
            return new Query(s.from().lat(), s.from().lon(), s.to().lat(), s.to().lon(), s.leave().toString(), s.home(),
                    s.hub());
        }
    }

    private final Scenario scenario;
    private final JsonLines files;

    public QueriesCommand(Scenario scenario, JsonLines files) {
        this.scenario = scenario;
        this.files = files;
    }

    @Override
    public String name() {
        return "queries";
    }

    @Override
    public Set<String> options() {
        return Set.of("out");
    }

    @Override
    public void run(ApplicationArguments args) {
        Path out = Path.of(Command.option(args, "out", "data/queries/" + scenario.name() + ".jsonl"));
        List<Query> queries = Planner.riderSearches(scenario).stream().map(Query::of).toList();
        files.write(out, queries);
        System.out.printf("queries: %d rider searches -> %s%n", queries.size(), out);
    }
}
