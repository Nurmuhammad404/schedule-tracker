package app.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.Test;

class EventBusTest {

    private final EventBus bus = new EventBus();

    @Test
    void deliversByTypeIncludingSupertypes() {
        List<Object> all = new ArrayList<>();
        List<DataChanged> data = new ArrayList<>();
        List<DataChanged.Tasks> tasks = new ArrayList<>();
        bus.subscribe(Object.class, all::add);
        bus.subscribe(DataChanged.class, data::add);
        bus.subscribe(DataChanged.Tasks.class, tasks::add);

        bus.publish(DataChanged.TASKS);
        bus.publish(DataChanged.COMPLETIONS);
        bus.publish("unrelated");

        assertThat(all).hasSize(3);
        assertThat(data).containsExactly(DataChanged.TASKS, DataChanged.COMPLETIONS);
        assertThat(tasks).containsExactly(DataChanged.TASKS);
    }

    @Test
    void closedSubscriptionStopsDeliveryEvenForIdenticalHandlers() {
        List<Object> received = new ArrayList<>();
        java.util.function.Consumer<Object> handler = received::add;
        EventBus.Subscription first = bus.subscribe(Object.class, handler);
        bus.subscribe(Object.class, handler);

        first.close();
        bus.publish("x");

        assertThat(received).containsExactly("x");
    }

    @Test
    void handlerRunsOnItsExecutorAndFailuresDoNotReachPublisher() {
        List<Runnable> queued = new ArrayList<>();
        Executor deferred = queued::add;
        List<Object> received = new ArrayList<>();
        bus.subscribe(Object.class, deferred, received::add);
        bus.subscribe(Object.class, e -> {
            throw new IllegalStateException("broken view");
        });

        bus.publish("x");

        assertThat(received).isEmpty();
        queued.forEach(Runnable::run);
        assertThat(received).containsExactly("x");
    }
}
