package app.service.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.AppContext;
import app.domain.CategoryDraft;
import app.domain.Completion;
import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.domain.TaskId;
import app.infra.AppPaths;
import app.infra.db.DatabaseMigrator;
import app.infra.db.MigrationUpgradeTest;
import app.infra.db.SqliteDataSourceFactory;
import app.service.DataChanged;
import app.service.settings.AppSettings;
import app.service.settings.ThemePreference;
import app.testing.MutableClock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Export, import, backup and restore against real SQLite databases. */
class DataSafetyIntegrationTest {

    private static final LocalDate MON = LocalDate.of(2026, 3, 2);

    @TempDir
    Path home;
    @TempDir
    Path files;

    private final MutableClock clock = new MutableClock(Instant.parse("2026-03-02T14:00:00Z"), ZoneId.of("Europe/Berlin"));
    private AppContext context;

    @BeforeEach
    void setUp() throws Exception {
        context = AppContext.start(AppPaths.underHome(home), clock);
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    private Task seed(AppContext ctx) {
        var health = ctx.categories().create(new CategoryDraft("Health", "#34C759", 0));
        ctx.categories().setWeeklyGoal(health.id(), Duration.ofHours(4));
        Task gym = ctx.tasks().create(new TaskDraft(health.id(), "Gym", "", Schedule.repeating(MON, Recurrence.daily()),
                Duration.ofMinutes(60), 0));
        ctx.tasks().skipOccurrence(gym.id(), MON.plusDays(1));
        ctx.completions().setCompleted(gym.id(), MON, true);
        ctx.timeTracking().addManual(gym.id(), clock.instant().minusSeconds(3600), clock.instant(), "set 1");
        ctx.timeTracking().start(gym.id());
        ctx.settings().set(AppSettings.THEME, ThemePreference.DARK);
        return gym;
    }

    @Test
    void jsonExportImportsIntoAnotherDatabaseExactly() throws Exception {
        seed(context);
        Path json = files.resolve("export.json");
        DataSnapshot exported = context.export().exportJson(json);

        try (AppContext other = AppContext.start(AppPaths.underHome(files.resolve("other-home")), clock)) {
            other.tasks().create(new TaskDraft(null, "Will be replaced", "", Schedule.once(MON), null, 0));
            DataSnapshot read = other.importer().read(json);
            other.importer().replaceAll(read);

            assertThat(other.export().snapshot()).isEqualTo(exported);
            assertThat(other.settings().get(AppSettings.THEME)).isEqualTo(ThemePreference.DARK);
            assertThat(other.timeTracking().running()).isPresent();
            assertThat(other.backups().list()).extracting(BackupService.Backup::kind)
                    .containsExactly(BackupService.Kind.PRE_IMPORT);
        }
    }

    @Test
    void importClearsUndoHistoryAndRefreshesEverything() throws Exception {
        seed(context);
        Path json = files.resolve("export.json");
        context.export().exportJson(json);
        List<Object> events = new ArrayList<>();
        context.bus().subscribe(Object.class, events::add);
        assertThat(context.undo().state().canUndo()).isTrue();

        context.importer().replaceAll(context.importer().read(json));

        assertThat(context.undo().state().canUndo()).isFalse();
        assertThat(events).contains(DataChanged.TASKS, DataChanged.CATEGORIES, DataChanged.COMPLETIONS,
                DataChanged.TIME_ENTRIES, new app.service.settings.SettingChanged("*"));
    }

    @Test
    void aFailedImportLeavesTheExistingDataUntouched() {
        Task gym = seed(context);
        DataSnapshot before = context.export().snapshot();
        // Bypasses JSON validation to hit a database constraint halfway through the replacement.
        DataSnapshot broken = new DataSnapshot(before.categories(), before.goals(), before.tasks(),
                List.of(new Completion(TaskId.of(999), MON, clock.instant())), List.of(), before.settings());

        assertThatThrownBy(() -> context.importer().replaceAll(broken))
                .isInstanceOf(app.repository.ConstraintViolationException.class);

        assertThat(context.export().snapshot()).isEqualTo(before);
        assertThat(context.tasks().find(gym.id())).isPresent();
    }

    @Test
    void csvExportsAreWrittenAtomically() throws Exception {
        seed(context);
        Path csv = files.resolve("time.csv");

        context.export().exportTimeEntriesCsv(csv);
        context.export().exportTasksCsv(files.resolve("tasks.csv"));

        assertThat(Files.readString(csv)).startsWith("date,start,end,minutes,task,category,note,running\r\n")
                .contains("Gym,Health,set 1,false");
        try (var listing = Files.list(files)) {
            assertThat(listing.map(p -> p.getFileName().toString())).containsExactlyInAnyOrder("time.csv", "tasks.csv");
        }
    }

    @Test
    void automaticBackupsRollAndKeepTheNewest() {
        seed(context);
        BackupService backups = context.backups();

        assertThat(backups.runIfDue()).isPresent();
        clock.advance(Duration.ofHours(23));
        assertThat(backups.runIfDue()).isEmpty();
        for (int i = 0; i < BackupService.KEEP_AUTO + 3; i++) {
            clock.advance(Duration.ofHours(25));
            assertThat(backups.runIfDue()).isPresent();
        }
        backups.create(BackupService.Kind.MANUAL);

        List<BackupService.Backup> list = backups.list();
        assertThat(list.stream().filter(b -> b.kind() == BackupService.Kind.AUTO)).hasSize(BackupService.KEEP_AUTO);
        assertThat(list.getFirst().kind()).isEqualTo(BackupService.Kind.MANUAL);
        assertThat(list).isSortedAccordingTo(java.util.Comparator.comparing(BackupService.Backup::createdAt).reversed());
        assertThat(list).allSatisfy(b -> assertThat(app.infra.db.DatabaseMaintenance.inspect(b.file()).integrityOk()).isTrue());
    }

    @Test
    void restoreBringsBackTheBackupAndKeepsASafetyCopy() {
        Task gym = seed(context);
        BackupService.Backup backup = context.backups().create(BackupService.Kind.MANUAL);
        DataSnapshot atBackup = context.export().snapshot();
        context.tasks().delete(gym.id());
        context.tasks().create(new TaskDraft(null, "After backup", "", Schedule.once(MON), null, 0));
        clock.advance(Duration.ofMinutes(1));

        context.backups().restore(backup.file());

        assertThat(context.export().snapshot()).isEqualTo(atBackup);
        assertThat(context.undo().state().canUndo()).isFalse();
        assertThat(context.backups().list()).extracting(BackupService.Backup::kind).contains(BackupService.Kind.PRE_RESTORE);
        // The app keeps working on the restored data through its existing connections.
        context.tasks().create(new TaskDraft(null, "Still writable", "", Schedule.once(MON), null, 1));
    }

    @Test
    void restoringABackupFromAnOlderVersionMigratesIt() throws Exception {
        Path v1 = MigrationUpgradeTest.v1Database(files, "v1-backup.db");

        context.backups().restore(v1);

        assertThat(context.tasks().find(TaskId.of(1))).get().extracting(Task::title).isEqualTo("Gym");
        assertThat(context.timeTracking().running()).isPresent();
        context.categories().setWeeklyGoal(app.domain.CategoryId.of(1), Duration.ofHours(2));
        assertThat(context.categories().weeklyGoal(app.domain.CategoryId.of(1))).contains(Duration.ofHours(2));
    }

    @Test
    void refusesDamagedForeignAndNewerBackups() throws Exception {
        Path junk = files.resolve("junk.db");
        Files.writeString(junk, "not a database");
        Path foreign = files.resolve("foreign.db");
        MigrationUpgradeTest.execScript(SqliteDataSourceFactory.create(foreign), "CREATE TABLE t (x INTEGER)");
        Path newer = files.resolve("newer.db");
        var newerSource = SqliteDataSourceFactory.create(newer);
        DatabaseMigrator.migrate(newerSource);
        MigrationUpgradeTest.execScript(newerSource, """
                INSERT INTO flyway_schema_history (installed_rank, version, description, type, script, checksum,
                    installed_by, execution_time, success)
                VALUES (99, '99', 'future', 'SQL', 'V99__future.sql', 0, 'test', 0, 1)""");
        Task kept = seed(context);

        assertThatThrownBy(() -> context.backups().restore(junk)).hasMessageContaining("damaged");
        assertThatThrownBy(() -> context.backups().restore(foreign)).hasMessageContaining("not a Schedule Tracker backup");
        assertThatThrownBy(() -> context.backups().restore(newer)).hasMessageContaining("newer version");
        assertThat(context.tasks().find(kept.id())).isPresent();
        assertThat(context.backups().list()).isEmpty();
    }
}
