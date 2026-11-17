package app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import app.infra.Background;
import app.service.DataChanged;
import app.service.EventBus;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class ViewModelTest {

    /** Holds reads until the test completes them, to control completion order. */
    private static final class ManualBackground implements Background {
        final List<CompletableFuture<Object>> pending = new ArrayList<>();
        final List<Supplier<?>> queries = new ArrayList<>();

        @Override
        @SuppressWarnings("unchecked")
        public <T> CompletableFuture<T> read(Supplier<T> work) {
            CompletableFuture<Object> future = new CompletableFuture<>();
            pending.add(future);
            queries.add(work);
            return (CompletableFuture<T>) future;
        }

        @Override
        public CompletableFuture<Void> read(Runnable work) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> CompletableFuture<T> write(Supplier<T> work) {
            return CompletableFuture.completedFuture(work.get());
        }

        @Override
        public CompletableFuture<Void> write(Runnable work) {
            work.run();
            return CompletableFuture.completedFuture(null);
        }

        void complete(int index) {
            pending.get(index).complete(queries.get(index).get());
        }
    }

    private static final class CounterViewModel extends ViewModel {
        final List<Integer> applied = new ArrayList<>();
        int nextValue;

        CounterViewModel(UiSupport ui) {
            super(ui);
            refreshOn(DataChanged.class);
        }

        @Override
        protected void refresh() {
            int value = ++nextValue;
            load(() -> value, applied::add);
        }
    }

    private final EventBus bus = new EventBus();
    private final ErrorReporter errors = new ErrorReporter();

    @Test
    void onlyTheLatestLoadIsApplied() {
        ManualBackground background = new ManualBackground();
        CounterViewModel vm = new CounterViewModel(new UiSupport(background, Runnable::run, bus, errors));
        vm.activate();
        bus.publish(DataChanged.TASKS);

        background.complete(1);
        background.complete(0);

        assertThat(vm.applied).containsExactly(2);
        assertThat(vm.loadingProperty().get()).isFalse();
    }

    @Test
    void inactiveScreensOnlyRefreshWhenActivatedAgain() {
        app.testing.DirectBackground background = new app.testing.DirectBackground();
        CounterViewModel vm = new CounterViewModel(new UiSupport(background, Runnable::run, bus, errors));

        bus.publish(DataChanged.TASKS);
        assertThat(vm.applied).isEmpty();

        vm.activate();
        vm.activate();
        assertThat(vm.applied).containsExactly(1);

        vm.deactivate();
        bus.publish(DataChanged.TASKS);
        bus.publish(DataChanged.COMPLETIONS);
        assertThat(vm.applied).containsExactly(1);

        vm.activate();
        assertThat(vm.applied).containsExactly(1, 2);
    }

    @Test
    void closedViewModelStopsListening() {
        CounterViewModel vm = new CounterViewModel(new UiSupport(new app.testing.DirectBackground(), Runnable::run, bus, errors));
        vm.activate();

        vm.close();
        bus.publish(DataChanged.TASKS);

        assertThat(vm.applied).containsExactly(1);
    }

    @Test
    void failedLoadIsReportedAndLeavesScreenStale() {
        app.testing.DirectBackground background = new app.testing.DirectBackground();
        ViewModel vm = new ViewModel(new UiSupport(background, Runnable::run, bus, errors)) {
            int attempts;

            @Override
            protected void refresh() {
                attempts++;
                load(() -> {
                    if (attempts == 1) {
                        throw new IllegalArgumentException("disk on fire");
                    }
                    return attempts;
                }, value -> { });
            }
        };

        vm.activate();
        assertThat(errors.messageProperty().get()).isEqualTo("disk on fire");

        vm.deactivate();
        vm.activate();
        assertThat(background.reads).isEqualTo(2);
    }
}
