package app.infra;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Where view models send work that must not run on the FX thread. */
public interface Background {

    <T> CompletableFuture<T> read(Supplier<T> work);

    CompletableFuture<Void> read(Runnable work);

    /** Writes complete in submission order. */
    <T> CompletableFuture<T> write(Supplier<T> work);

    CompletableFuture<Void> write(Runnable work);
}
