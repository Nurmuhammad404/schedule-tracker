package app.infra.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.sqlite.SQLiteErrorCode;
import org.sqlite.SQLiteException;

/** Guards the V1 schema-level invariants; repository tests in later steps cover behaviour on top. */
class SchemaConstraintsTest {

    @TempDir
    Path tempDir;

    private DataSource dataSource;

    @BeforeEach
    void setUp() throws SQLException {
        dataSource = SqliteDataSourceFactory.create(tempDir.resolve("constraints.db"));
        DatabaseMigrator.migrate(dataSource);
        exec("INSERT INTO categories (id, name, color, created_at, updated_at) VALUES (1, 'Health', '#34C759', 0, 0)");
        exec("INSERT INTO tasks (id, category_id, title, start_date, created_at, updated_at) VALUES (1, 1, 'Gym', '2026-03-02', 0, 0)");
    }

    @Test
    void acceptsValidRowsInEveryTable() {
        assertThatCode(() -> {
            exec("INSERT INTO recurrence_rules (task_id, frequency, interval_count, weekdays, until_date) VALUES (1, 'WEEKLY', 2, 5, '2026-12-31')");
            exec("INSERT INTO occurrence_overrides (task_id, original_date, kind, created_at) VALUES (1, '2026-03-02', 'SKIP', 0)");
            exec("INSERT INTO occurrence_overrides (task_id, original_date, kind, new_date, new_start_time, created_at) VALUES (1, '2026-03-04', 'MOVE', '2026-03-05', '07:30', 0)");
            exec("INSERT INTO completions (task_id, occurrence_date, completed_at) VALUES (1, '2026-03-04', 0)");
            exec("INSERT INTO time_entries (task_id, started_at, ended_at, created_at, updated_at) VALUES (1, 1000, 2000, 0, 0)");
            exec("INSERT INTO time_entries (task_id, started_at, created_at, updated_at) VALUES (1, 3000, 0, 0)");
        }).doesNotThrowAnyException();
    }

