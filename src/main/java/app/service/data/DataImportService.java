package app.service.data;

import app.domain.Category;
import app.domain.Completion;
import app.domain.Task;
import app.domain.TimeEntry;
import app.domain.WeeklyGoal;
import app.repository.CategoryRepository;
import app.repository.CompletionRepository;
import app.repository.DataWipe;
import app.repository.SettingsRepository;
import app.repository.TaskRepository;
import app.repository.TimeEntryRepository;
import app.repository.TransactionManager;
import app.repository.WeeklyGoalRepository;
import app.service.DataChanged;
import app.service.EventBus;
import app.service.settings.SettingChanged;
import app.service.undo.UndoManager;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Replaces all data with a validated export. A pre-import backup is taken first, the replacement runs
 * in one transaction (so a failure leaves the old data untouched), and undo history is cleared because
 * it refers to data that no longer exists.
 */
public final class DataImportService {

    private final TransactionManager tx;
    private final DataWipe wipe;
    private final CategoryRepository categories;
    private final WeeklyGoalRepository goals;
    private final TaskRepository tasks;
    private final CompletionRepository completions;
    private final TimeEntryRepository timeEntries;
    private final SettingsRepository settings;
    private final BackupService backups;
    private final UndoManager undo;
    private final EventBus bus;

    public DataImportService(TransactionManager tx, DataWipe wipe, CategoryRepository categories,
                             WeeklyGoalRepository goals, TaskRepository tasks, CompletionRepository completions,
                             TimeEntryRepository timeEntries, SettingsRepository settings, BackupService backups,
                             UndoManager undo, EventBus bus) {
        this.tx = Objects.requireNonNull(tx, "tx");
        this.wipe = Objects.requireNonNull(wipe, "wipe");
        this.categories = Objects.requireNonNull(categories, "categories");
        this.goals = Objects.requireNonNull(goals, "goals");
        this.tasks = Objects.requireNonNull(tasks, "tasks");
        this.completions = Objects.requireNonNull(completions, "completions");
        this.timeEntries = Objects.requireNonNull(timeEntries, "timeEntries");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.backups = Objects.requireNonNull(backups, "backups");
        this.undo = Objects.requireNonNull(undo, "undo");
        this.bus = Objects.requireNonNull(bus, "bus");
    }

    /** Parses and validates without touching the database. @throws ImportRejectedException listing problems */
    public DataSnapshot read(Path file) {
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return JsonFormat.read(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + file.getFileName() + ": " + e.getMessage(), e);
        }
    }

    public void replaceAll(DataSnapshot data) {
        backups.create(BackupService.Kind.PRE_IMPORT);
        tx.runInTransaction(() -> {
            wipe.deleteAll();
            for (Category category : data.categories()) {
                categories.insert(category);
            }
            for (WeeklyGoal goal : data.goals()) {
                goals.put(goal);
            }
            for (Task task : data.tasks()) {
                tasks.insert(task);
            }
            for (Completion completion : data.completions()) {
                completions.insert(completion);
            }
            for (TimeEntry entry : data.timeEntries()) {
                timeEntries.insert(entry);
            }
            data.settings().forEach(settings::put);
            tx.afterCommit(() -> announceReplacement(undo, bus));
        });
    }

    /** Everything may have changed: drop stale undo steps and refresh every view. */
    static void announceReplacement(UndoManager undo, EventBus bus) {
        undo.clear();
        bus.publish(DataChanged.CATEGORIES);
        bus.publish(DataChanged.TASKS);
        bus.publish(DataChanged.COMPLETIONS);
        bus.publish(DataChanged.TIME_ENTRIES);
        bus.publish(new SettingChanged("*"));
    }
}
