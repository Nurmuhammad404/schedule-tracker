package app.repository;

/** A write rejected by a database constraint. */
public class ConstraintViolationException extends DataAccessException {

    public enum Kind { UNIQUE, FOREIGN_KEY, CHECK, NOT_NULL, OTHER }

    private final Kind kind;

    public ConstraintViolationException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
