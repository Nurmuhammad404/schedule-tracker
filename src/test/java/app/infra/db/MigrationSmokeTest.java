package app.infra.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MigrationSmokeTest {

    @TempDir
    Path tempDir;

    private DataSource dataSource;

    @BeforeEach
    void setUp() {
        dataSource = SqliteDataSourceFactory.create(tempDir.resolve("smoke.db"));
    }

    @Test
    void migratesEmptyDatabaseToLatestVersion() throws SQLException {
        MigrateResult result = DatabaseMigrator.migrate(dataSource);

        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isGreaterThanOrEqualTo(1);
        assertThat(result.targetSchemaVersion).isEqualTo("3");
        assertThat(strings("SELECT name FROM sqlite_schema WHERE type = 'table' AND name NOT LIKE 'sqlite_%'"))
                .contains("categories", "tasks", "recurrence_rules", "occurrence_overrides",
                        "completions", "time_entries", "settings", "weekly_goals", "flyway_schema_history");
    }

    @Test
    void createsExpectedIndexes() throws SQLException {
        DatabaseMigrator.migrate(dataSource);

        assertThat(strings("SELECT name FROM sqlite_schema WHERE type = 'index' AND name NOT LIKE 'sqlite_%'"))
                .contains("ix_tasks_category_id", "ix_tasks_active_start_date",
                        "ix_occurrence_overrides_new_date", "ix_completions_occurrence_date",
                        "ix_time_entries_task_started", "ix_time_entries_started_at",
                        "ux_time_entries_one_running_per_task");
    }

    @Test
    void secondRunIsANoOp() {
        DatabaseMigrator.migrate(dataSource);

        MigrateResult second = DatabaseMigrator.migrate(dataSource);

        assertThat(second.success).isTrue();
        assertThat(second.migrationsExecuted).isZero();
    }

    @Test
    void schemaIsConsistent() throws SQLException {
        DatabaseMigrator.migrate(dataSource);

        assertThat(strings("PRAGMA integrity_check")).containsExactly("ok");
        assertThat(strings("PRAGMA foreign_key_check")).isEmpty();
    }

    @Test
    void everyConnectionHasRequiredPragmas() throws SQLException {
        DatabaseMigrator.migrate(dataSource);

        assertThat(strings("PRAGMA journal_mode")).containsExactly("wal");
        assertThat(strings("PRAGMA foreign_keys")).containsExactly("1");
        assertThat(strings("PRAGMA busy_timeout"))
                .containsExactly(String.valueOf(SqliteDataSourceFactory.BUSY_TIMEOUT_MILLIS));
    }

    @Test
    void foreignKeysDeclareExpectedDeleteActions() throws SQLException {
        DatabaseMigrator.migrate(dataSource);

        assertThat(strings("SELECT \"table\" || '.' || \"from\" || ' ' || on_delete FROM pragma_foreign_key_list('tasks')"))
                .containsExactly("categories.category_id SET NULL");
        for (String child : List.of("recurrence_rules", "occurrence_overrides", "completions", "time_entries")) {
            assertThat(strings("SELECT \"table\" || ' ' || on_delete FROM pragma_foreign_key_list('" + child + "')"))
                    .as(child)
                    .containsExactly("tasks CASCADE");
        }
    }

    private List<String> strings(String sql) throws SQLException {
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            List<String> values = new ArrayList<>();
            while (rs.next()) {
                values.add(rs.getString(1));
            }
            return values;
        }
    }
}
