package io.github.harshitaseeja.commutepool.trip;

import java.util.Objects;
import java.util.random.RandomGenerator;

/**
 * The 4-digit code a rider tells the driver on boarding (framing §8.4). The driver entering it is
 * proof the rider got in, which settles no-show disputes. Kept as text so "0042" stays four digits.
 */
public record TripPin(String digits) {

    public TripPin {
        Objects.requireNonNull(digits, "digits");
        if (!digits.matches("[0-9]{4}")) {
            throw new IllegalArgumentException("a trip PIN is 4 digits");
        }
    }

    /** A fresh PIN. The caller passes a secure generator: a guessable PIN proves nothing. */
    public static TripPin random(RandomGenerator random) {
        return new TripPin("%04d".formatted(random.nextInt(10_000)));
    }

    /** Never print the digits: logs are read by people other than the rider. */
    @Override
    public String toString() {
        return "TripPin[****]";
    }
}
