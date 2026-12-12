package io.github.harshitaseeja.commutepool.simulator.command;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParallelTest {

    @Test
    void resultsComeBackInInputOrderWhateverOrderTheyFinishIn() {
        List<Integer> items = IntStream.range(0, 200).boxed().toList();

        List<Integer> doubled = Parallel.map(items, 32, i -> {
            sleep(ThreadLocalRandom.current().nextInt(5));
            return i * 2;
        });

        assertThat(doubled).isEqualTo(items.stream().map(i -> i * 2).toList());
    }

    @Test
    void neverRunsMoreThanTheParallelismAtOnce() {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();

        Parallel.map(IntStream.range(0, 100).boxed().toList(), 4, i -> {
            most.accumulateAndGet(running.incrementAndGet(), Math::max);
            sleep(2);
            running.decrementAndGet();
            return i;
        });

        assertThat(most.get()).isLessThanOrEqualTo(4);
    }

    @Test
    void aFailureStopsTheRestInsteadOfRunningThemAll() {
        AtomicInteger started = new AtomicInteger();

        assertThatThrownBy(() -> Parallel.map(IntStream.range(0, 10_000).boxed().toList(), 2, i -> {
            started.incrementAndGet();
            if (i == 0) {
                throw new IllegalStateException("GraphHopper is down");
            }
            sleep(5);
            return i;
        })).hasMessageContaining("GraphHopper is down");

        assertThat(started.get()).isLessThan(100);
    }

    private static void sleep(int millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
