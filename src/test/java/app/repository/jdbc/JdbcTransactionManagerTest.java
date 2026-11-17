package app.repository.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.CategoryDraft;
import app.infra.db.SqliteDataSourceFactory;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JdbcTransactionManagerTest {

    @TempDir
    Path dir;

    private TestDatabase db;

    @BeforeEach
    void setUp() {
        db = TestDatabase.in(dir);
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    private static CategoryDraft draft(String name) {
        return new CategoryDraft(name, "#336699", 0);
    }

    @Test
    void commitsOnSuccess() {
        db.tx.runInTransaction(() -> {
            db.categories.create(draft("A"));
            db.categories.create(draft("B"));
        });

        assertThat(db.count("categories")).isEqualTo(2);
    }

    @Test
    void rollsBackEverythingAndRethrowsOnException() {
        IllegalStateException failure = new IllegalStateException("boom");

        assertThatThrownBy(() -> db.tx.runInTransaction(() -> {
            db.categories.create(draft("A"));
            throw failure;
        })).isSameAs(failure);

        assertThat(db.count("categories")).isZero();
    }

    @Test
    void nestedTransactionsJoinTheOutermost() {
        assertThatThrownBy(() -> db.tx.runInTransaction(() -> {
            db.categories.create(draft("Outer"));
            db.tx.runInTransaction(() -> db.categories.create(draft("Inner")));
            throw new IllegalStateException("after inner committed?");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(db.count("categories")).isZero();
    }

    @Test
    void writingInsideReadOnlyTransactionFails() {
        assertThatThrownBy(() -> db.tx.readOnly(() -> db.categories.create(draft("A"))))
                .isInstanceOf(IllegalStateException.class);
        assertThat(db.count("categories")).isZero();
    }

    @Test
    void readOnlyTransactionSeesStableSnapshotWithoutBlockingWriters() {
        db.categories.create(draft("Before"));

        List<Integer> seen = db.tx.readOnly(() -> {
            int first = db.categories.findAll(true).size();
            // A writer on another thread commits while this read transaction is open.
            CompletableFuture.runAsync(() -> db.categories.create(draft("During"))).join();
            int second = db.categories.findAll(true).size();
            return List.of(first, second);
        });

        assertThat(seen).containsExactly(1, 1);
        assertThat(db.categories.findAll(true)).hasSize(2);
    }

    @Test
    void concurrentReadModifyWriteTransactionsAllSucceed() throws Exception {
        int threads = 8;
        int perThread = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                int thread = t;
                futures.add(pool.submit(() -> {
                    for (int i = 0; i < perThread; i++) {
                        int index = i;
                        db.tx.runInTransaction(() -> {
                            int existing = db.categories.findAll(true).size();
                            db.categories.create(new CategoryDraft("t" + thread + "-" + index, "#000000", existing));
                        });
                    }
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            pool.shutdown();
        }

        assertThat(db.count("categories")).isEqualTo((long) threads * perThread);
    }

    @Test
    void reusesConnectionsAndKeepsTheirSettings() {
        Connection first = db.tx.read(c -> c);
        Connection second = db.tx.read(c -> c);

        assertThat(second).isSameAs(first);
        db.tx.read(c -> {
            try (Statement s = c.createStatement()) {
                assertThat(pragma(s, "foreign_keys")).isEqualTo("1");
                assertThat(pragma(s, "journal_mode")).isEqualTo("wal");
                assertThat(pragma(s, "busy_timeout")).isEqualTo(String.valueOf(SqliteDataSourceFactory.BUSY_TIMEOUT_MILLIS));
            }
            return null;
        });
    }

    @Test
    void closedProviderRejectsNewTransactions() {
        db.close();

        assertThatThrownBy(() -> db.categories.findAll(true)).isInstanceOf(IllegalStateException.class);
    }

    private static String pragma(Statement s, String name) throws java.sql.SQLException {
        try (ResultSet rs = s.executeQuery("PRAGMA " + name)) {
            rs.next();
            return rs.getString(1);
        }
    }

    @Test
    void afterCommitRunsOnceAfterTheOutermostCommit() {
        List<Long> seenCounts = new ArrayList<>();

        db.tx.runInTransaction(() -> {
            db.categories.create(draft("A"));
            db.tx.runInTransaction(() -> db.tx.afterCommit(() -> seenCounts.add(countFromAnotherThread())));
            assertThat(seenCounts).isEmpty();
        });

        assertThat(seenCounts).containsExactly(1L);
    }

    @Test
    void afterCommitIsDroppedOnRollback() {
        List<String> ran = new ArrayList<>();

        assertThatThrownBy(() -> db.tx.runInTransaction(() -> {
            db.tx.afterCommit(() -> ran.add("x"));
            throw new IllegalStateException("abort");
        })).isInstanceOf(IllegalStateException.class);

        db.tx.runInTransaction(() -> { });
        assertThat(ran).isEmpty();
    }

    @Test
    void afterCommitOutsideTransactionRunsImmediately() {
        List<String> ran = new ArrayList<>();

        db.tx.afterCommit(() -> ran.add("x"));

        assertThat(ran).containsExactly("x");
    }

    @Test
    void failingAfterCommitActionDoesNotFailTheCommittedTransaction() {
        db.tx.runInTransaction(() -> {
            db.categories.create(draft("A"));
            db.tx.afterCommit(() -> {
                throw new IllegalStateException("listener bug");
            });
        });

        assertThat(db.count("categories")).isEqualTo(1);
    }

    /** Proves the data is visible to other connections by the time the action runs. */
    private long countFromAnotherThread() {
        return CompletableFuture.supplyAsync(() -> db.count("categories")).join();
    }
}
