package app.domain;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.Optional;

/**
 * One concrete instance of a task on a date. Times are wall-clock; they only become instants when
 * placed in a zone, so a 09:00 series stays at 09:00 across DST changes.
 *
 * @param originalDate    the rule-generated date that identifies this occurrence
 * @param date            where it actually falls (differs from originalDate after a move)
 * @param startTime       null for all-day
 * @param plannedDuration null when unplanned
 */
public record Occurrence(
        TaskId taskId,
        LocalDate originalDate,
        LocalDate date,
        LocalTime startTime,
        Duration plannedDuration,
        boolean moved) {

    public Occurrence {
        Objects.requireNonNull(taskId, "taskId");
        Objects.requireNonNull(originalDate, "originalDate");
        Objects.requireNonNull(date, "date");
    }

    public boolean isAllDay() {
        return startTime == null;
    }

    /**
     * The start instant in {@code zone}. A time inside a DST gap moves forward by the gap length
     * (02:30 becomes 03:30); a time inside an overlap uses the earlier offset.
     */
    public Optional<ZonedDateTime> start(ZoneId zone) {
        return startTime == null ? Optional.empty() : Optional.of(ZonedDateTime.of(date, startTime, zone));
    }

    /** Start plus planned duration as elapsed time, so a 1h block always lasts 60 real minutes. */
    public Optional<ZonedDateTime> end(ZoneId zone) {
        return plannedDuration == null ? Optional.empty() : start(zone).map(s -> s.plus(plannedDuration));
    }
}
