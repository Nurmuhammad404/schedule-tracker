package app.infra.db;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.sqlite.SQLiteConfig;

/**
 * Hands out SQLite connections configured by {@link SqliteDataSourceFactory} and keeps a few idle
 * ones per mode. Reusing connections avoids re-running the setup pragmas on every transaction, and
 * avoids a checkpoint plus WAL-file deletion each time the last connection closes.
 */
public final class SqliteConnectionProvider implements AutoCloseable {

    public enum Mode { READ, WRITE }

    private static final Logger log = LoggerFactory.getLogger(SqliteConnectionProvider.class);
    private static final int MAX_IDLE_PER_MODE = 4;

    private final Path databaseFile;
    private final Map<Mode, DataSource> sources = new EnumMap<>(Mode.class);
    private final Map<Mode, Deque<Connection>> idle = new EnumMap<>(Mode.class);
    private boolean closed;

    public SqliteConnectionProvider(Path databaseFile) {
        this.databaseFile = databaseFile;
        sources.put(Mode.READ, SqliteDataSourceFactory.create(databaseFile, SQLiteConfig.TransactionMode.DEFERRED));
        sources.put(Mode.WRITE, SqliteDataSourceFactory.create(databaseFile, SQLiteConfig.TransactionMode.IMMEDIATE));
        for (Mode mode : Mode.values()) {
            idle.put(mode, new ArrayDeque<>());
        }
    }

    public Path databaseFile() {
        return databaseFile;
    }

    public Connection acquire(Mode mode) throws SQLException {
        Connection connection;
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("Connection provider is closed");
            }
            connection = idle.get(mode).pollFirst();
        }
        return connection != null ? connection : sources.get(mode).getConnection();
    }

    /** Returns a connection; it is kept only if it is open and outside any transaction. */
    public void release(Mode mode, Connection connection) {
        boolean reusable;
        try {
            reusable = !connection.isClosed() && connection.getAutoCommit();
        } catch (SQLException e) {
            reusable = false;
        }
        synchronized (this) {
            Deque<Connection> pool = idle.get(mode);
            if (reusable && !closed && pool.size() < MAX_IDLE_PER_MODE) {
                pool.addFirst(connection);
                return;
            }
        }
        closeQuietly(connection);
    }

    @Override
    public void close() {
        List<Connection> toClose = new ArrayList<>();
        synchronized (this) {
            closed = true;
            idle.values().forEach(pool -> {
                toClose.addAll(pool);
                pool.clear();
            });
        }
        toClose.forEach(SqliteConnectionProvider::closeQuietly);
    }

    private static void closeQuietly(Connection connection) {
        try {
            connection.close();
        } catch (SQLException e) {
            log.warn("Failed to close connection", e);
        }
    }
}
