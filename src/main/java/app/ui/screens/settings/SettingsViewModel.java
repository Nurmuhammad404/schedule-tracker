package app.ui.screens.settings;

import app.service.settings.AppSettings;
import app.service.settings.SettingsService;
import app.service.settings.ThemePreference;
import app.ui.UiSupport;
import app.ui.ViewModel;
import java.nio.file.Path;
import java.util.function.Consumer;
import app.infra.mac.LoginItem;
import app.service.DataChanged;
import app.service.data.BackupService;
import app.service.data.DataExportService;
import app.service.data.DataImportService;
import app.service.data.DataSnapshot;
import app.service.data.ImportRejectedException;
import app.service.settings.SettingChanged;
import app.ui.Formats;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;

/** Preferences. The theme property is bound to the ThemeManager by the composition root and persisted here. */
public final class SettingsViewModel extends ViewModel {

    private final ObjectProperty<ThemePreference> theme;
    private final IntegerProperty dailyLimitMinutes = new SimpleIntegerProperty(this, "dailyLimitMinutes",
            AppSettings.DAILY_LIMIT_MINUTES.defaultValue());
    private final SettingsService settings;
    private final BooleanProperty reminders = new SimpleBooleanProperty(this, "reminders", true);
    private final IntegerProperty reminderLeadMinutes = new SimpleIntegerProperty(this, "reminderLeadMinutes", 5);
    private final BooleanProperty overloadWarnings = new SimpleBooleanProperty(this, "overloadWarnings", true);
    private final BooleanProperty launchAtLogin = new SimpleBooleanProperty(this, "launchAtLogin");
    private final LoginItem loginItem;
    private final DataTools data;
    private final Clock clock;
    private final ObservableList<BackupService.Backup> backups = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper backupStatus = new ReadOnlyStringWrapper(this, "backupStatus", "");
    private final ReadOnlyStringWrapper dataMessage = new ReadOnlyStringWrapper(this, "dataMessage", "");
    private boolean loading;

    /** The data-safety services the Data section uses. */
    public record DataTools(DataExportService export, DataImportService importer, BackupService backups) {
    }

    /** Outcome of reading an import file: either data ready to apply or the problems found. */
    public sealed interface ImportCheck {
        record Valid(DataSnapshot data) implements ImportCheck {
        }

        record Rejected(List<String> problems) implements ImportCheck {
        }
    }

    private record Loaded(int dailyLimit, boolean reminders, int lead, boolean overload, boolean login,
                          List<BackupService.Backup> backups) {
    }
    private final Path dataFolder;
    private final Consumer<Path> reveal;

