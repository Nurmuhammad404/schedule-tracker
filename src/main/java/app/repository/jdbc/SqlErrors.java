package app.repository.jdbc;

import app.repository.ConstraintViolationException;
import app.repository.ConstraintViolationException.Kind;
import app.repository.DataAccessException;
import java.sql.SQLException;
import org.sqlite.SQLiteException;

final class SqlErrors {

    private SqlErrors() {
    }

    static DataAccessException translate(SQLException e) {
        if (e instanceof SQLiteException sqlite) {
            Kind kind = switch (sqlite.getResultCode()) {
                case SQLITE_CONSTRAINT_UNIQUE, SQLITE_CONSTRAINT_PRIMARYKEY -> Kind.UNIQUE;
                case SQLITE_CONSTRAINT_FOREIGNKEY -> Kind.FOREIGN_KEY;
                case SQLITE_CONSTRAINT_CHECK -> Kind.CHECK;
                case SQLITE_CONSTRAINT_NOTNULL -> Kind.NOT_NULL;
                default -> sqlite.getResultCode().name().startsWith("SQLITE_CONSTRAINT") ? Kind.OTHER : null;
            };
            if (kind != null) {
                return new ConstraintViolationException(kind, e.getMessage(), e);
            }
        }
        return new DataAccessException(e.getMessage(), e);
    }
}
