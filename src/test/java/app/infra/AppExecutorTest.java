package app.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class AppExecutorTest {

    @Test
    void writesRunOneAtATimeInSubmissionOrder() {
        List<Integer> order = new CopyOnWriteArrayList<>();
        List<String> threads = new CopyOnWriteArrayList<>();
        try (AppExecutor executor = new AppExecutor(4)) {
            CompletableFuture<?>[] futures = IntStream.range(0, 200)
                    .mapToObj(i -> executor.write(() -> {
                        order.add(i);
                        threads.add(Thread.currentThread().getName());
                    }))
                    .toArray(CompletableFuture[]::new);
            CompletableFuture.allOf(futures).join();
        }

        assertThat(order).isEqualTo(IntStream.range(0, 200).boxed().toList());
        assertThat(threads).containsOnly("app-write-1");
    }

    @Test
    void readsRunOffTheCallingThreadAndReturnValues() throws Exception {
        try (AppExecutor executor = new AppExecutor(2)) {
            String thread = executor.read(() -> Thread.currentThread().getName()).get();

            assertThat(thread).startsWith("app-read-");
        }
    }

    @Test
    void failuresCompleteTheFutureExceptionally() {
        try (AppExecutor executor = new AppExecutor(1)) {
            CompletableFuture<Object> failed = executor.write(() -> {
                throw new IllegalStateException("boom");
            });

            assertThatThrownBy(failed::get).isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void closeDrainsQueuedWrites() {
        List<Integer> done = new CopyOnWriteArrayList<>();
        AppExecutor executor = new AppExecutor(1);
        for (int i = 0; i < 50; i++) {
            int n = i;
            executor.write(() -> {
                Thread.onSpinWait();
                done.add(n);
            });
        }

        executor.close();

        assertThat(done).hasSize(50);
    }
}
