package app.ui;

import app.repository.ConstraintViolationException;
import app.repository.EntityNotFoundException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Turns background failures into one user-facing message shown by the shell. FX thread only. */
public final class ErrorReporter {

    private static final Logger log = LoggerFactory.getLogger(ErrorReporter.class);

    private final ReadOnlyStringWrapper message = new ReadOnlyStringWrapper(this, "message", "");

    public void report(Throwable failure) {
        Throwable cause = unwrap(failure);
        log.warn("Operation failed", cause);
        message.set(describe(cause));
    }

    public void dismiss() {
        message.set("");
    }

    public ReadOnlyStringProperty messageProperty() {
        return message.getReadOnlyProperty();
    }

    public static Throwable unwrap(Throwable failure) {
        Throwable current = failure;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    static String describe(Throwable cause) {
        return switch (cause) {
            case ConstraintViolationException c when c.kind() == ConstraintViolationException.Kind.UNIQUE ->
                    "That would duplicate something that already exists.";
            case EntityNotFoundException e -> "That item no longer exists.";
            case IllegalArgumentException e when e.getMessage() != null -> e.getMessage();
            default -> "Something went wrong. Details are in the log.";
        };
    }
}
