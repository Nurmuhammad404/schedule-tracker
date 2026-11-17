package app.repository.jdbc;

import app.infra.db.DatabaseMigrator;
import app.infra.db.SqliteConnectionProvider;
import app.infra.db.SqliteDataSourceFactory;
import app.testing.MutableClock;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.Set;

/** A migrated temp-file database with every repository wired to a {@link MutableClock}. */
final class TestDatabase implements AutoCloseable {

    static final Instant T0 = Instant.parse("2026-03-02T08:00:00Z");
    private static final Set<String> TABLES = Set.of(
            "categories", "tasks", "recurrence_rules", "occurrence_overrides", "completions", "time_entries",
            "weekly_goals");

    final MutableClock clock = new MutableClock(T0);
    final SqliteConnectionProvider connections;
    final JdbcTransactionManager tx;
    final JdbcCategoryRepository categories;
    final JdbcTaskRepository tasks;
    final JdbcCompletionRepository completions;
    final JdbcTimeEntryRepository timeEntries;
    final JdbcSettingsRepository settings;
    final JdbcWeeklyGoalRepository goals;

    private TestDatabase(Path file) {
        DatabaseMigrator.migrate(SqliteDataSourceFactory.create(file));
        connections = new SqliteConnectionProvider(file);
        tx = new JdbcTransactionManager(connections);
        categories = new JdbcCategoryRepository(tx, clock);
        tasks = new JdbcTaskRepository(tx, clock);
        completions = new JdbcCompletionRepository(tx);
        timeEntries = new JdbcTimeEntryRepository(tx, clock);
        settings = new JdbcSettingsRepository(tx, clock);
        goals = new JdbcWeeklyGoalRepository(tx, clock);
    }

    static TestDatabase in(Path dir) {
        return new TestDatabase(dir.resolve("test.db"));
    }

    long count(String table) {
        if (!TABLES.contains(table)) {
            throw new IllegalArgumentException(table);
        }
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT count(*) FROM " + table);
                 ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        });
    }

    @Override
    public void close() {
        connections.close();
    }
}
