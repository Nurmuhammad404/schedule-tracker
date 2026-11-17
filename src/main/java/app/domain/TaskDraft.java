package app.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** A task that has not been stored yet. {@code categoryId} and {@code plannedDuration} may be null. */
public record TaskDraft(
        CategoryId categoryId,
        String title,
        String notes,
        Schedule schedule,
        Duration plannedDuration,
        int sortOrder) {

    public TaskDraft {
        title = Checks.requireText(title, "title");
        notes = Checks.textOrEmpty(notes);
        Objects.requireNonNull(schedule, "schedule");
        plannedDuration = Checks.plannedDurationOrNull(plannedDuration);
    }

    public Task toTask(TaskId id, Instant now) {
        return new Task(id, categoryId, title, notes, schedule, plannedDuration, sortOrder, false, now, now);
    }
}
