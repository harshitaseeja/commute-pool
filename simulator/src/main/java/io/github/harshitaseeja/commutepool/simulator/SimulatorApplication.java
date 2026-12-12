package io.github.harshitaseeja.commutepool.simulator;

import io.github.harshitaseeja.commutepool.simulator.command.Command;
import io.github.harshitaseeja.commutepool.simulator.command.LiveCommand;
import io.github.harshitaseeja.commutepool.simulator.command.PublishCommand;
import io.github.harshitaseeja.commutepool.simulator.command.QueriesCommand;
import io.github.harshitaseeja.commutepool.simulator.command.RoutesCommand;
import io.github.harshitaseeja.commutepool.simulator.files.JsonLines;
import io.github.harshitaseeja.commutepool.simulator.publish.TripPublisher;
import io.github.harshitaseeja.commutepool.simulator.routing.GraphHopper;
import io.github.harshitaseeja.commutepool.simulator.scenario.Scenario;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

/**
 * Generates demo and load-test data through the public API (framing §10, ADR-0006). Run with a
 * scenario and a command, e.g.
 * <pre>
 *   simulator/sim.sh tier_a routes
 *   simulator/sim.sh tier_a publish --day=2026-12-14
 *   simulator/sim.sh tier_a queries
 *   simulator/sim.sh tier_b live --trips=6000 --interval=2s
 * </pre>
 */
@SpringBootApplication
@EnableConfigurationProperties({Scenario.class, SimulatorProperties.class})
public class SimulatorApplication {

    public static void main(String[] args) {
        SpringApplication.run(SimulatorApplication.class, args);
    }

    @Bean
    JsonLines jsonLines(JsonMapper json) {
        return new JsonLines(json);
    }

    @Bean
    GraphHopper graphHopper(RestClient.Builder http, SimulatorProperties p) {
        return new GraphHopper(http.clone().baseUrl(p.graphhopperUrl()).build());
    }

    @Bean
    TripPublisher tripPublisher(RestClient.Builder http, SimulatorProperties p) {
        RestClient.Builder api = http.clone().baseUrl(p.apiUrl());
        if (!p.adminToken().isEmpty()) {
            api.defaultHeader("X-Demo-Admin-Token", p.adminToken()); // the public demo is rider-only
        }
        return new TripPublisher(api.build());
    }

    @Bean
    List<Command> commands(Scenario scenario, GraphHopper graphHopper, JsonLines files, TripPublisher publisher,
                           JsonMapper json, SimulatorProperties properties) {
        return List.of(new RoutesCommand(scenario, graphHopper, files, properties),
                new PublishCommand(scenario, files, publisher, properties),
                new QueriesCommand(scenario, files),
                new LiveCommand(scenario, files, json, properties));
    }

    /** Runs the command named by the first plain (non --option) argument. */
    @Bean
    ApplicationRunner runCommand(List<Command> commands) {
        return args -> {
            String wanted = args.getNonOptionArgs().stream().findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("usage: <routes|publish|queries|live> [--option=value]"));
            Command command = commands.stream().filter(c -> c.name().equals(wanted)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("unknown command: " + wanted));
            Command.rejectUnknownOptions(command, args);
            command.run(args);
        };
    }
}
