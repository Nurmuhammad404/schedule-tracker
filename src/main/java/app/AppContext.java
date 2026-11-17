package app;

import app.domain.RecurrenceEngine;
import app.infra.AppExecutor;
import app.infra.AppPaths;
import app.infra.db.DatabaseMigrator;
import app.infra.db.SqliteConnectionProvider;
import app.infra.db.SqliteDataSourceFactory;
import app.repository.jdbc.JdbcCategoryRepository;
import app.repository.jdbc.JdbcCompletionRepository;
import app.repository.jdbc.JdbcSettingsRepository;
import app.repository.jdbc.JdbcTaskRepository;
import app.repository.jdbc.JdbcTimeEntryRepository;
import app.repository.jdbc.JdbcTransactionManager;
import app.repository.jdbc.JdbcWeeklyGoalRepository;
import app.service.CategoryService;
import app.service.CompletionService;
import app.service.EventBus;
import app.service.NotificationService;
import app.service.Notifier;
import app.service.QuickAddService;
import app.service.StatsService;
import app.service.TaskService;
import app.service.TimeTrackingService;
import app.service.settings.SettingsService;
import app.service.undo.UndoManager;
import java.io.IOException;
import java.time.Clock;

/** Composition root: builds and owns every long-lived object. Construct off the FX thread. */
public final class AppContext implements AutoCloseable {

    private static final int READ_THREADS = 2;

    private final AppPaths paths;
    private final Clock clock;
    private final SqliteConnectionProvider connections;
    private final AppExecutor executor;
    private final EventBus bus;
    private final UndoManager undo;
    private final TaskService tasks;
    private final CompletionService completions;
    private final CategoryService categories;
    private final TimeTrackingService timeTracking;
    private final StatsService stats;
    private final SettingsService settings;
    private final QuickAddService quickAdd;
    private final NotificationService notifications;
    private final app.service.data.BackupService backups;
    private final app.service.data.DataExportService export;
    private final app.service.data.DataImportService importer;
    private final java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();

    private AppContext(AppPaths paths, Clock clock, Notifier notifier) {
        this.paths = paths;
        this.clock = clock;
        javax.sql.DataSource migrationSource = SqliteDataSourceFactory.create(paths.databaseFile());
        DatabaseMigrator.migrate(migrationSource);

        connections = new SqliteConnectionProvider(paths.databaseFile());
        JdbcTransactionManager tx = new JdbcTransactionManager(connections);
        JdbcTaskRepository taskRepository = new JdbcTaskRepository(tx, clock);
        JdbcCompletionRepository completionRepository = new JdbcCompletionRepository(tx);
        JdbcTimeEntryRepository timeEntryRepository = new JdbcTimeEntryRepository(tx, clock);
        JdbcCategoryRepository categoryRepository = new JdbcCategoryRepository(tx, clock);
        JdbcWeeklyGoalRepository goalRepository = new JdbcWeeklyGoalRepository(tx, clock);
        RecurrenceEngine engine = new RecurrenceEngine();

        executor = new AppExecutor(READ_THREADS);
        bus = new EventBus();
        undo = new UndoManager(bus);
        tasks = new TaskService(tx, taskRepository, completionRepository, timeEntryRepository, engine, bus, undo);
        completions = new CompletionService(tx, taskRepository, completionRepository, engine, bus, undo, clock);
        categories = new CategoryService(tx, categoryRepository, goalRepository, bus);
        timeTracking = new TimeTrackingService(tx, timeEntryRepository, bus, undo, clock);
        stats = new StatsService(tx, taskRepository, completionRepository, timeEntryRepository, categoryRepository,
                goalRepository, engine, clock);
        settings = new SettingsService(tx, new JdbcSettingsRepository(tx, clock), bus);
        quickAdd = new QuickAddService(tasks, categories, clock);
        notifications = new NotificationService(tasks, stats, settings, notifier, clock);
        backups = new app.service.data.BackupService(
                new app.infra.db.DatabaseMaintenance(connections, migrationSource), paths.backupsDir(), undo, bus, clock);
        app.repository.jdbc.JdbcSettingsRepository settingsRepository = new app.repository.jdbc.JdbcSettingsRepository(tx, clock);
        export = new app.service.data.DataExportService(tx, categoryRepository, goalRepository, taskRepository,
                completionRepository, timeEntryRepository, settingsRepository, clock, AppInfo.load().version());
        importer = new app.service.data.DataImportService(tx, new app.repository.jdbc.JdbcDataWipe(tx), categoryRepository,
                goalRepository, taskRepository, completionRepository, timeEntryRepository, settingsRepository, backups, undo, bus);
    }

    public static AppContext start(AppPaths paths, Clock clock, Notifier notifier) throws IOException {
        paths.ensureDirectories();
        return new AppContext(paths, clock, notifier);
    }

    /** With notifications only logged; for tests and tools. */
    public static AppContext start(AppPaths paths, Clock clock) throws IOException {
        return start(paths, clock, (title, message) -> org.slf4j.LoggerFactory.getLogger(AppContext.class)
                .info("Notification: {} \u2014 {}", title, message));
    }

    public AppPaths paths() {
        return paths;
    }

    public Clock clock() {
        return clock;
    }

    public AppExecutor executor() {
        return executor;
    }

    public EventBus bus() {
        return bus;
    }

    public UndoManager undo() {
        return undo;
    }

    public TaskService tasks() {
        return tasks;
    }

    public CompletionService completions() {
        return completions;
    }

    public CategoryService categories() {
        return categories;
    }

    public TimeTrackingService timeTracking() {
        return timeTracking;
    }

    public StatsService stats() {
        return stats;
    }

    public app.service.data.BackupService backups() {
        return backups;
    }

    public app.service.data.DataExportService export() {
        return export;
    }

    public app.service.data.DataImportService importer() {
        return importer;
    }

    public NotificationService notifications() {
        return notifications;
    }

    public QuickAddService quickAdd() {
        return quickAdd;
    }

    public SettingsService settings() {
        return settings;
    }

    /** Drains queued writes before closing connections. Safe to call more than once and from any thread. */
    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            executor.close();
            connections.close();
        }
    }
}
