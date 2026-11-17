package app.infra.db;

import java.nio.file.Path;
import java.util.Objects;
import javax.sql.DataSource;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

/** Builds SQLite data sources with the per-connection settings every connection must carry. */
public final class SqliteDataSourceFactory {

    public static final int BUSY_TIMEOUT_MILLIS = 5_000;

    private SqliteDataSourceFactory() {
    }

    /** A data source whose explicit transactions start with {@code BEGIN IMMEDIATE}. */
    public static DataSource create(Path databaseFile) {
        return create(databaseFile, SQLiteConfig.TransactionMode.IMMEDIATE);
    }

    public static DataSource create(Path databaseFile, SQLiteConfig.TransactionMode transactionMode) {
        Objects.requireNonNull(databaseFile, "databaseFile");
        Objects.requireNonNull(transactionMode, "transactionMode");

        SQLiteConfig config = new SQLiteConfig();
        config.enforceForeignKeys(true);
        config.setJournalMode(SQLiteConfig.JournalMode.WAL);
        // NORMAL is corruption-safe under WAL; at worst the last commit is lost on power failure.
        config.setSynchronous(SQLiteConfig.SynchronousMode.NORMAL);
        config.setBusyTimeout(BUSY_TIMEOUT_MILLIS);
        // Writers must use IMMEDIATE: a DEFERRED transaction that reads and then writes can fail with
        // SQLITE_BUSY without the busy handler ever being consulted. Readers use DEFERRED so they never
        // take the write lock.
        config.setTransactionMode(transactionMode);

        SQLiteDataSource dataSource = new SQLiteDataSource(config);
        dataSource.setUrl("jdbc:sqlite:" + databaseFile.toAbsolutePath());
        return dataSource;
    }
}
