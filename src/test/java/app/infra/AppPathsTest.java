package app.infra;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AppPathsTest {

    @TempDir
    Path home;

    @Test
    void followsMacOsConventionsUnderHome() {
        AppPaths paths = AppPaths.underHome(home);

        assertThat(paths.dataDir()).isEqualTo(home.resolve("Library/Application Support/ScheduleTracker"));
        assertThat(paths.logDir()).isEqualTo(home.resolve("Library/Logs/ScheduleTracker"));
        assertThat(paths.databaseFile()).isEqualTo(paths.dataDir().resolve("schedule.db"));
        assertThat(paths.backupsDir()).isEqualTo(paths.dataDir().resolve("backups"));
    }

    @Test
    void ensureDirectoriesCreatesAllDirectoriesAndIsIdempotent() throws Exception {
        AppPaths paths = AppPaths.underHome(home);

        paths.ensureDirectories();
        paths.ensureDirectories();

        assertThat(paths.dataDir()).isDirectory();
        assertThat(paths.backupsDir()).isDirectory();
        assertThat(paths.logDir()).isDirectory();
    }

    @Test
    void normalizesToAbsolutePaths() {
        AppPaths paths = new AppPaths(Path.of("a/../data"), Path.of("logs"));

        assertThat(paths.dataDir()).isAbsolute().isEqualTo(Path.of("data").toAbsolutePath());
        assertThat(paths.logDir()).isAbsolute().isEqualTo(Path.of("logs").toAbsolutePath());
    }
}