    public SettingsViewModel(UiSupport ui, SettingsService settings, ThemePreference initialTheme,
                             Path dataFolder, Consumer<Path> reveal, LoginItem loginItem, DataTools data, Clock clock) {
        super(ui);
        this.theme = new SimpleObjectProperty<>(this, "theme", initialTheme);
        this.dataFolder = dataFolder;
        this.reveal = reveal;
        this.settings = settings;
        this.loginItem = loginItem;
        this.data = data;
        this.clock = clock;
        refreshOn(SettingChanged.class, DataChanged.class);
        persist(reminders, AppSettings.REMINDERS_ENABLED);
        persist(overloadWarnings, AppSettings.OVERLOAD_WARNINGS);
        reminderLeadMinutes.addListener((obs, old, now) -> {
            if (!loading) {
                int minutes = now.intValue();
                perform(() -> settings.set(AppSettings.REMINDER_LEAD_MINUTES, minutes));
            }
        });
        launchAtLogin.addListener((obs, old, now) -> {
            if (!loading) {
                perform(() -> {
                    try {
                        loginItem.setEnabled(now);
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }).exceptionally(failure -> {
                    loading = true;
                    launchAtLogin.set(old);
                    loading = false;
                    return null;
                });
            }
        });
        theme.addListener((obs, old, now) -> perform(() -> settings.set(AppSettings.THEME, now)));
        dailyLimitMinutes.addListener((obs, old, now) -> {
            if (!loading) {
                int minutes = now.intValue();
                perform(() -> settings.set(AppSettings.DAILY_LIMIT_MINUTES, minutes));
            }
        });
    }

    /** Planned minutes per day above which Today, Week and Stats flag the day as overloaded. */
    public IntegerProperty dailyLimitMinutesProperty() {
        return dailyLimitMinutes;
    }

    public BooleanProperty remindersProperty() {
        return reminders;
    }

    public IntegerProperty reminderLeadMinutesProperty() {
        return reminderLeadMinutes;
    }

    public BooleanProperty overloadWarningsProperty() {
        return overloadWarnings;
    }

    public BooleanProperty launchAtLoginProperty() {
        return launchAtLogin;
    }

    /** False for development runs, where there is no installed app to launch. */
    public boolean isLaunchAtLoginAvailable() {
        return loginItem.isAvailable();
    }

    @Override
    protected void refresh() {
        load(() -> new Loaded(settings.get(AppSettings.DAILY_LIMIT_MINUTES), settings.get(AppSettings.REMINDERS_ENABLED),
                settings.get(AppSettings.REMINDER_LEAD_MINUTES), settings.get(AppSettings.OVERLOAD_WARNINGS),
                loginItem.isEnabled(), data.backups().list()), loaded -> {
            loading = true;
            try {
                dailyLimitMinutes.set(loaded.dailyLimit());
                reminders.set(loaded.reminders());
                reminderLeadMinutes.set(loaded.lead());
                overloadWarnings.set(loaded.overload());
                launchAtLogin.set(loaded.login());
                backups.setAll(loaded.backups());
                backupStatus.set(describeBackups(loaded.backups()));
            } finally {
                loading = false;
            }
        });
    }

    // ---------- Data ----------

    /** Backups, newest first. */
    public ObservableList<BackupService.Backup> backups() {
        return backups;
    }

    /** "Last backup: Today, 3:30 PM · 4 kept". */
    public ReadOnlyStringProperty backupStatusProperty() {
        return backupStatus.getReadOnlyProperty();
    }

    /** The outcome of the last data action, e.g. "Exported 12 tasks, … to backup.json". */
    public ReadOnlyStringProperty dataMessageProperty() {
        return dataMessage.getReadOnlyProperty();
    }

    /** "schedule-tracker-2026-11-17", the default name offered when saving exports. */
    public String suggestedFileName() {
        return "schedule-tracker-" + LocalDate.now(clock);
    }

    public CompletableFuture<Void> exportJson(Path target) {
        return perform(() -> data.export().exportJson(target))
                .thenAccept(snapshot -> dataMessage.set("Exported " + snapshot.summary() + " to " + target.getFileName() + "."));
    }

    public CompletableFuture<Void> exportTimeEntriesCsv(Path target) {
        return perform(() -> data.export().exportTimeEntriesCsv(target))
                .thenRun(() -> dataMessage.set("Exported time entries to " + target.getFileName() + "."));
    }

    public CompletableFuture<Void> exportTasksCsv(Path target) {
        return perform(() -> data.export().exportTasksCsv(target))
                .thenRun(() -> dataMessage.set("Exported tasks to " + target.getFileName() + "."));
    }

    /** Reads and validates in the background; nothing changes until {@link #applyImport} is called. */
    public CompletableFuture<ImportCheck> checkImport(Path file) {
        return ui.background().read(() -> {
            try {
                return (ImportCheck) new ImportCheck.Valid(data.importer().read(file));
            } catch (ImportRejectedException e) {
                return new ImportCheck.Rejected(e.problems());
            }
        }).whenCompleteAsync((result, failure) -> {
            if (failure != null) {
                ui.errors().report(failure);
            }
        }, ui.fx());
    }

    public CompletableFuture<Void> applyImport(DataSnapshot snapshot) {
        return perform(() -> data.importer().replaceAll(snapshot))
                .thenRun(() -> dataMessage.set("Imported " + snapshot.summary()
                        + ". Your previous data was backed up first."));
    }

    public CompletableFuture<Void> backUpNow() {
        return perform(() -> data.backups().create(BackupService.Kind.MANUAL))
                .thenAccept(backup -> {
                    dataMessage.set("Backed up to " + backup.file().getFileName() + ".");
                    invalidate();
                });
    }

    public CompletableFuture<Void> restore(Path file) {
        return perform(() -> data.backups().restore(file))
                .thenRun(() -> dataMessage.set("Restored " + file.getFileName()
                        + ". Your data from before the restore was backed up first."));
    }

    /** "Tue, Nov 17, 3:30 PM · Automatic · 84 KB". */
    public String describe(BackupService.Backup backup) {
        ZonedDateTime at = backup.createdAt().atZone(clock.getZone());
        String kind = switch (backup.kind()) {
            case AUTO -> "Automatic";
            case MANUAL -> "Manual";
            case PRE_IMPORT -> "Before import";
            case PRE_RESTORE -> "Before restore";
        };
        return Formats.shortDate(at.toLocalDate(), LocalDate.now(clock)) + ", " + Formats.time(at.toLocalTime())
                + "  \u00B7  " + kind + "  \u00B7  " + Math.max(1, backup.sizeBytes() / 1024) + " KB";
    }

    private String describeBackups(List<BackupService.Backup> list) {
        if (list.isEmpty()) {
            return "No backups yet. One is made automatically every day.";
        }
        ZonedDateTime at = list.getFirst().createdAt().atZone(clock.getZone());
        return "Last backup: " + Formats.shortDate(at.toLocalDate(), LocalDate.now(clock)) + ", "
                + Formats.time(at.toLocalTime()) + "  \u00B7  " + list.size() + " kept";
    }

    private void persist(BooleanProperty property, app.service.settings.Setting<Boolean> setting) {
        property.addListener((obs, old, now) -> {
            if (!loading) {
                perform(() -> settings.set(setting, now));
            }
        });
    }

    public ObjectProperty<ThemePreference> themeProperty() {
        return theme;
    }

    public String dataFolder() {
        return dataFolder.toString();
    }

    public void revealDataFolder() {
        ui.background().read(() -> reveal.accept(dataFolder))
                .exceptionallyAsync(failure -> {
                    ui.errors().report(failure);
                    return null;
                }, ui.fx());
    }
}
