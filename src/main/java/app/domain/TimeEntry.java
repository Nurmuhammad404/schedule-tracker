package app.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** A tracked span of work. {@code endedAt} is null while the timer is running. */
public record TimeEntry(
        TimeEntryId id,
        TaskId taskId,
        Instant startedAt,
        Instant endedAt,
        String note,
        Instant createdAt,
        Instant updatedAt) {

    public TimeEntry {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(taskId, "taskId");
        startedAt = Checks.millis(startedAt, "startedAt");
        endedAt = Checks.millisOrNull(endedAt);
        if (endedAt != null && endedAt.isBefore(startedAt)) {
            throw new IllegalArgumentException("endedAt " + endedAt + " is before startedAt " + startedAt);
        }
        note = Checks.textOrEmpty(note);
        createdAt = Checks.millis(createdAt, "createdAt");
        updatedAt = Checks.millis(updatedAt, "updatedAt");
    }

    public boolean isRunning() {
        return endedAt == null;
    }

    /** Elapsed time; for a running entry measured up to {@code now}, never negative under clock skew. */
    public Duration duration(Instant now) {
        Instant end = endedAt != null ? endedAt : now;
        Duration elapsed = Duration.between(startedAt, end);
        return elapsed.isNegative() ? Duration.ZERO : elapsed;
    }

    public TimeEntry withUpdatedAt(Instant instant) {
        return new TimeEntry(id, taskId, startedAt, endedAt, note, createdAt, instant);
    }
}
