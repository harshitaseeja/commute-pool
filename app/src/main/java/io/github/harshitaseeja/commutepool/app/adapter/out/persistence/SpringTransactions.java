package io.github.harshitaseeja.commutepool.app.adapter.out.persistence;

import io.github.harshitaseeja.commutepool.application.Transactions;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * {@link Transactions} on Spring's {@link TransactionTemplate}: begins a database transaction,
 * runs the work, commits, or rolls back if it throws. JDBC calls made inside, on this thread, use
 * the same connection and so the same transaction.
 */
public final class SpringTransactions implements Transactions {

    private final TransactionTemplate template;

    public SpringTransactions(TransactionTemplate template) {
        this.template = Objects.requireNonNull(template, "template");
    }

    /**
     * @throws DataAccessResourceFailureException if no connection could be had to begin the
     *         transaction (pool exhausted or database down): the same type plain queries throw
     */
    @Override
    public <T> T inTransaction(Supplier<T> work) {
        try {
            return template.execute(status -> work.get());
        } catch (CannotCreateTransactionException e) {
            throw new DataAccessResourceFailureException("could not begin a transaction", e);
        }
    }
}
