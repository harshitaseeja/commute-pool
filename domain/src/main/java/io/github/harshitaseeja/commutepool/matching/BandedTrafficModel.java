package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.common.Checks;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A traffic factor per time-of-day band in a city's local time, e.g. ×1.8 from 08:00 to 11:00 in
 * Bengaluru. Times outside every band use {@code defaultFactor}. Bands may not overlap, and a band
 * may cross midnight (22:00 to 02:00).
 *
 * <p>The real numbers are measured, not guessed (framing §8.2); this class only applies them.
 */
public final class BandedTrafficModel implements TrafficModel {

    private static final int SECONDS_PER_DAY = 24 * 60 * 60;

    /** One band: departures from {@code from} (inclusive) to {@code to} (exclusive), local time. */
    public record Band(LocalTime from, LocalTime to, double factor) {
        public Band {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            if (from.equals(to)) {
                throw new IllegalArgumentException("band must not be empty: " + from + " .. " + to);
            }
            requireTrafficFactor(factor, "factor");
        }

        boolean crossesMidnight() {
            return to.isBefore(from);
        }

        boolean contains(LocalTime t) {
            return crossesMidnight()
                    ? !t.isBefore(from) || t.isBefore(to)
                    : !t.isBefore(from) && t.isBefore(to);
        }

        /** The band as one or two ranges of seconds within a day. */
        List<SecondsOfDay> secondsOfDay() {
            int start = from.toSecondOfDay();
            int end = to.toSecondOfDay();
            return crossesMidnight()
                    ? List.of(new SecondsOfDay(start, SECONDS_PER_DAY), new SecondsOfDay(0, end))
                    : List.of(new SecondsOfDay(start, end));
        }
    }

    /** Seconds since local midnight, {@code [start, end)}. */
    private record SecondsOfDay(int start, int end) {
        boolean overlaps(SecondsOfDay other) {
            return start < other.end && other.start < end;
        }
    }

    private final ZoneId zone;
    private final List<Band> bands;
    private final double defaultFactor;

    public BandedTrafficModel(ZoneId zone, List<Band> bands, double defaultFactor) {
        this.zone = Objects.requireNonNull(zone, "zone");
        this.bands = List.copyOf(bands);
        this.defaultFactor = requireTrafficFactor(defaultFactor, "default factor");
        rejectOverlaps(this.bands);
    }

    @Override
    public double factorFor(Instant departure) {
        LocalTime local = departure.atZone(zone).toLocalTime();
        return bands.stream()
                .filter(band -> band.contains(local))
                .findFirst()
                .map(Band::factor)
                .orElse(defaultFactor);
    }

    private static double requireTrafficFactor(double factor, String name) {
        Checks.finiteAtLeast(factor, 1, name);
        if (factor > MAX_FACTOR) {
            throw new IllegalArgumentException(name + " above " + MAX_FACTOR + ": " + factor);
        }
        return factor;
    }

    private static void rejectOverlaps(List<Band> bands) {
        List<SecondsOfDay> seen = new ArrayList<>();
        for (Band band : bands) {
            List<SecondsOfDay> ranges = band.secondsOfDay();
            if (ranges.stream().anyMatch(r -> seen.stream().anyMatch(r::overlaps))) {
                throw new IllegalArgumentException("traffic bands overlap at " + band);
            }
            seen.addAll(ranges);
        }
    }
}
