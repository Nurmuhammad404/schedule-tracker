package app.infra;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Filesystem locations used by the app, following macOS conventions.
 * <p>
 * {@code -Dscheduletracker.dataDir} and {@code -Dscheduletracker.logDir} override the defaults,
 * which keeps development runs away from real user data. The log default must stay in sync with
 * {@code logback.xml}.
 */
public record AppPaths(Path dataDir, Path logDir) {

    public static final String APP_DIR_NAME = "ScheduleTracker";
    public static final String DATA_DIR_PROPERTY = "scheduletracker.dataDir";
    public static final String LOG_DIR_PROPERTY = "scheduletracker.logDir";

    private static final String DATABASE_FILE_NAME = "schedule.db";
    private static final String BACKUPS_DIR_NAME = "backups";

    public AppPaths {
        Objects.requireNonNull(dataDir, "dataDir");
        Objects.requireNonNull(logDir, "logDir");
        dataDir = dataDir.toAbsolutePath().normalize();
        logDir = logDir.toAbsolutePath().normalize();
    }

    public static AppPaths forCurrentUser() {
        AppPaths defaults = underHome(Path.of(System.getProperty("user.home")));
        return new AppPaths(
                pathProperty(DATA_DIR_PROPERTY, defaults.dataDir()),
                pathProperty(LOG_DIR_PROPERTY, defaults.logDir()));
    }

    public static AppPaths underHome(Path home) {
        Path library = home.resolve("Library");
        return new AppPaths(
                library.resolve("Application Support").resolve(APP_DIR_NAME),
                library.resolve("Logs").resolve(APP_DIR_NAME));
    }

    public Path databaseFile() {
        return dataDir.resolve(DATABASE_FILE_NAME);
    }

    public Path backupsDir() {
        return dataDir.resolve(BACKUPS_DIR_NAME);
    }

    public AppPaths ensureDirectories() throws IOException {
        Files.createDirectories(dataDir);
        Files.createDirectories(backupsDir());
        Files.createDirectories(logDir);
        return this;
    }

    private static Path pathProperty(String key, Path fallback) {
        String value = System.getProperty(key);
        return value == null || value.isBlank() ? fallback : Path.of(value);
    }
}
