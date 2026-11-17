package app.repository.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JdbcSettingsRepositoryTest {

    @TempDir
    Path dir;

    private TestDatabase db;

    @BeforeEach
    void setUp() {
        db = TestDatabase.in(dir);
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    @Test
    void putUpsertsAndFindReadsBack() {
        assertThat(db.settings.find("appearance.theme")).isEmpty();

        db.settings.put("appearance.theme", "DARK");
        db.settings.put("appearance.theme", "LIGHT");
        db.settings.put("limits.daily", "480");

        assertThat(db.settings.find("appearance.theme")).contains("LIGHT");
        assertThat(db.settings.findAll()).containsExactly(
                java.util.Map.entry("appearance.theme", "LIGHT"), java.util.Map.entry("limits.daily", "480"));
    }
}
