package app.infra;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Background execution for all database and long-running work, keeping it off the FX thread.
 * <p>
 * Writes run on a single thread so user actions (and their undo/redo) apply in submission order and
 * never contend for SQLite's write lock. Reads run on a small pool. Platform threads are used
 * deliberately: sqlite-jdbc synchronizes around native calls, which would pin virtual threads.
 * Callers hop back to the FX thread with {@code whenCompleteAsync(handler, Platform::runLater)}.
 */
public final class AppExecutor implements Background, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(AppExecutor.class);
    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(5);

    private final ExecutorService reads;
    private final ExecutorService writes;

    public AppExecutor(int readThreads) {
        this.reads = Executors.newFixedThreadPool(readThreads, threads("app-read"));
        this.writes = Executors.newSingleThreadExecutor(threads("app-write"));
    }

    @Override
    public <T> CompletableFuture<T> read(Supplier<T> work) {
        return logFailures(CompletableFuture.supplyAsync(work, reads), "read");
    }

    @Override
    public CompletableFuture<Void> read(Runnable work) {
        return logFailures(CompletableFuture.runAsync(work, reads), "read");
    }

    @Override
    public <T> CompletableFuture<T> write(Supplier<T> work) {
        return logFailures(CompletableFuture.supplyAsync(work, writes), "write");
    }

    @Override
    public CompletableFuture<Void> write(Runnable work) {
        return logFailures(CompletableFuture.runAsync(work, writes), "write");
    }

    /** Finishes queued writes (so no user action is lost on quit) and stops both pools. */
    @Override
    public void close() {
        writes.shutdown();
        reads.shutdown();
        try {
            if (!writes.awaitTermination(SHUTDOWN_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                log.warn("Pending writes did not finish within {}", SHUTDOWN_TIMEOUT);
            }
            if (!reads.awaitTermination(SHUTDOWN_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                reads.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            writes.shutdownNow();
            reads.shutdownNow();
        }
    }

    private static <T> CompletableFuture<T> logFailures(CompletableFuture<T> future, String kind) {
        future.whenComplete((ignored, failure) -> {
            if (failure != null) {
                log.warn("Background {} failed", kind, failure);
            }
        });
        return future;
    }

    private static ThreadFactory threads(String prefix) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}
