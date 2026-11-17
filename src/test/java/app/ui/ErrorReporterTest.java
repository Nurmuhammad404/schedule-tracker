package app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import app.repository.ConstraintViolationException;
import app.repository.EntityNotFoundException;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;

class ErrorReporterTest {

    private final ErrorReporter errors = new ErrorReporter();

    @Test
    void unwrapsAsyncWrappersAndMapsKnownFailures() {
        errors.report(new CompletionException(new EntityNotFoundException("Task", 1)));
        assertThat(errors.messageProperty().get()).isEqualTo("That item no longer exists.");

        errors.report(new ConstraintViolationException(ConstraintViolationException.Kind.UNIQUE, "x", null));
        assertThat(errors.messageProperty().get()).contains("already exists");

        errors.report(new IllegalArgumentException("Gym has no occurrence on 2026-03-03"));
        assertThat(errors.messageProperty().get()).isEqualTo("Gym has no occurrence on 2026-03-03");

        errors.report(new IllegalStateException("internal detail"));
        assertThat(errors.messageProperty().get()).doesNotContain("internal detail");
    }

    @Test
    void dismissClearsTheMessage() {
        errors.report(new IllegalArgumentException("x"));

        errors.dismiss();

        assertThat(errors.messageProperty().get()).isEmpty();
    }
}
