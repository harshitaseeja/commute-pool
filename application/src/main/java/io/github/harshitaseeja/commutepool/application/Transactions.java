package io.github.harshitaseeja.commutepool.application;

import java.util.function.Supplier;

/**
 * Port: run work in one database transaction. Everything {@code work} does through other ports
 * commits together or not at all, and locks taken inside it are held until it returns.
 *
 * <p>An explicit call instead of an annotation, so the transaction boundary is visible where the
 * use case is written (ADR-0004).
 */
@FunctionalInterface
public interface Transactions {

    <T> T inTransaction(Supplier<T> work);
}
