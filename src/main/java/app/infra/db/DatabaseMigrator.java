package app.infra.db;

import java.util.Objects;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Applies the Flyway migrations under {@code classpath:db/migration}. */
public final class DatabaseMigrator {

    private static final Logger log = LoggerFactory.getLogger(DatabaseMigrator.class);
    static final String LOCATION = "classpath:db/migration";

    private DatabaseMigrator() {
    }

    public static MigrateResult migrate(DataSource dataSource) {
        return migrate(dataSource, null);
    }

    /** Migrates up to {@code targetVersion} (null for latest); tests use it to build older schemas. */
    public static MigrateResult migrate(DataSource dataSource, String targetVersion) {
        Objects.requireNonNull(dataSource, "dataSource");
        MigrateResult result = flyway(dataSource, targetVersion).migrate();
        log.info("Database schema at version {} ({} migration(s) applied)",
                result.targetSchemaVersion != null ? result.targetSchemaVersion : result.initialSchemaVersion,
                result.migrationsExecuted);
        return result;
    }

    /** The newest schema version shipped with this build, e.g. "3". */
    public static String latestVersion(DataSource dataSource) {
        var all = flyway(dataSource, null).info().all();
        return all[all.length - 1].getVersion().getVersion();
    }

    private static Flyway flyway(DataSource dataSource, String targetVersion) {
        var config = Flyway.configure()
                .dataSource(dataSource)
                .locations(LOCATION)
                .failOnMissingLocations(true)
                .validateMigrationNaming(true)
                .cleanDisabled(true);
        if (targetVersion != null) {
            config.target(targetVersion);
        }
        return config.load();
    }
}
