package app.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/** Marks one occurrence done. {@code occurrenceDate} is the original (rule-generated) date. */
public record Completion(TaskId taskId, LocalDate occurrenceDate, Instant completedAt) {

    public Completion {
        Objects.requireNonNull(taskId, "taskId");
        Objects.requireNonNull(occurrenceDate, "occurrenceDate");
        completedAt = Checks.millis(completedAt, "completedAt");
    }
}
