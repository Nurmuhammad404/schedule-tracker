package app.domain;

import java.time.DayOfWeek;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * How a task repeats. Intervals count whole periods from the schedule's start date: days for
 * {@link Daily}, ISO weeks (Monday-based) for {@link Weekly}, and calendar months for {@link MonthlyByDay}.
 */
public sealed interface Recurrence {

    int MAX_INTERVAL = 999;

    None NONE = new None();

    RecurrenceEnd end();

    Recurrence withEnd(RecurrenceEnd end);

    record None() implements Recurrence {
        @Override
        public RecurrenceEnd end() {
            return RecurrenceEnd.NEVER;
        }

        @Override
        public Recurrence withEnd(RecurrenceEnd end) {
            throw new UnsupportedOperationException("A non-repeating task has no end condition");
        }
    }

    record Daily(int interval, RecurrenceEnd end) implements Recurrence {
        public Daily {
            Checks.requireRange(interval, 1, MAX_INTERVAL, "interval");
            Objects.requireNonNull(end, "end");
        }

        @Override
        public Daily withEnd(RecurrenceEnd newEnd) {
            return new Daily(interval, newEnd);
        }
    }

    record Weekly(int interval, Set<DayOfWeek> days, RecurrenceEnd end) implements Recurrence {
        public Weekly {
            Checks.requireRange(interval, 1, MAX_INTERVAL, "interval");
            Objects.requireNonNull(days, "days");
            if (days.isEmpty()) {
                throw new IllegalArgumentException("Weekly recurrence needs at least one weekday");
            }
            days = Collections.unmodifiableSet(EnumSet.copyOf(days));
            Objects.requireNonNull(end, "end");
        }

        /** The selected weekdays in ISO order, Monday first. */
        public List<DayOfWeek> orderedDays() {
            return List.copyOf(days);
        }

        @Override
        public Weekly withEnd(RecurrenceEnd newEnd) {
            return new Weekly(interval, days, newEnd);
        }
    }

    /**
     * Repeats on a day of the month. In months shorter than {@code dayOfMonth} the occurrence falls
     * on the last day of that month, so "the 31st" still happens in February and April.
     */
    record MonthlyByDay(int interval, int dayOfMonth, RecurrenceEnd end) implements Recurrence {
        public MonthlyByDay {
            Checks.requireRange(interval, 1, MAX_INTERVAL, "interval");
            Checks.requireRange(dayOfMonth, 1, 31, "dayOfMonth");
            Objects.requireNonNull(end, "end");
        }

        @Override
        public MonthlyByDay withEnd(RecurrenceEnd newEnd) {
            return new MonthlyByDay(interval, dayOfMonth, newEnd);
        }
    }

    static Daily daily() {
        return everyNDays(1);
    }

    static Daily everyNDays(int interval) {
        return new Daily(interval, RecurrenceEnd.NEVER);
    }

    static Weekly weekly(DayOfWeek first, DayOfWeek... rest) {
        return everyNWeeks(1, EnumSet.of(first, rest));
    }

    static Weekly everyNWeeks(int interval, Collection<DayOfWeek> days) {
        return new Weekly(interval, Set.copyOf(days), RecurrenceEnd.NEVER);
    }

    static MonthlyByDay monthlyOnDay(int dayOfMonth) {
        return everyNMonthsOnDay(1, dayOfMonth);
    }

    static MonthlyByDay everyNMonthsOnDay(int interval, int dayOfMonth) {
        return new MonthlyByDay(interval, dayOfMonth, RecurrenceEnd.NEVER);
    }
}
