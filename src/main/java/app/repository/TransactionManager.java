package app.repository;

import java.util.function.Supplier;

/**
 * Runs work in a database transaction. Repository calls made inside {@code work} on the same thread
 * join it; calls made outside any transaction each run in a transaction of their own. Nested calls
 * join the outermost transaction, so any exception rolls back everything.
 */
public interface TransactionManager {

    <T> T inTransaction(Supplier<T> work);

    default void runInTransaction(Runnable work) {
        inTransaction(() -> {
            work.run();
            return null;
        });
    }

    /** A consistent snapshot for multi-query reads; it never takes the write lock. Writes inside it fail. */
    <T> T readOnly(Supplier<T> work);

    /**
     * Runs {@code action} once the outermost transaction on this thread commits, and drops it on
     * rollback. Runs immediately when no transaction is active. Used to publish change events only
     * for data that is actually visible to other connections.
     */
    void afterCommit(Runnable action);
}
