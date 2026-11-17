package app.domain;

import static java.time.temporal.ChronoUnit.DAYS;
import static java.time.temporal.ChronoUnit.MONTHS;
import static java.time.temporal.ChronoUnit.WEEKS;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;

/**
 * Compares the engine, which seeks directly to the requested range, against a brute-force
 * day-by-day walk of each rule's definition, over randomized rules, end conditions, overrides and ranges.
 */
class RecurrenceEngineReferenceTest {

    private static final int CASES_PER_REPETITION = 200;
    private static final LocalDate EPOCH = LocalDate.of(2024, 1, 1);

    private final RecurrenceEngine engine = new RecurrenceEngine();

    @RepeatedTest(10)
    void matchesBruteForce(RepetitionInfo repetition) {
        Random random = new Random(31L * repetition.getCurrentRepetition());
        for (int i = 0; i < CASES_PER_REPETITION; i++) {
            LocalDate start = EPOCH.plusDays(random.nextInt(365 * 6));
            Recurrence recurrence = randomRecurrence(random, start);
            Schedule base = Schedule.repeating(start, LocalTime.of(random.nextInt(24), 0), recurrence);
            LocalDate from = start.plusDays(random.nextInt(860) - 60);
            LocalDate to = from.plusDays(random.nextInt(120));
            Schedule schedule = withRandomOverrides(random, base, from, to);
            Task task = TestTasks.task(schedule);

            List<Occurrence> actual = engine.occurrences(task, from, to);

            assertThat(actual)
                    .as("case %d: %s from %s to %s", i, schedule, from, to)
                    .isEqualTo(expected(task, from, to));
        }
    }

    private static Recurrence randomRecurrence(Random random, LocalDate start) {
        int interval = 1 + random.nextInt(5);
        Recurrence rule = switch (random.nextInt(4)) {
            case 0 -> Recurrence.NONE;
            case 1 -> Recurrence.everyNDays(interval);
            case 2 -> Recurrence.everyNWeeks(interval, randomWeekdays(random));
            default -> Recurrence.everyNMonthsOnDay(interval, 1 + random.nextInt(31));
        };
        if (rule instanceof Recurrence.None) {
            return rule;
        }
        return switch (random.nextInt(3)) {
            case 0 -> rule;
            case 1 -> rule.withEnd(RecurrenceEnd.until(start.plusDays(random.nextInt(400))));
            default -> rule.withEnd(RecurrenceEnd.count(1 + random.nextInt(40)));
        };
    }

    private static Set<DayOfWeek> randomWeekdays(Random random) {
        EnumSet<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        while (days.isEmpty()) {
            for (DayOfWeek day : DayOfWeek.values()) {
                if (random.nextInt(3) == 0) {
                    days.add(day);
                }
            }
        }
        return days;
    }

    private static Schedule withRandomOverrides(Random random, Schedule schedule, LocalDate from, LocalDate to) {
        // Bias override dates toward the queried window, with some landing far outside it.
        long span = DAYS.between(from, to) + 120;
        for (int n = random.nextInt(6); n > 0; n--) {
            LocalDate original = from.minusDays(60).plusDays(random.nextLong(span));
            OccurrenceOverride override = random.nextBoolean()
                    ? OccurrenceOverride.skip(original)
                    : OccurrenceOverride.move(original, from.minusDays(60).plusDays(random.nextLong(span)),
                    LocalTime.of(random.nextInt(24), 30));
            schedule = schedule.withOverride(override);
        }
        return schedule;
    }

    private static List<Occurrence> expected(Task task, LocalDate from, LocalDate to) {
        Schedule schedule = task.schedule();
        LocalDate horizon = schedule.overrides().keySet().stream().max(Comparator.naturalOrder())
                .filter(d -> d.isAfter(to)).orElse(to);

        Map<LocalDate, Occurrence> byOriginal = new HashMap<>();
        int generated = 0;
        for (LocalDate day = schedule.startDate(); !day.isAfter(horizon); day = day.plusDays(1)) {
            if (!matches(schedule, day)) {
                continue;
            }
            Recurrence recurrence = schedule.recurrence();
            if (recurrence.end() instanceof RecurrenceEnd.Until until && day.isAfter(until.date())) {
                break;
            }
            if (recurrence.end() instanceof RecurrenceEnd.Count count && generated == count.occurrences()) {
                break;
            }
            generated++;
            byOriginal.put(day, new Occurrence(task.id(), day, day, schedule.startTime(), task.plannedDuration(), false));
        }

        List<Occurrence> result = new ArrayList<>();
        byOriginal.forEach((original, occurrence) -> {
            Occurrence effective = switch (schedule.overrides().get(original)) {
                case null -> occurrence;
                case OccurrenceOverride.Skip skip -> null;
                case OccurrenceOverride.Move move -> new Occurrence(task.id(), original, move.newDate(),
                        move.newStartTime(), task.plannedDuration(), true);
            };
            if (effective != null && !effective.date().isBefore(from) && !effective.date().isAfter(to)) {
                result.add(effective);
            }
        });
        result.sort(Comparator.comparing(Occurrence::date)
                .thenComparing(Occurrence::startTime, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(Occurrence::originalDate));
        return result;
    }

    private static boolean matches(Schedule schedule, LocalDate day) {
        LocalDate start = schedule.startDate();
        return switch (schedule.recurrence()) {
            case Recurrence.None none -> day.equals(start);
            case Recurrence.Daily daily -> DAYS.between(start, day) % daily.interval() == 0;
            case Recurrence.Weekly weekly -> weekly.days().contains(day.getDayOfWeek())
                    && WEEKS.between(monday(start), monday(day)) % weekly.interval() == 0;
            case Recurrence.MonthlyByDay monthly -> {
                YearMonth month = YearMonth.from(day);
                yield MONTHS.between(YearMonth.from(start), month) % monthly.interval() == 0
                        && day.getDayOfMonth() == Math.min(monthly.dayOfMonth(), month.lengthOfMonth());
            }
        };
    }

    private static LocalDate monday(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }
}
