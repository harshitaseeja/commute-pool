package io.github.harshitaseeja.commutepool.simulator.command;

import org.springframework.boot.ApplicationArguments;

import java.util.List;
import java.util.Set;

/** One thing the simulator can do, picked by the first word on the command line. */
public interface Command {

    String name();

    /** The {@code --options} this command understands; any other is a typo and is refused. */
    Set<String> options();

    void run(ApplicationArguments args);

    /** The value of {@code --name=value}, or {@code fallback} when it isn't given. */
    static String option(ApplicationArguments args, String name, String fallback) {
        List<String> values = args.getOptionValues(name);
        return values == null || values.isEmpty() ? fallback : values.getFirst();
    }

    /** Refuses options this command doesn't know. Spring's own ({@code --spring.*}) are allowed. */
    static void rejectUnknownOptions(Command command, ApplicationArguments args) {
        List<String> unknown = args.getOptionNames().stream()
                .filter(o -> !o.startsWith("spring.") && !command.options().contains(o))
                .sorted().toList();
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException(command.name() + " doesn't take " + unknown + "; it takes " + command.options());
        }
    }
}
