package io.github.harshitaseeja.commutepool.simulator.sampling;

import io.github.harshitaseeja.commutepool.simulator.scenario.Place;
import io.github.harshitaseeja.commutepool.simulator.scenario.TimeBand;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.function.ToDoubleFunction;

/**
 * Seeded random draws for the simulator. Everything that could differ between machines is
 * avoided: trigonometry and logarithms use {@link StrictMath} (bit-for-bit the same everywhere),
 * normal draws use our own Box–Muller rather than the JDK's, and coordinates are rounded to 6
 * decimals (~11 cm). {@link SplittableRandom} has been stable across JDK releases but its
 * algorithm is not promised by the spec, so files record the scenario and seed, not just the data.
 */
final class Sampler {

    /** Metres per degree of latitude (and of longitude at the equator). */
    private static final double METERS_PER_DEGREE = 111_195;

    private final SplittableRandom random;

    Sampler(long seed) {
        this.random = new SplittableRandom(seed);
    }

    /** A place, picked with probability proportional to its weight. */
    Place place(List<Place> places) {
        return weighted(places, Place::weight);
    }

    /** Seats offered, picked by the scenario's weights (iterated in key order, so stable). */
    int seats(Map<Integer, Double> weights) {
        List<Map.Entry<Integer, Double>> entries = weights.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList();
        return weighted(entries, Map.Entry::getValue).getKey();
    }

    /** A point uniformly spread over the disc around the place (the square root keeps the centre from crowding). */
    Point pointNear(Place place) {
        double r = place.radiusMeters() * StrictMath.sqrt(random.nextDouble());
        double angle = 2 * StrictMath.PI * random.nextDouble();
        double dLat = r * StrictMath.cos(angle) / METERS_PER_DEGREE;
        double dLon = r * StrictMath.sin(angle) / (METERS_PER_DEGREE * StrictMath.cos(StrictMath.toRadians(place.lat())));
        return new Point(round6(place.lat() + dLat), round6(place.lon() + dLon));
    }

    /** A time from the band's normal distribution, redrawn until inside it, to the minute. */
    LocalTime time(TimeBand band) {
        int mean = band.mean().toSecondOfDay() / 60;
        int earliest = band.earliest().toSecondOfDay() / 60;
        int latest = band.latest().toSecondOfDay() / 60;
        while (true) {
            long minute = Math.round(mean + standardNormal() * band.sdMinutes());
            if (minute >= earliest && minute <= latest) {
                return LocalTime.ofSecondOfDay(minute * 60);
            }
        }
    }

    /** One draw from N(0, 1) by Box–Muller; 1 − u keeps the logarithm away from 0. */
    private double standardNormal() {
        double u = 1 - random.nextDouble();
        double v = random.nextDouble();
        return StrictMath.sqrt(-2 * StrictMath.log(u)) * StrictMath.cos(2 * StrictMath.PI * v);
    }

    private static double round6(double degrees) {
        return Math.round(degrees * 1e6) / 1e6;
    }

    boolean chance(double probability) {
        return random.nextDouble() < probability;
    }

    private <T> T weighted(List<T> items, ToDoubleFunction<T> weight) {
        double total = items.stream().mapToDouble(weight).sum();
        double pick = random.nextDouble() * total;
        for (T item : items) {
            pick -= weight.applyAsDouble(item);
            if (pick < 0) {
                return item;
            }
        }
        return items.getLast();
    }
}
