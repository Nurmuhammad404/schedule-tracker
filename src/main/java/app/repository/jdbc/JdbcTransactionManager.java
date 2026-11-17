package app.repository.jdbc;

import app.infra.db.SqliteConnectionProvider;
import app.infra.db.SqliteConnectionProvider.Mode;
import app.repository.TransactionManager;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Binds one connection per thread for the duration of the outermost transaction. */
public final class JdbcTransactionManager implements TransactionManager {

    private static final Logger log = LoggerFactory.getLogger(JdbcTransactionManager.class);

    private record Bound(Connection connection, Mode mode, List<Runnable> afterCommit) {
    }

    private final SqliteConnectionProvider connections;
    private final ThreadLocal<Bound> current = new ThreadLocal<>();

    public JdbcTransactionManager(SqliteConnectionProvider connections) {
        this.connections = Objects.requireNonNull(connections, "connections");
    }

    @Override
    public <T> T inTransaction(Supplier<T> work) {
        return execute(Mode.WRITE, work);
    }

    @Override
    public <T> T readOnly(Supplier<T> work) {
        return execute(Mode.READ, work);
    }

    @Override
    public void afterCommit(Runnable action) {
        Objects.requireNonNull(action, "action");
        Bound bound = current.get();
        if (bound == null) {
            runCallback(action);
        } else {
            bound.afterCommit().add(action);
        }
    }

    /** For repositories: runs {@code work} on the bound connection, or in a new read transaction. */
    <T> T read(SqlFunction<Connection, T> work) {
        return withConnection(Mode.READ, work);
    }

    /** For repositories: runs {@code work} on the bound connection, or in a new write transaction. */
    <T> T write(SqlFunction<Connection, T> work) {
        return withConnection(Mode.WRITE, work);
    }

    private <T> T withConnection(Mode mode, SqlFunction<Connection, T> work) {
        return execute(mode, () -> {
            try {
                return work.apply(current.get().connection());
            } catch (SQLException e) {
                throw SqlErrors.translate(e);
            }
        });
    }

    private <T> T execute(Mode mode, Supplier<T> work) {
        Objects.requireNonNull(work, "work");
        Bound outer = current.get();
        if (outer != null) {
            if (mode == Mode.WRITE && outer.mode() == Mode.READ) {
                throw new IllegalStateException("Cannot write inside a read-only transaction");
            }
            return work.get();
        }

        Connection connection;
        try {
            connection = connections.acquire(mode);
        } catch (SQLException e) {
            throw SqlErrors.translate(e);
        }
        Bound bound = new Bound(connection, mode, new ArrayList<>());
        boolean committed = false;
        T result;
        try {
            // sqlite-jdbc issues BEGIN DEFERRED/IMMEDIATE here, per the connection's configured mode.
            connection.setAutoCommit(false);
            current.set(bound);
            result = work.get();
            connection.commit();
            committed = true;
        } catch (SQLException e) {
            throw SqlErrors.translate(e);
        } finally {
            current.remove();
            if (!committed) {
                rollbackQuietly(connection);
            }
            // sqlite-jdbc opens the next transaction right after commit/rollback; returning to
            // auto-commit ends it so no lock is held while the connection sits idle.
            restoreAutoCommit(connection);
            connections.release(mode, connection);
        }
        bound.afterCommit().forEach(JdbcTransactionManager::runCallback);
        return result;
    }

    /** A failing listener must not make a committed transaction look failed. */
    private static void runCallback(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.error("After-commit action failed", e);
        }
    }

    private static void rollbackQuietly(Connection connection) {
        try {
            connection.rollback();
        } catch (SQLException e) {
            log.warn("Rollback failed", e);
        }
    }

    private static void restoreAutoCommit(Connection connection) {
        try {
            connection.setAutoCommit(true);
        } catch (SQLException e) {
            log.warn("Could not restore auto-commit; the connection will be discarded", e);
        }
    }
}
