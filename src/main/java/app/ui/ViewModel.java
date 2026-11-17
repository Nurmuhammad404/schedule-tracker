package app.ui;

import app.service.EventBus;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;

/**
 * Base for screen view models. Properties are touched only on the FX thread; queries and commands
 * run on {@link UiSupport#background()} and their results are applied back on the FX thread.
 * <p>
 * A screen refreshes when it becomes active and, while active, whenever an event it listens to
 * arrives. Inactive screens only mark themselves stale, so hidden screens cost nothing.
 */
public abstract class ViewModel implements AutoCloseable {

    protected final UiSupport ui;
    private final List<EventBus.Subscription> subscriptions = new ArrayList<>();
    // No bean reference: passing `this` from an abstract class's initializer would leak a half-built object.
    private final ReadOnlyBooleanWrapper loading = new ReadOnlyBooleanWrapper();
    private boolean active;
    private boolean stale = true;
    private long generation;

    protected ViewModel(UiSupport ui) {
        this.ui = ui;
    }

    public final void activate() {
        active = true;
        if (stale) {
            refresh();
        }
    }

    public final void deactivate() {
        active = false;
    }

    public final boolean isActive() {
        return active;
    }

    public ReadOnlyBooleanProperty loadingProperty() {
        return loading.getReadOnlyProperty();
    }

    /** Re-queries everything the screen shows, normally via one {@link #load} call. */
    protected void refresh() {
    }

    /** Refresh (or mark stale, if hidden) whenever an event of one of these types is published. */
    protected final void refreshOn(Class<?>... eventTypes) {
        for (Class<?> type : eventTypes) {
            on(type, event -> invalidate());
        }
    }

    protected final void invalidate() {
        stale = true;
        if (active) {
            refresh();
        }
    }

    protected final <E> void on(Class<E> type, Consumer<? super E> handler) {
        subscriptions.add(ui.bus().subscribe(type, ui.fx(), handler));
    }

    /**
     * Runs {@code query} in the background and applies its result on the FX thread. Only the latest
     * load is applied: a slower, older query finishing afterwards is discarded.
     */
    protected final <T> void load(Supplier<T> query, Consumer<? super T> apply) {
        long token = ++generation;
        stale = false;
        loading.set(true);
        ui.background().read(query).whenCompleteAsync((result, failure) -> {
            if (token != generation) {
                return;
            }
            loading.set(false);
            if (failure != null) {
                stale = true;
                ui.errors().report(failure);
            } else {
                apply.accept(result);
            }
        }, ui.fx());
    }

    /** Runs a write in the background; failures are reported. The returned stage completes on the FX thread. */
    protected final <T> CompletableFuture<T> perform(Supplier<T> command) {
        return perform(command, failure -> false);
    }

    /**
     * Like {@link #perform(Supplier)}, but {@code handled} sees the unwrapped failure first (on the FX
     * thread) and returns true when it has shown it inline, e.g. as a field validation message.
     */
    protected final <T> CompletableFuture<T> perform(Supplier<T> command, Predicate<Throwable> handled) {
        return ui.background().write(command).whenCompleteAsync((result, failure) -> {
            if (failure != null && !handled.test(ErrorReporter.unwrap(failure))) {
                ui.errors().report(failure);
            }
        }, ui.fx());
    }

    protected final CompletableFuture<Void> perform(Runnable command) {
        return perform(() -> {
            command.run();
            return null;
        });
    }

    @Override
    public void close() {
        subscriptions.forEach(EventBus.Subscription::close);
        subscriptions.clear();
    }
}
