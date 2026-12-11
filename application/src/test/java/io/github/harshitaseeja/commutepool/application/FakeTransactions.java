package io.github.harshitaseeja.commutepool.application;

import java.util.function.Supplier;

/** Runs work directly and remembers whether we are inside a transaction, and how many ran. */
final class FakeTransactions implements Transactions {

    boolean inside;
    int count;

    @Override
    public <T> T inTransaction(Supplier<T> work) {
        count++;
        inside = true;
        try {
            return work.get();
        } finally {
            inside = false;
        }
    }
}
