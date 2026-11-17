package app.testing;

import app.infra.Background;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Runs background work inline so view-model tests are deterministic. */
public final class DirectBackground implements Background {

    public int reads;
    public int writes;

    @Override
    public <T> CompletableFuture<T> read(Supplier<T> work) {
        reads++;
        return run(work);
    }

    @Override
    public CompletableFuture<Void> read(Runnable work) {
        return read(() -> {
            work.run();
            return null;
        });
    }

    @Override
    public <T> CompletableFuture<T> write(Supplier<T> work) {
        writes++;
        return run(work);
    }

    @Override
    public CompletableFuture<Void> write(Runnable work) {
        return write(() -> {
            work.run();
            return null;
        });
    }

    private static <T> CompletableFuture<T> run(Supplier<T> work) {
        try {
            return CompletableFuture.completedFuture(work.get());
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }
}
