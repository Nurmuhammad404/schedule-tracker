package app.domain;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * When a task happens: a start date, an optional wall-clock start time, a recurrence rule, and
 * per-occurrence overrides keyed by original date. Overrides whose date the rule does not generate
 * (for example after the rule was edited) are kept but have no effect.
 *
 * @param startTime null for an all-day task
 */
public record Schedule(
        LocalDate startDate,
        LocalTime startTime,
        Recurrence recurrence,
        Map<LocalDate, OccurrenceOverride> overrides) {

    public Schedule {
        Objects.requireNonNull(startDate, "startDate");
        Checks.wholeMinutesOrNull(startTime, "startTime");
        Objects.requireNonNull(recurrence, "recurrence");
        if (recurrence.end() instanceof RecurrenceEnd.Until until && until.date().isBefore(startDate)) {
            throw new IllegalArgumentException("Recurrence ends " + until.date() + ", before start " + startDate);
        }
        overrides = overrides == null ? Map.of() : Map.copyOf(overrides);
        overrides.forEach((date, override) -> {
            if (!date.equals(override.originalDate())) {
                throw new IllegalArgumentException("Override keyed by " + date + " is for " + override.originalDate());
            }
        });
    }

    public static Schedule once(LocalDate date) {
        return new Schedule(date, null, Recurrence.NONE, Map.of());
    }

    public static Schedule once(LocalDate date, LocalTime startTime) {
        return new Schedule(date, startTime, Recurrence.NONE, Map.of());
    }

    public static Schedule repeating(LocalDate startDate, Recurrence recurrence) {
        return new Schedule(startDate, null, recurrence, Map.of());
    }

    public static Schedule repeating(LocalDate startDate, LocalTime startTime, Recurrence recurrence) {
        return new Schedule(startDate, startTime, recurrence, Map.of());
    }

    public Schedule withRecurrence(Recurrence newRecurrence) {
        return new Schedule(startDate, startTime, newRecurrence, overrides);
    }

    public Schedule withOverride(OccurrenceOverride override) {
        Map<LocalDate, OccurrenceOverride> copy = new HashMap<>(overrides);
        copy.put(override.originalDate(), override);
        return new Schedule(startDate, startTime, recurrence, copy);
    }

    public Schedule withoutOverride(LocalDate originalDate) {
        Map<LocalDate, OccurrenceOverride> copy = new HashMap<>(overrides);
        copy.remove(originalDate);
        return new Schedule(startDate, startTime, recurrence, copy);
    }
}
