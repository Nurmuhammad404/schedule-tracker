package app.repository.jdbc;

import app.repository.DataWipe;
import java.sql.Statement;
import java.util.List;
import java.util.Objects;

public final class JdbcDataWipe implements DataWipe {

    /** Children first, although ON DELETE CASCADE would cover most of this. */
    private static final List<String> TABLES = List.of(
            "time_entries", "completions", "occurrence_overrides", "recurrence_rules", "tasks",
            "weekly_goals", "categories", "settings");

    private final JdbcTransactionManager tx;

    public JdbcDataWipe(JdbcTransactionManager tx) {
        this.tx = Objects.requireNonNull(tx, "tx");
    }

    @Override
    public void deleteAll() {
        tx.write(c -> {
            try (Statement s = c.createStatement()) {
                for (String table : TABLES) {
                    s.executeUpdate("DELETE FROM " + table);
                }
            }
            return null;
        });
    }
}
