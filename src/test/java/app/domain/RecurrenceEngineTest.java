package app.domain;

import static app.domain.TestTasks.d;
import static app.domain.TestTasks.task;
import static java.time.DayOfWeek.FRIDAY;
import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SUNDAY;
import static java.time.DayOfWeek.THURSDAY;
import static java.time.DayOfWeek.TUESDAY;
import static java.time.DayOfWeek.WEDNESDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class RecurrenceEngineTest {

    private final RecurrenceEngine engine = new RecurrenceEngine();

    private List<LocalDate> dates(Schedule schedule, String from, String to) {
        return engine.occurrences(task(schedule), d(from), d(to)).stream().map(Occurrence::date).toList();
    }

    private static List<LocalDate> ds(String... isoDates) {
        return Arrays.stream(isoDates).map(LocalDate::parse).toList();
    }

    @Test
    void rejectsInvertedRange() {
        assertThatThrownBy(() -> engine.occurrences(task(Schedule.once(d("2026-03-02"))), d("2026-03-05"), d("2026-03-01")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Nested
    class NonRepeating {

        @Test
        void occursOnceOnStartDate() {
            Schedule schedule = Schedule.once(d("2026-03-02"));

            assertThat(dates(schedule, "2026-01-01", "2026-12-31")).isEqualTo(ds("2026-03-02"));
            assertThat(dates(schedule, "2026-03-02", "2026-03-02")).isEqualTo(ds("2026-03-02"));
            assertThat(dates(schedule, "2026-03-03", "2026-12-31")).isEmpty();
            assertThat(dates(schedule, "2026-01-01", "2026-03-01")).isEmpty();
        }

        @Test
        void carriesTaskDetails() {
            Task task = task(7, Schedule.once(d("2026-03-02"), LocalTime.of(9, 30)), Duration.ofMinutes(90));

            assertThat(engine.occurrences(task, d("2026-03-02"), d("2026-03-02"))).containsExactly(
                    new Occurrence(TaskId.of(7), d("2026-03-02"), d("2026-03-02"), LocalTime.of(9, 30),
                            Duration.ofMinutes(90), false));
        }

        @Test
        void canBeSkippedOrMoved() {
            Schedule once = Schedule.once(d("2026-03-02"));

            assertThat(dates(once.withOverride(OccurrenceOverride.skip(d("2026-03-02"))), "2026-03-01", "2026-03-31"))
                    .isEmpty();
            assertThat(dates(once.withOverride(OccurrenceOverride.move(d("2026-03-02"), d("2026-03-20"))),
                    "2026-03-01", "2026-03-31")).isEqualTo(ds("2026-03-20"));
        }
    }

    @Nested
    class Daily {

        @Test
        void crossesMonthBoundary() {
            Schedule schedule = Schedule.repeating(d("2026-01-30"), Recurrence.daily());

            assertThat(dates(schedule, "2026-01-29", "2026-02-02"))
                    .isEqualTo(ds("2026-01-30", "2026-01-31", "2026-02-01", "2026-02-02"));
        }

        @Test
        void intervalKeepsPhaseWhenRangeStartsMidSeries() {
            Schedule schedule = Schedule.repeating(d("2026-01-01"), Recurrence.everyNDays(3));

            // Jan 1 + 3k: day 60 of the series is Mar 2.
            assertThat(dates(schedule, "2026-03-01", "2026-03-10"))
                    .isEqualTo(ds("2026-03-02", "2026-03-05", "2026-03-08"));
        }

        @Test
        void includesLeapDay() {
            Schedule schedule = Schedule.repeating(d("2028-02-27"), Recurrence.daily());

            assertThat(dates(schedule, "2028-02-27", "2028-03-01"))
                    .isEqualTo(ds("2028-02-27", "2028-02-28", "2028-02-29", "2028-03-01"));
        }

        @Test
        void intervalPhaseShiftsWithLeapDay() {
            assertThat(dates(Schedule.repeating(d("2028-02-27"), Recurrence.everyNDays(2)), "2028-02-01", "2028-03-03"))
                    .isEqualTo(ds("2028-02-27", "2028-02-29", "2028-03-02"));
            assertThat(dates(Schedule.repeating(d("2027-02-27"), Recurrence.everyNDays(2)), "2027-02-01", "2027-03-03"))
                    .isEqualTo(ds("2027-02-27", "2027-03-01", "2027-03-03"));
        }

        @Test
        void neverOccursBeforeStart() {
            Schedule schedule = Schedule.repeating(d("2026-03-10"), Recurrence.daily());

            assertThat(dates(schedule, "2026-03-01", "2026-03-09")).isEmpty();
            assertThat(dates(schedule, "2026-03-01", "2026-03-11")).isEqualTo(ds("2026-03-10", "2026-03-11"));
        }

        @Test
        void untilIsInclusive() {
            Schedule schedule = Schedule.repeating(d("2026-01-01"),
                    Recurrence.daily().withEnd(RecurrenceEnd.until(d("2026-01-03"))));

            assertThat(dates(schedule, "2025-12-01", "2026-12-31"))
                    .isEqualTo(ds("2026-01-01", "2026-01-02", "2026-01-03"));
            assertThat(dates(schedule, "2026-01-04", "2026-12-31")).isEmpty();
        }

        @Test
        void countLimitsSeries() {
            Schedule schedule = Schedule.repeating(d("2026-01-01"), Recurrence.daily().withEnd(RecurrenceEnd.count(3)));

            assertThat(dates(schedule, "2026-01-01", "2026-12-31"))
                    .isEqualTo(ds("2026-01-01", "2026-01-02", "2026-01-03"));
        }

        @Test
        void countIsConsumedByOccurrencesBeforeRange() {
            Schedule schedule = Schedule.repeating(d("2026-01-01"), Recurrence.daily().withEnd(RecurrenceEnd.count(5)));

            assertThat(dates(schedule, "2026-01-04", "2026-01-31")).isEqualTo(ds("2026-01-04", "2026-01-05"));
        }

        @Test
        void countIsConsumedBySkippedOccurrences() {
            Schedule schedule = Schedule.repeating(d("2026-01-01"), Recurrence.daily().withEnd(RecurrenceEnd.count(3)))
                    .withOverride(OccurrenceOverride.skip(d("2026-01-02")));

            assertThat(dates(schedule, "2026-01-01", "2026-01-31")).isEqualTo(ds("2026-01-01", "2026-01-03"));
        }

        @Test
        void farFutureRangeWithoutEndIsCheap() {
            Schedule schedule = Schedule.repeating(d("2026-01-01"), Recurrence.daily());

            assertThat(dates(schedule, "9999-12-30", "9999-12-31")).isEqualTo(ds("9999-12-30", "9999-12-31"));
        }
    }

    @Nested
    class Weekly {

        @Test
        void selectedWeekdaysOnly() {
            Schedule schedule = Schedule.repeating(d("2026-03-02"), Recurrence.weekly(MONDAY, WEDNESDAY, FRIDAY));

            assertThat(dates(schedule, "2026-03-02", "2026-03-15")).isEqualTo(
                    ds("2026-03-02", "2026-03-04", "2026-03-06", "2026-03-09", "2026-03-11", "2026-03-13"));
        }

        @Test
        void excludesSelectedWeekdaysBeforeStartInFirstWeek() {
            Schedule schedule = Schedule.repeating(d("2026-03-04"), Recurrence.weekly(MONDAY, WEDNESDAY));

            assertThat(dates(schedule, "2026-03-01", "2026-03-11"))
                    .isEqualTo(ds("2026-03-04", "2026-03-09", "2026-03-11"));
        }

        @Test
        void weeksStartOnMondaySoSundayStartSharesWeekWithPrecedingMonday() {
            // 2026-03-08 is a Sunday; its ISO week starts Monday 2026-03-02.
            Schedule schedule = Schedule.repeating(d("2026-03-08"), Recurrence.everyNWeeks(2, Set.of(MONDAY, SUNDAY)));

            assertThat(dates(schedule, "2026-03-01", "2026-04-05")).isEqualTo(
                    ds("2026-03-08", "2026-03-16", "2026-03-22", "2026-03-30", "2026-04-05"));
        }

        @Test
        void biweeklyIsIndependentOfIsoWeekNumbersAcrossWeek53() {
            // 2026 has 53 ISO weeks; parity of week-of-year would flip at the year boundary.
            Schedule schedule = Schedule.repeating(d("2026-12-14"), Recurrence.everyNWeeks(2, Set.of(MONDAY, THURSDAY)));

            assertThat(dates(schedule, "2026-12-01", "2027-01-31")).isEqualTo(ds(
                    "2026-12-14", "2026-12-17", "2026-12-28", "2026-12-31",
                    "2027-01-11", "2027-01-14", "2027-01-25", "2027-01-28"));
        }

        @Test
        void intervalKeepsPhaseWhenRangeStartsMidSeries() {
            Schedule schedule = Schedule.repeating(d("2026-01-06"), Recurrence.everyNWeeks(3, Set.of(TUESDAY)));

            // Jan 6, Jan 27, Feb 17, Mar 10, Mar 31
            assertThat(dates(schedule, "2026-03-01", "2026-03-31")).isEqualTo(ds("2026-03-10", "2026-03-31"));
        }

        @Test
        void countSpansMultipleDaysPerWeek() {
            Schedule schedule = Schedule.repeating(d("2026-03-03"),
                    Recurrence.weekly(TUESDAY, THURSDAY).withEnd(RecurrenceEnd.count(3)));

            assertThat(dates(schedule, "2026-01-01", "2026-12-31"))
                    .isEqualTo(ds("2026-03-03", "2026-03-05", "2026-03-10"));
        }

        @Test
        void untilCanEndMidWeek() {
            Schedule schedule = Schedule.repeating(d("2026-03-02"),
                    Recurrence.weekly(MONDAY, WEDNESDAY, FRIDAY).withEnd(RecurrenceEnd.until(d("2026-03-11"))));

            assertThat(dates(schedule, "2026-03-01", "2026-03-31"))
                    .isEqualTo(ds("2026-03-02", "2026-03-04", "2026-03-06", "2026-03-09", "2026-03-11"));
        }
    }

    @Nested
    class MonthlyByDay {

        @Test
        void sameDayEachMonth() {
            Schedule schedule = Schedule.repeating(d("2026-01-15"), Recurrence.monthlyOnDay(15));

            assertThat(dates(schedule, "2026-01-01", "2026-03-31"))
                    .isEqualTo(ds("2026-01-15", "2026-02-15", "2026-03-15"));
        }

        @Test
        void day31ClampsToShortMonthsWithoutDrifting() {
            Schedule schedule = Schedule.repeating(d("2026-01-31"), Recurrence.monthlyOnDay(31));

            assertThat(dates(schedule, "2026-01-01", "2026-05-31")).isEqualTo(
                    ds("2026-01-31", "2026-02-28", "2026-03-31", "2026-04-30", "2026-05-31"));
        }

        @Test
        void day29And30InFebruaryDependOnLeapYear() {
            Schedule day29 = Schedule.repeating(d("2027-01-29"), Recurrence.monthlyOnDay(29));
            Schedule day30 = Schedule.repeating(d("2027-01-30"), Recurrence.monthlyOnDay(30));

            assertThat(dates(day29, "2027-02-01", "2027-02-28")).isEqualTo(ds("2027-02-28"));
            assertThat(dates(day29, "2028-02-01", "2028-02-29")).isEqualTo(ds("2028-02-29"));
            assertThat(dates(day30, "2027-02-01", "2027-03-31")).isEqualTo(ds("2027-02-28", "2027-03-30"));
            assertThat(dates(day30, "2028-02-01", "2028-03-31")).isEqualTo(ds("2028-02-29", "2028-03-30"));
        }

        @Test
        void startAfterDayInMonthBeginsNextMonth() {
            Schedule schedule = Schedule.repeating(d("2026-01-20"), Recurrence.monthlyOnDay(15));

            assertThat(dates(schedule, "2026-01-01", "2026-02-28")).isEqualTo(ds("2026-02-15"));
        }

        @Test
        void clampedDateInStartMonthCountsWhenOnOrAfterStart() {
            Schedule schedule = Schedule.repeating(d("2026-02-10"), Recurrence.monthlyOnDay(31));

            assertThat(dates(schedule, "2026-02-01", "2026-03-31")).isEqualTo(ds("2026-02-28", "2026-03-31"));
        }

        @Test
        void everyNMonthsAcrossYearBoundaryKeepsPhase() {
            Schedule schedule = Schedule.repeating(d("2026-11-05"), Recurrence.everyNMonthsOnDay(3, 5));

            assertThat(dates(schedule, "2026-11-01", "2027-06-30"))
                    .isEqualTo(ds("2026-11-05", "2027-02-05", "2027-05-05"));
            assertThat(dates(schedule, "2027-07-01", "2027-12-31")).isEqualTo(ds("2027-08-05", "2027-11-05"));
        }

        @Test
        void countIncludesClampedOccurrences() {
            Schedule schedule = Schedule.repeating(d("2026-01-31"),
                    Recurrence.monthlyOnDay(31).withEnd(RecurrenceEnd.count(3)));

            assertThat(dates(schedule, "2026-01-01", "2026-12-31"))
                    .isEqualTo(ds("2026-01-31", "2026-02-28", "2026-03-31"));
        }

        @Test
        void untilEndsSeries() {
            Schedule schedule = Schedule.repeating(d("2026-01-15"),
                    Recurrence.monthlyOnDay(15).withEnd(RecurrenceEnd.until(d("2026-03-14"))));

            assertThat(dates(schedule, "2026-01-01", "2026-12-31")).isEqualTo(ds("2026-01-15", "2026-02-15"));
        }
    }

    @Nested
    class Overrides {

        private final Schedule mondays = Schedule.repeating(d("2026-03-02"), LocalTime.of(9, 0), Recurrence.weekly(MONDAY));
        private final Schedule dailyAtNine = Schedule.repeating(d("2026-03-02"), LocalTime.of(9, 0), Recurrence.daily());

        @Test
        void skipRemovesOnlyThatOccurrence() {
            Schedule schedule = mondays.withOverride(OccurrenceOverride.skip(d("2026-03-09")));

            assertThat(dates(schedule, "2026-03-01", "2026-03-31"))
                    .isEqualTo(ds("2026-03-02", "2026-03-16", "2026-03-23", "2026-03-30"));
        }

        @Test
        void moveIsReportedOnNewDateKeepingIdentity() {
            Schedule schedule = dailyAtNine.withOverride(OccurrenceOverride.move(d("2026-03-03"), d("2026-03-05")));

            List<Occurrence> occurrences = engine.occurrences(task(schedule), d("2026-03-02"), d("2026-03-05"));

            assertThat(occurrences).extracting(Occurrence::date)
                    .isEqualTo(ds("2026-03-02", "2026-03-04", "2026-03-05", "2026-03-05"));
            assertThat(occurrences).filteredOn(Occurrence::moved).singleElement().satisfies(o -> {
                assertThat(o.originalDate()).isEqualTo(d("2026-03-03"));
                assertThat(o.startTime()).isEqualTo(LocalTime.of(9, 0));
            });
        }

        @Test
        void moveIntoRangeFromBeforeIt() {
            Schedule schedule = mondays.withOverride(OccurrenceOverride.move(d("2026-03-02"), d("2026-03-10")));

            assertThat(dates(schedule, "2026-03-09", "2026-03-15")).isEqualTo(ds("2026-03-09", "2026-03-10"));
        }

        @Test
        void moveIntoRangeFromAfterIt() {
            Schedule schedule = mondays.withOverride(OccurrenceOverride.move(d("2026-03-30"), d("2026-03-03")));

            assertThat(dates(schedule, "2026-03-01", "2026-03-08")).isEqualTo(ds("2026-03-02", "2026-03-03"));
        }

        @Test
        void moveOutOfRangeDisappears() {
            Schedule schedule = mondays.withOverride(OccurrenceOverride.move(d("2026-03-02"), d("2026-03-10")));

            assertThat(dates(schedule, "2026-03-01", "2026-03-08")).isEmpty();
        }

        @Test
        void moveBeforeSeriesStartIsAllowed() {
            Schedule schedule = mondays.withOverride(OccurrenceOverride.move(d("2026-03-02"), d("2026-02-27")));

            assertThat(dates(schedule, "2026-02-01", "2026-03-09")).isEqualTo(ds("2026-02-27", "2026-03-09"));
        }

        @Test
        void moveCanChangeTimeAndSortsByTime() {
            Schedule schedule = dailyAtNine.withOverride(
                    OccurrenceOverride.move(d("2026-03-03"), d("2026-03-04"), LocalTime.of(7, 0)));

            List<Occurrence> occurrences = engine.occurrences(task(schedule), d("2026-03-04"), d("2026-03-04"));

            assertThat(occurrences).extracting(Occurrence::startTime, Occurrence::originalDate).containsExactly(
                    org.assertj.core.groups.Tuple.tuple(LocalTime.of(7, 0), d("2026-03-03")),
                    org.assertj.core.groups.Tuple.tuple(LocalTime.of(9, 0), d("2026-03-04")));
        }

        @Test
        void sameDayMoveChangesOnlyTime() {
            Schedule schedule = mondays.withOverride(
                    OccurrenceOverride.move(d("2026-03-09"), d("2026-03-09"), LocalTime.of(18, 0)));

            assertThat(engine.occurrences(task(schedule), d("2026-03-09"), d("2026-03-09"))).singleElement()
                    .satisfies(o -> {
                        assertThat(o.startTime()).isEqualTo(LocalTime.of(18, 0));
                        assertThat(o.moved()).isTrue();
                    });
        }

        @Test
        void overridesForDatesTheRuleDoesNotGenerateAreIgnored() {
            Schedule schedule = mondays
                    .withOverride(OccurrenceOverride.skip(d("2026-03-10")))
                    .withOverride(OccurrenceOverride.move(d("2026-03-11"), d("2026-03-12")));

            assertThat(dates(schedule, "2026-03-09", "2026-03-15")).isEqualTo(ds("2026-03-09"));
        }

        @Test
        void moveOfOccurrenceBeyondCountIsIgnored() {
            Schedule schedule = Schedule.repeating(d("2026-03-01"), Recurrence.daily().withEnd(RecurrenceEnd.count(2)))
                    .withOverride(OccurrenceOverride.move(d("2026-03-05"), d("2026-03-02")));

            assertThat(dates(schedule, "2026-03-01", "2026-03-31")).isEqualTo(ds("2026-03-01", "2026-03-02"));
        }

        @Test
        void moveOfOccurrenceAfterUntilIsIgnored() {
            Schedule schedule = Schedule.repeating(d("2026-03-01"),
                            Recurrence.daily().withEnd(RecurrenceEnd.until(d("2026-03-02"))))
                    .withOverride(OccurrenceOverride.move(d("2026-03-04"), d("2026-03-02")));

            assertThat(dates(schedule, "2026-03-01", "2026-03-31")).isEqualTo(ds("2026-03-01", "2026-03-02"));
        }

        @Test
        void occurrenceMovedPastUntilStillShows() {
            Schedule schedule = Schedule.repeating(d("2026-03-01"),
                            Recurrence.daily().withEnd(RecurrenceEnd.until(d("2026-03-03"))))
                    .withOverride(OccurrenceOverride.move(d("2026-03-03"), d("2026-03-10")));

            assertThat(dates(schedule, "2026-03-01", "2026-03-31"))
                    .isEqualTo(ds("2026-03-01", "2026-03-02", "2026-03-10"));
        }
    }

    @Test
    void generatesReflectsRuleIgnoringOverrides() {
        Schedule schedule = Schedule.repeating(d("2026-03-02"), Recurrence.weekly(MONDAY).withEnd(RecurrenceEnd.count(2)))
                .withOverride(OccurrenceOverride.skip(d("2026-03-02")));

        assertThat(engine.generates(schedule, d("2026-03-02"))).isTrue();
        assertThat(engine.generates(schedule, d("2026-03-09"))).isTrue();
        assertThat(engine.generates(schedule, d("2026-03-03"))).isFalse();
        assertThat(engine.generates(schedule, d("2026-03-16"))).isFalse();
    }
}
