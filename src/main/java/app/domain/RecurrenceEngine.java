package app.domain;

import static java.time.temporal.ChronoUnit.DAYS;
import static java.time.temporal.ChronoUnit.MONTHS;
import static java.time.temporal.ChronoUnit.WEEKS;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Expands a task's schedule into concrete occurrences. Pure and stateless; works on
 * {@link LocalDate}s only, so time zones and DST cannot affect which dates are generated.
 *
 * <p>Semantics:
 * <ul>
 *   <li>End conditions apply to original dates. {@code Count} is consumed by skipped occurrences too.</li>
 *   <li>A move is reported where it lands: it appears in a range containing its new date even when
 *       its original date lies outside, and disappears from a range containing only its original date.</li>
 *   <li>Overrides for dates the rule does not generate are ignored.</li>
 * </ul>
 */
public final class RecurrenceEngine {

    private static final Comparator<Occurrence> ORDER = Comparator
            .comparing(Occurrence::date)
            .thenComparing(Occurrence::startTime, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(Occurrence::originalDate);

    /** Occurrences whose actual date is within {@code [from, to]} (inclusive), ordered by date and time. */
    public List<Occurrence> occurrences(Task task, LocalDate from, LocalDate to) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from " + from + " is after to " + to);
        }

        Schedule schedule = task.schedule();
        List<Occurrence> result = new ArrayList<>();

        for (LocalDate original : originalDates(schedule, from, to)) {
            switch (schedule.overrides().get(original)) {
                case null -> result.add(regular(task, original));
                case OccurrenceOverride.Skip skip -> { }
                case OccurrenceOverride.Move move -> {
                    if (within(move.newDate(), from, to)) {
                        result.add(moved(task, move));
                    }
                }
            }
        }

        for (OccurrenceOverride override : schedule.overrides().values()) {
            if (override instanceof OccurrenceOverride.Move move
                    && within(move.newDate(), from, to)
                    && !within(move.originalDate(), from, to)
                    && generates(schedule, move.originalDate())) {
                result.add(moved(task, move));
            }
        }

        result.sort(ORDER);
        return List.copyOf(result);
    }

    /** Whether the rule (ignoring overrides) produces an occurrence on {@code date}. */
    public boolean generates(Schedule schedule, LocalDate date) {
        return !originalDates(schedule, date, date).isEmpty();
    }

    static List<LocalDate> originalDates(Schedule schedule, LocalDate from, LocalDate to) {
        Recurrence recurrence = schedule.recurrence();
        LocalDate start = schedule.startDate();
        LocalDate last = recurrence.end() instanceof RecurrenceEnd.Until until && until.date().isBefore(to)
                ? until.date()
                : to;
        if (last.isBefore(start) || last.isBefore(from)) {
            return List.of();
        }

        int limit = recurrence.end() instanceof RecurrenceEnd.Count count ? count.occurrences() : Integer.MAX_VALUE;
        // With a count, occurrences before `from` use up the budget, so walk from the start;
        // otherwise jump straight to the period containing `from`.
        LocalDate seekTo = limit == Integer.MAX_VALUE ? from : start;
        Cursor cursor = cursor(recurrence, start, seekTo);

        List<LocalDate> dates = new ArrayList<>();
        for (int generated = 0; generated < limit; generated++) {
            LocalDate date = cursor.next();
            if (date == null || date.isAfter(last)) {
                break;
            }
            if (!date.isBefore(from)) {
                dates.add(date);
            }
        }
        return dates;
    }

    private static Occurrence regular(Task task, LocalDate date) {
        return new Occurrence(task.id(), date, date, task.schedule().startTime(), task.plannedDuration(), false);
    }

    private static Occurrence moved(Task task, OccurrenceOverride.Move move) {
        LocalTime time = move.newStartTime() != null ? move.newStartTime() : task.schedule().startTime();
        return new Occurrence(task.id(), move.originalDate(), move.newDate(), time, task.plannedDuration(), true);
    }

    private static boolean within(LocalDate date, LocalDate from, LocalDate to) {
        return !date.isBefore(from) && !date.isAfter(to);
    }

    /** Index of the last period starting at or before {@code distance}, never negative. */
    private static long periodsToSkip(long distance, int interval) {
        return distance <= 0 ? 0 : distance / interval;
    }

    /** Yields the rule's dates in ascending order, all on or after the start date; null when exhausted. */
    private interface Cursor {
        LocalDate next();
    }

    private static Cursor cursor(Recurrence recurrence, LocalDate start, LocalDate seekTo) {
        return switch (recurrence) {
            case Recurrence.None none -> new SingleCursor(start);
            case Recurrence.Daily daily -> new DailyCursor(daily.interval(), start, seekTo);
            case Recurrence.Weekly weekly -> new WeeklyCursor(weekly, start, seekTo);
            case Recurrence.MonthlyByDay monthly -> new MonthlyCursor(monthly, start, seekTo);
        };
    }

    private static final class SingleCursor implements Cursor {
        private LocalDate date;

        SingleCursor(LocalDate date) {
            this.date = date;
        }

        @Override
        public LocalDate next() {
            LocalDate current = date;
            date = null;
            return current;
        }
    }

    private static final class DailyCursor implements Cursor {
        private final int interval;
        private LocalDate next;

        DailyCursor(int interval, LocalDate start, LocalDate seekTo) {
            this.interval = interval;
            this.next = start.plusDays(periodsToSkip(DAYS.between(start, seekTo), interval) * interval);
        }

        @Override
        public LocalDate next() {
            LocalDate current = next;
            next = next.plusDays(interval);
            return current;
        }
    }

    private static final class WeeklyCursor implements Cursor {
        private final int interval;
        private final List<DayOfWeek> days;
        private final LocalDate start;
        private LocalDate weekStart;
        private int dayIndex;

        WeeklyCursor(Recurrence.Weekly rule, LocalDate start, LocalDate seekTo) {
            this.interval = rule.interval();
            this.days = rule.orderedDays();
            this.start = start;
            LocalDate anchor = mondayOf(start);
            long weeks = WEEKS.between(anchor, mondayOf(seekTo));
            this.weekStart = anchor.plusWeeks(periodsToSkip(weeks, interval) * interval);
        }

        @Override
        public LocalDate next() {
            while (true) {
                if (dayIndex == days.size()) {
                    dayIndex = 0;
                    weekStart = weekStart.plusWeeks(interval);
                }
                LocalDate candidate = weekStart.plusDays(days.get(dayIndex++).ordinal());
                // Selected weekdays earlier in the start week than the start date are not part of the series.
                if (!candidate.isBefore(start)) {
                    return candidate;
                }
            }
        }

        private static LocalDate mondayOf(LocalDate date) {
            return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        }
    }

    private static final class MonthlyCursor implements Cursor {
        private final int interval;
        private final int dayOfMonth;
        private final LocalDate start;
        private YearMonth month;

        MonthlyCursor(Recurrence.MonthlyByDay rule, LocalDate start, LocalDate seekTo) {
            this.interval = rule.interval();
            this.dayOfMonth = rule.dayOfMonth();
            this.start = start;
            YearMonth anchor = YearMonth.from(start);
            long months = MONTHS.between(anchor, YearMonth.from(seekTo));
            this.month = anchor.plusMonths(periodsToSkip(months, interval) * interval);
        }

        @Override
        public LocalDate next() {
            while (true) {
                LocalDate candidate = month.atDay(Math.min(dayOfMonth, month.lengthOfMonth()));
                month = month.plusMonths(interval);
                if (!candidate.isBefore(start)) {
                    return candidate;
                }
            }
        }
    }
}
