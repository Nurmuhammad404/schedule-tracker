package app.service.data;

import app.repository.CategoryRepository;
import app.repository.CompletionRepository;
import app.repository.SettingsRepository;
import app.repository.TaskRepository;
import app.repository.TimeEntryRepository;
import app.repository.TransactionManager;
import app.repository.WeeklyGoalRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.Objects;

/** Exports read one consistent snapshot and write files atomically, so a failed export never leaves half a file. */
public final class DataExportService {

    @FunctionalInterface
    interface Body {
        void write(Writer out) throws IOException;
    }

    private final TransactionManager tx;
    private final CategoryRepository categories;
    private final WeeklyGoalRepository goals;
    private final TaskRepository tasks;
    private final CompletionRepository completions;
    private final TimeEntryRepository timeEntries;
    private final SettingsRepository settings;
    private final Clock clock;
    private final String appVersion;

    public DataExportService(TransactionManager tx, CategoryRepository categories, WeeklyGoalRepository goals,
                             TaskRepository tasks, CompletionRepository completions, TimeEntryRepository timeEntries,
                             SettingsRepository settings, Clock clock, String appVersion) {
        this.tx = Objects.requireNonNull(tx, "tx");
        this.categories = Objects.requireNonNull(categories, "categories");
        this.goals = Objects.requireNonNull(goals, "goals");
        this.tasks = Objects.requireNonNull(tasks, "tasks");
        this.completions = Objects.requireNonNull(completions, "completions");
        this.timeEntries = Objects.requireNonNull(timeEntries, "timeEntries");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.appVersion = Objects.requireNonNull(appVersion, "appVersion");
    }

    public DataSnapshot snapshot() {
        return tx.readOnly(() -> new DataSnapshot(categories.findAll(true), goals.findAll(), tasks.findAll(true),
                completions.findAll(), timeEntries.findAll(), settings.findAll()));
    }

    public DataSnapshot exportJson(Path target) {
        DataSnapshot data = snapshot();
        writeAtomically(target, out -> JsonFormat.write(data, appVersion, clock.instant(), out));
        return data;
    }

    public void exportTimeEntriesCsv(Path target) {
        DataSnapshot data = snapshot();
        writeAtomically(target, out -> CsvExport.timeEntries(data, clock.getZone(), clock.instant(), out));
    }

    public void exportTasksCsv(Path target) {
        DataSnapshot data = snapshot();
        writeAtomically(target, out -> CsvExport.tasks(data, out));
    }

    static void writeAtomically(Path target, Body body) {
        Path absolute = target.toAbsolutePath();
        try {
            Path temp = Files.createTempFile(absolute.getParent(), ".export-", ".tmp");
            try {
                try (Writer out = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                    body.write(out);
                }
                Files.move(temp, absolute, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write " + absolute.getFileName() + ": " + e.getMessage(), e);
        }
    }
}