    static Stream<Arguments> violations() {
        return Stream.of(
                arguments("unknown category", SQLiteErrorCode.SQLITE_CONSTRAINT_FOREIGNKEY,
                        "INSERT INTO tasks (category_id, title, start_date, created_at, updated_at) VALUES (99, 'x', '2026-01-01', 0, 0)"),
                arguments("blank title", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO tasks (title, start_date, created_at, updated_at) VALUES ('  ', '2026-01-01', 0, 0)"),
                arguments("non-ISO date", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO tasks (title, start_date, created_at, updated_at) VALUES ('x', '2026-1-5', 0, 0)"),
                arguments("impossible date", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO tasks (title, start_date, created_at, updated_at) VALUES ('x', '2026-02-30', 0, 0)"),
                arguments("malformed time", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO tasks (title, start_date, start_time, created_at, updated_at) VALUES ('x', '2026-01-01', '9:30', 0, 0)"),
                arguments("zero planned minutes", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO tasks (title, start_date, planned_minutes, created_at, updated_at) VALUES ('x', '2026-01-01', 0, 0, 0)"),
                arguments("STRICT type mismatch", SQLiteErrorCode.SQLITE_CONSTRAINT_DATATYPE,
                        "INSERT INTO tasks (title, start_date, planned_minutes, created_at, updated_at) VALUES ('x', '2026-01-01', 'lots', 0, 0)"),
                arguments("duplicate category name, different case", SQLiteErrorCode.SQLITE_CONSTRAINT_UNIQUE,
                        "INSERT INTO categories (name, color, created_at, updated_at) VALUES ('HEALTH', '#000000', 0, 0)"),
                arguments("bad color", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO categories (name, color, created_at, updated_at) VALUES ('Work', 'red', 0, 0)"),
                arguments("second rule for a task", SQLiteErrorCode.SQLITE_CONSTRAINT_PRIMARYKEY,
                        "INSERT INTO recurrence_rules (task_id, frequency) VALUES (1, 'DAILY'); INSERT INTO recurrence_rules (task_id, frequency) VALUES (1, 'DAILY')"),
                arguments("weekly rule without weekdays", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO recurrence_rules (task_id, frequency) VALUES (1, 'WEEKLY')"),
                arguments("daily rule with weekdays", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO recurrence_rules (task_id, frequency, weekdays) VALUES (1, 'DAILY', 1)"),
                arguments("monthly rule without day", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO recurrence_rules (task_id, frequency) VALUES (1, 'MONTHLY')"),
                arguments("weekday bitmask out of range", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO recurrence_rules (task_id, frequency, weekdays) VALUES (1, 'WEEKLY', 128)"),
                arguments("both until and count", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO recurrence_rules (task_id, frequency, until_date, occurrence_count) VALUES (1, 'DAILY', '2026-12-31', 3)"),
                arguments("zero interval", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO recurrence_rules (task_id, frequency, interval_count) VALUES (1, 'DAILY', 0)"),
                arguments("skip carrying a new date", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO occurrence_overrides (task_id, original_date, kind, new_date, created_at) VALUES (1, '2026-03-02', 'SKIP', '2026-03-03', 0)"),
                arguments("move without a new date", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO occurrence_overrides (task_id, original_date, kind, created_at) VALUES (1, '2026-03-02', 'MOVE', 0)"),
                arguments("two overrides for one occurrence", SQLiteErrorCode.SQLITE_CONSTRAINT_PRIMARYKEY,
                        "INSERT INTO occurrence_overrides (task_id, original_date, kind, created_at) VALUES (1, '2026-03-02', 'SKIP', 0);"
                                + "INSERT INTO occurrence_overrides (task_id, original_date, kind, new_date, created_at) VALUES (1, '2026-03-02', 'MOVE', '2026-03-03', 0)"),
                arguments("duplicate completion", SQLiteErrorCode.SQLITE_CONSTRAINT_PRIMARYKEY,
                        "INSERT INTO completions (task_id, occurrence_date, completed_at) VALUES (1, '2026-03-02', 0);"
                                + "INSERT INTO completions (task_id, occurrence_date, completed_at) VALUES (1, '2026-03-02', 1)"),
                arguments("completion for unknown task", SQLiteErrorCode.SQLITE_CONSTRAINT_FOREIGNKEY,
                        "INSERT INTO completions (task_id, occurrence_date, completed_at) VALUES (42, '2026-03-02', 0)"),
                arguments("entry ending before it starts", SQLiteErrorCode.SQLITE_CONSTRAINT_CHECK,
                        "INSERT INTO time_entries (task_id, started_at, ended_at, created_at, updated_at) VALUES (1, 2000, 1000, 0, 0)"),
                arguments("two running timers for one task", SQLiteErrorCode.SQLITE_CONSTRAINT_UNIQUE,
                        "INSERT INTO time_entries (task_id, started_at, created_at, updated_at) VALUES (1, 1000, 0, 0);"
                                + "INSERT INTO time_entries (task_id, started_at, created_at, updated_at) VALUES (1, 2000, 0, 0)"));
    }

    @ParameterizedTest(name = "rejects {0}")
    @MethodSource("violations")
    void rejectsInvalidRows(String description, SQLiteErrorCode expected, String sql) {
        assertThatThrownBy(() -> execAll(sql))
                .isInstanceOf(SQLiteException.class)
                .satisfies(e -> assertThat(((SQLiteException) e).getResultCode()).isEqualTo(expected));
    }

    @Test
    void deletingCategoryUncategorizesItsTasks() throws SQLException {
        exec("DELETE FROM categories WHERE id = 1");

        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             var rs = s.executeQuery("SELECT category_id FROM tasks WHERE id = 1")) {
            assertThat(rs.next()).isTrue();
            rs.getLong(1);
            assertThat(rs.wasNull()).isTrue();
        }
    }

    private void exec(String sql) throws SQLException {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate(sql);
        }
    }

    private void execAll(String script) throws SQLException {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            for (String sql : script.split(";")) {
                s.executeUpdate(sql);
            }
        }
    }
}
