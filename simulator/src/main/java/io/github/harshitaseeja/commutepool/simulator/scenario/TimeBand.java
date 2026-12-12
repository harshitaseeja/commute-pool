package io.github.harshitaseeja.commutepool.simulator.scenario;

import java.time.LocalTime;
import java.util.Objects;

/**
 * Departure times in local (IST) time: normally distributed around {@code mean}, redrawn until
 * they fall inside {@code [earliest, latest]}.
 */
public record TimeBand(LocalTime mean, int sdMinutes, LocalTime earliest, LocalTime latest) {

    public TimeBand {
        Objects.requireNonNull(mean, "mean");
        Objects.requireNonNull(earliest, "earliest");
        Objects.requireNonNull(latest, "latest");
        if (sdMinutes <= 0 || !earliest.isBefore(latest) || mean.isBefore(earliest) || mean.isAfter(latest)) {
            throw new IllegalArgumentException("time band needs earliest < mean < latest and a positive spread");
        }
    }
}
