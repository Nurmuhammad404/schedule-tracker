package app.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * A task and its schedule.
 *
 * @param categoryId      null when uncategorized
 * @param plannedDuration planned time per occurrence in whole minutes; null when unplanned
 */
public record Task(
        TaskId id,
        CategoryId categoryId,
        String title,
        String notes,
        Schedule schedule,
        Duration plannedDuration,
        int sortOrder,
        boolean archived,
        Instant createdAt,
        Instant updatedAt) {

    public static final Duration MAX_PLANNED_DURATION = Checks.MAX_PLANNED_DURATION;

    public Task {
        Objects.requireNonNull(id, "id");
        title = Checks.requireText(title, "title");
        notes = Checks.textOrEmpty(notes);
        Objects.requireNonNull(schedule, "schedule");
        plannedDuration = Checks.plannedDurationOrNull(plannedDuration);
        createdAt = Checks.millis(createdAt, "createdAt");
        updatedAt = Checks.millis(updatedAt, "updatedAt");
    }

    public boolean isRecurring() {
        return !(schedule.recurrence() instanceof Recurrence.None);
    }

    public Task withCategory(CategoryId newCategory) {
        return new Task(id, newCategory, title, notes, schedule, plannedDuration, sortOrder, archived, createdAt, updatedAt);
    }

    public Task withSortOrder(int newSortOrder) {
        return new Task(id, categoryId, title, notes, schedule, plannedDuration, newSortOrder, archived, createdAt, updatedAt);
    }

    public Task withArchived(boolean newArchived) {
        return new Task(id, categoryId, title, notes, schedule, plannedDuration, sortOrder, newArchived, createdAt, updatedAt);
    }

    public Task withSchedule(Schedule newSchedule) {
        return new Task(id, categoryId, title, notes, newSchedule, plannedDuration, sortOrder, archived, createdAt, updatedAt);
    }

    public Task withUpdatedAt(Instant instant) {
        return new Task(id, categoryId, title, notes, schedule, plannedDuration, sortOrder, archived, createdAt, instant);
    }
}
