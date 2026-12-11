package io.github.harshitaseeja.commutepool.common;

/**
 * Argument checks used across the domain.
 *
 * <p>Written as {@code !(value >= min)} rather than {@code value < min} on purpose: every
 * comparison with {@code NaN} is false, so the negated form rejects {@code NaN} too.
 */
public final class Checks {

    private Checks() {
    }

    /** {@code value}, if it is a finite number at least {@code min}; otherwise throws. */
    public static double finiteAtLeast(double value, double min, String name) {
        if (!(value >= min) || Double.isInfinite(value)) {
            throw new IllegalArgumentException(name + " must be finite and >= " + min + ": " + value);
        }
        return value;
    }

    /** {@code value}, if it is a finite number above zero; otherwise throws. */
    public static double finitePositive(double value, String name) {
        if (!(value > 0) || Double.isInfinite(value)) {
            throw new IllegalArgumentException(name + " must be finite and positive: " + value);
        }
        return value;
    }
}
