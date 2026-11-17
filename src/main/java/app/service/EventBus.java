package app.service;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Minimal type-based publish/subscribe. Subscribers receive events assignable to the subscribed type
 * on the executor they chose; UI code passes {@code Platform::runLater}. Handler failures are logged
 * and never reach the publisher.
 */
public final class EventBus {

    private static final Logger log = LoggerFactory.getLogger(EventBus.class);

    @FunctionalInterface
    public interface Subscription extends AutoCloseable {
        @Override
        void close();
    }

    private final List<Registration<?>> registrations = new CopyOnWriteArrayList<>();

    /** Delivers on the publishing thread. */
    public <E> Subscription subscribe(Class<E> type, Consumer<? super E> handler) {
        return subscribe(type, Runnable::run, handler);
    }

    public <E> Subscription subscribe(Class<E> type, Executor executor, Consumer<? super E> handler) {
        Registration<E> registration = new Registration<>(
                Objects.requireNonNull(type, "type"),
                Objects.requireNonNull(executor, "executor"),
                Objects.requireNonNull(handler, "handler"));
        registrations.add(registration);
        return () -> registrations.remove(registration);
    }

    public void publish(Object event) {
        Objects.requireNonNull(event, "event");
        for (Registration<?> registration : registrations) {
            registration.offer(event);
        }
    }

    // A class, not a record: removal must be by identity even if two registrations look equal.
    private static final class Registration<E> {
        private final Class<E> type;
        private final Executor executor;
        private final Consumer<? super E> handler;

        Registration(Class<E> type, Executor executor, Consumer<? super E> handler) {
            this.type = type;
            this.executor = executor;
            this.handler = handler;
        }

        void offer(Object event) {
            if (!type.isInstance(event)) {
                return;
            }
            E typed = type.cast(event);
            executor.execute(() -> {
                try {
                    handler.accept(typed);
                } catch (RuntimeException e) {
                    log.error("Event handler failed for {}", typed, e);
                }
            });
        }
    }
}
