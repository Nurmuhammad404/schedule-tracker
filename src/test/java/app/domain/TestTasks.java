package app.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

public final class TestTasks {

    public static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

    private TestTasks() {
    }

    public static Task task(Schedule schedule) {
        return task(1, schedule, null);
    }

    public static Task task(long id, Schedule schedule, Duration plannedDuration) {
        return new Task(TaskId.of(id), null, "Task " + id, "", schedule, plannedDuration, 0, false, T0, T0);
    }

    public static LocalDate d(String iso) {
        return LocalDate.parse(iso);
    }
}
