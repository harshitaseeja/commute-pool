package io.github.harshitaseeja.commutepool.simulator.command;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.function.Function;

/**
 * Applies a slow function (an HTTP call) to many items on virtual threads, at most
 * {@code parallelism} at once, and returns the results in input order, so output files stay
 * deterministic however the calls interleave. The first failure stops the rest.
 */
final class Parallel {

    private Parallel() {
    }

    static <T, R> List<R> map(List<T> items, int parallelism, Function<T, R> work) {
        Semaphore permits = new Semaphore(parallelism);
        ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
        try {
            List<Future<R>> futures = new ArrayList<>(items.size());
            for (T item : items) {
                futures.add(pool.submit(() -> {
                    permits.acquire();
                    try {
                        return work.apply(item);
                    } finally {
                        permits.release();
                    }
                }));
            }
            List<R> results = new ArrayList<>(items.size());
            for (Future<R> f : futures) {
                results.add(f.get());
            }
            return results;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause().getMessage(), e.getCause());
        } finally {
            pool.shutdownNow(); // on failure: interrupt the calls still queued instead of waiting for all of them
            pool.close();
        }
    }
}
