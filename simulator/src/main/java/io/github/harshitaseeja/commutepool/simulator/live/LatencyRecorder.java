package io.github.harshitaseeja.commutepool.simulator.live;

import java.util.Arrays;

/** Latencies in microseconds, kept whole for exact percentiles (a few million at most). */
final class LatencyRecorder {

    private long[] values = new long[1 << 16];
    private int size;

    synchronized void record(long micros) {
        if (size == values.length) {
            values = Arrays.copyOf(values, size * 2);
        }
        values[size++] = micros;
    }

    synchronized int count() {
        return size;
    }

    /** {@code p} in 0..100, in milliseconds; NaN if nothing was recorded. */
    synchronized double percentileMillis(double p) {
        if (size == 0) {
            return Double.NaN;
        }
        long[] sorted = Arrays.copyOf(values, size);
        Arrays.sort(sorted);
        int index = (int) Math.min(size - 1, Math.max(0, Math.ceil(p / 100 * size) - 1));
        return sorted[index] / 1000.0;
    }
}
