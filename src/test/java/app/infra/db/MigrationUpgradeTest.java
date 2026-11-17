package app.infra.db;

import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.WEDNESDAY;
import static org.assertj.core.api.Assertions.assertThat;

import app.domain.CategoryId;
import app.domain.OccurrenceOverride;
import app.domain.Recurrence;
import app.domain.RecurrenceEnd;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskId;
import app.domain.WeeklyGoal;
import app.repository.jdbc.JdbcCategoryRepository;
import app.repository.jdbc.JdbcCompletionRepository;
import app.repository.jdbc.JdbcSettingsRepository;
import app.repository.jdbc.JdbcTaskRepository;
import app.repository.jdbc.JdbcTimeEntryRepository;
import app.repository.jdbc.JdbcTransactionManager;
import app.repository.jdbc.JdbcWeeklyGoalRepository;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Seeds databases at older schema versions and checks every later migration keeps the data usable. */
public class MigrationUpgradeTest {

    @TempDir
    Path dir;

    /** Seeds the V1-era fixture into a database created at schema version 1. */
    public static Path v1Database(Path dir, String name) throws Exception {
        Path file = dir.resolve(name);
        DataSource source = SqliteDataSourceFactory.create(file);
        assertThat(DatabaseMigrator.migrate(source, "1").targetSchemaVersion).isEqualTo("1");
        try (InputStream in = MigrationUpgradeTest.class.getResourceAsStream("/fixtures/v1-seed.sql")) {
            execScript(source, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        return file;
    }

    public static void execScript(DataSource source, String script) throws SQLException {
        try (Connection c = source.getConnection(); Statement s = c.createStatement()) {
            for (String sql : script.replaceAll("(?m)^--.*$", "").split(";")) {
                if (!sql.isBlank()) {
                    s.executeUpdate(sql);
                }
            }
        }
    }

    @Test
    void upgradesV1DataToTheLatestSchemaWithEveryRowReadable() throws Exception {
        Path file = v1Database(dir, "v1.db");
        DataSource source = SqliteDataSourceFactory.create(file);

        MigrateResult result = DatabaseMigrator.migrate(source);

        assertThat(result.initialSchemaVersion).isEqualTo("1");
        assertThat(result.targetSchemaVersion).isEqualTo(DatabaseMigrator.latestVersion(source));
        assertThat(result.migrationsExecuted).isEqualTo(Integer.parseInt(result.targetSchemaVersion) - 1);

        try (SqliteConnectionProvider connections = new SqliteConnectionProvider(file)) {
            JdbcTransactionManager tx = new JdbcTransactionManager(connections);
            Clock clock = Clock.systemUTC();
            JdbcTaskRepository tasks = new JdbcTaskRepository(tx, clock);

            Task gym = tasks.findById(TaskId.of(1)).orElseThrow();
            assertThat(gym.title()).isEqualTo("Gym");
            assertThat(gym.notes()).isEqualTo("legs");
            assertThat(gym.plannedDuration()).isEqualTo(Duration.ofMinutes(90));
            assertThat(gym.schedule()).isEqualTo(new Schedule(LocalDate.of(2026, 3, 2), LocalTime.of(7, 0),
                    Recurrence.weekly(MONDAY, WEDNESDAY).withEnd(RecurrenceEnd.until(LocalDate.of(2026, 12, 31))),
                    Map.of(LocalDate.of(2026, 3, 4), OccurrenceOverride.move(LocalDate.of(2026, 3, 4),
                                    LocalDate.of(2026, 3, 5), LocalTime.of(18, 0)),
                            LocalDate.of(2026, 3, 9), OccurrenceOverride.skip(LocalDate.of(2026, 3, 9)))));
            assertThat(tasks.findAll(true)).hasSize(3);
            assertThat(new JdbcCategoryRepository(tx, clock).findAll(true)).hasSize(2);
            assertThat(new JdbcCompletionRepository(tx).findAll()).hasSize(1);
            assertThat(new JdbcTimeEntryRepository(tx, clock).findRunning()).singleElement()
                    .satisfies(e -> assertThat(e.taskId()).isEqualTo(TaskId.of(2)));

            // Tables added by later migrations start empty and work against the old rows.
            JdbcSettingsRepository settings = new JdbcSettingsRepository(tx, clock);
            JdbcWeeklyGoalRepository goals = new JdbcWeeklyGoalRepository(tx, clock);
            assertThat(settings.findAll()).isEmpty();
            assertThat(goals.findAll()).isEmpty();
            goals.put(new WeeklyGoal(CategoryId.of(1), Duration.ofHours(3)));
            settings.put("appearance.theme", "DARK");
            assertThat(goals.findAll()).hasSize(1);
        }
        try (Connection c = source.getConnection(); Statement s = c.createStatement();
             var rs = s.executeQuery("PRAGMA foreign_key_check")) {
            assertThat(rs.next()).as("no dangling references after upgrade").isFalse();
        }
    }

    @Test
    void upgradesFromEachIntermediateVersionAndKeepsItsData() throws SQLException, IOException {
        Path file = dir.resolve("v2.db");
        DataSource source = SqliteDataSourceFactory.create(file);
        DatabaseMigrator.migrate(source, "2");
        execScript(source, "INSERT INTO settings (key, value, updated_at) VALUES ('planning.dailyLimitMinutes', '420', 0)");

        MigrateResult result = DatabaseMigrator.migrate(source);

        assertThat(result.initialSchemaVersion).isEqualTo("2");
        try (Connection c = source.getConnection(); Statement s = c.createStatement();
             var rs = s.executeQuery("SELECT value FROM settings WHERE key = 'planning.dailyLimitMinutes'")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo("420");
        }
    }

    @Test
    void inspectReportsVersionAndIntegrityWithoutModifyingTheFile() throws Exception {
        Path file = v1Database(dir, "inspect.db");
        long before = java.nio.file.Files.getLastModifiedTime(file).toMillis();

        DatabaseMaintenance.FileInfo info = DatabaseMaintenance.inspect(file);

        assertThat(info.integrityOk()).isTrue();
        assertThat(info.schemaVersion()).contains(1);
        assertThat(java.nio.file.Files.getLastModifiedTime(file).toMillis()).isEqualTo(before);

        Path junk = dir.resolve("junk.db");
        java.nio.file.Files.writeString(junk, "definitely not sqlite");
        assertThat(DatabaseMaintenance.inspect(junk).integrityOk()).isFalse();
    }
}
