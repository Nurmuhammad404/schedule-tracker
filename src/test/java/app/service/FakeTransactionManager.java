package app.service;

import app.repository.TransactionManager;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Runs work directly, tracking nesting so after-commit actions behave like the JDBC implementation.
 * It cannot roll back the in-memory fakes; tests use it to check event timing, not data rollback.
 */
public final class FakeTransactionManager implements TransactionManager {

    private final List<Runnable> pending = new ArrayList<>();
    private int depth;
    public int commits;
    public int rollbacks;

    public boolean active() {
        return depth > 0;
    }

    @Override
    public <T> T inTransaction(Supplier<T> work) {
        depth++;
        boolean succeeded = false;
        try {
            T result = work.get();
            succeeded = true;
            return result;
        } finally {
            if (--depth == 0) {
                List<Runnable> actions = List.copyOf(pending);
                pending.clear();
                if (succeeded) {
                    commits++;
                    actions.forEach(Runnable::run);
                } else {
                    rollbacks++;
                }
            }
        }
    }

    @Override
    public <T> T readOnly(Supplier<T> work) {
        return inTransaction(work);
    }

    @Override
    public void afterCommit(Runnable action) {
        if (depth == 0) {
            action.run();
        } else {
            pending.add(action);
        }
    }
}
