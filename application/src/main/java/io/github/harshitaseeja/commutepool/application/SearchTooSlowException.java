package io.github.harshitaseeja.commutepool.application;

import java.time.Duration;

/**
 * A search ran past its time budget and gave up rather than keep working for a rider who has
 * likely stopped waiting (experiment 002, ADR-0008). Retrying shortly is the answer: the result
 * would have been exact, so a partial list is never returned instead.
 */
public final class SearchTooSlowException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public SearchTooSlowException(Duration budget, int tripsLoaded) {
        super("search gave up after " + budget.toMillis() + " ms, with " + tripsLoaded + " trips loaded");
    }
}
