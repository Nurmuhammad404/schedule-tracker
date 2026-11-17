package app.domain;

import java.time.Instant;
import java.util.Objects;

/** A time entry that has not been stored yet. {@code endedAt} is null for a running timer. */
public record TimeEntryDraft(TaskId taskId, Instant startedAt, Instant endedAt, String note) {

    public TimeEntryDraft {
        Objects.requireNonNull(taskId, "taskId");
        startedAt = Checks.millis(startedAt, "startedAt");
        endedAt = Checks.millisOrNull(endedAt);
        if (endedAt != null && endedAt.isBefore(startedAt)) {
            throw new IllegalArgumentException("endedAt " + endedAt + " is before startedAt " + startedAt);
        }
        note = Checks.textOrEmpty(note);
    }

    public TimeEntry toTimeEntry(TimeEntryId id, Instant now) {
        return new TimeEntry(id, taskId, startedAt, endedAt, note, now, now);
    }
}
