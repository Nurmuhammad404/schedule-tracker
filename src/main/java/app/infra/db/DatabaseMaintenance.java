package app.infra.db;

import app.infra.db.SqliteConnectionProvider.Mode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

/**
 * Whole-database operations on the live file, safe while the app runs.
 * <ul>
 *   <li>Backups use {@code VACUUM INTO}: a consistent, compacted copy taken without stopping writers.</li>
 *   <li>Restore uses SQLite's online backup API into the live database (sqlite-jdbc's {@code restore from}),
 *       so pooled connections stay valid and immediately see the restored content.</li>
 * </ul>
 * Callers serialize these with other writes (the app's single write thread).
 */
public final class DatabaseMaintenance {

    /** What a database file contains, read without modifying it. */
    public record FileInfo(boolean integrityOk, Optional<Integer> schemaVersion) {
    }

    private final SqliteConnectionProvider connections;
    private final DataSource migrationSource;

    public DatabaseMaintenance(SqliteConnectionProvider connections, DataSource migrationSource) {
        this.connections = Objects.requireNonNull(connections, "connections");
        this.migrationSource = Objects.requireNonNull(migrationSource, "migrationSource");
    }

    /** Writes a consistent copy of the live database to {@code target}, which must not exist. */
    public void backupTo(Path target) {
        withConnection(c -> {
            try (PreparedStatement ps = c.prepareStatement("VACUUM INTO ?")) {
                ps.setString(1, target.toAbsolutePath().toString());
                ps.execute();
            }
        });
    }

    /**
     * Replaces the live database's content with {@code source}, then migrates it to the current
     * schema. The source is first copied to a private file because sqlite-jdbc's restore command takes
     * the path as quoted text, and user-chosen paths may contain quote characters.
     */
    public void restoreFrom(Path source) {
        Path staging = connections.databaseFile().resolveSibling("restore-staging.db");
        try {
            Files.copy(source, staging, StandardCopyOption.REPLACE_EXISTING);
            withConnection(c -> {
                try (Statement s = c.createStatement()) {
                    s.executeUpdate("restore from \"" + staging.toAbsolutePath() + "\"");
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            try {
                Files.deleteIfExists(staging);
            } catch (IOException ignored) {
                // A leftover staging file is overwritten next time.
            }
        }
        DatabaseMigrator.migrate(migrationSource);
    }

    public String latestSchemaVersion() {
        return DatabaseMigrator.latestVersion(migrationSource);
    }

    /** Opens {@code file} read-only and reports integrity and the applied schema version, if any. */
    public static FileInfo inspect(Path file) {
        SQLiteConfig config = new SQLiteConfig();
        config.setReadOnly(true);
        SQLiteDataSource source = new SQLiteDataSource(config);
        source.setUrl("jdbc:sqlite:" + file.toAbsolutePath());
        try (Connection c = source.getConnection(); Statement s = c.createStatement()) {
            boolean ok;
            try (ResultSet rs = s.executeQuery("PRAGMA integrity_check")) {
                ok = rs.next() && "ok".equals(rs.getString(1));
            }
            Optional<Integer> version = Optional.empty();
            try (ResultSet rs = s.executeQuery("SELECT count(*) FROM sqlite_schema WHERE name = 'flyway_schema_history'")) {
                if (rs.next() && rs.getInt(1) == 1) {
                    try (ResultSet v = s.executeQuery(
                            "SELECT max(CAST(version AS INTEGER)) FROM flyway_schema_history WHERE success = 1")) {
                        if (v.next() && v.getObject(1) != null) {
                            version = Optional.of(v.getInt(1));
                        }
                    }
                }
            }
            return new FileInfo(ok, version);
        } catch (SQLException e) {
            // Not a database at all (or unreadable): treat as failed integrity.
            return new FileInfo(false, Optional.empty());
        }
    }

    @FunctionalInterface
    private interface SqlWork {
        void run(Connection connection) throws SQLException;
    }

    private void withConnection(SqlWork work) {
        try {
            Connection connection = connections.acquire(Mode.WRITE);
            try {
                work.run(connection);
            } finally {
                connections.release(Mode.WRITE, connection);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Database maintenance failed: " + e.getMessage(), e);
        }
    }
}
