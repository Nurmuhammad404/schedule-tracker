package app.domain;

import static app.domain.TestTasks.d;
import static java.time.DayOfWeek.FRIDAY;
import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SATURDAY;
import static java.time.DayOfWeek.SUNDAY;
import static java.time.DayOfWeek.THURSDAY;
import static java.time.DayOfWeek.TUESDAY;
import static java.time.DayOfWeek.WEDNESDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.QuickAdd.Kind;
import app.domain.QuickAdd.Token;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class QuickAddParserTest {

    /** A Monday. */
    private static final LocalDate TODAY = d("2026-03-02");
    /** The day being viewed, distinct from today to tell the two apart. */
    private static final LocalDate VIEWED = d("2026-03-10");

    private static QuickAdd parse(String input) {
        return QuickAddParser.parse(input, TODAY, VIEWED);
    }

    @Test
    void parsesTheCanonicalExample() {
        QuickAdd result = parse("gym every mon,wed 1.5h #health tomorrow");

        assertThat(result.title()).isEqualTo("gym");
        assertThat(result.date()).isEqualTo(d("2026-03-03"));
        assertThat(result.recurrence()).isEqualTo(Recurrence.weekly(MONDAY, WEDNESDAY));
        assertThat(result.plannedDuration()).isEqualTo(Duration.ofMinutes(90));
        assertThat(result.categoryName()).isEqualTo("health");
        assertThat(result.startTime()).isNull();
        assertThat(result.tokens()).containsExactly(
                new Token(Kind.REPEAT, "every mon,wed"),
                new Token(Kind.DURATION, "1.5h"),
                new Token(Kind.CATEGORY, "#health"),
                new Token(Kind.DATE, "tomorrow"));
        assertThat(result.schedule()).isEqualTo(Schedule.repeating(d("2026-03-03"), Recurrence.weekly(MONDAY, WEDNESDAY)));
    }

    @Test
    void plainTitleBecomesOneOffOnTheViewedDay() {
        QuickAdd result = parse("  Call   the dentist ");

        assertThat(result.title()).isEqualTo("Call the dentist");
        assertThat(result.date()).isEqualTo(VIEWED);
        assertThat(result.recurrence()).isEqualTo(Recurrence.NONE);
        assertThat(result.tokens()).isEmpty();
    }

    @Test
    void keepsOriginalCaseAndCleansConnectors() {
        assertThat(parse("Call Mom, tomorrow at 5pm").title()).isEqualTo("Call Mom");
        assertThat(parse("GYM EVERY MON 7AM").title()).isEqualTo("GYM");
        assertThat(parse("Review PR - due friday").title()).isEqualTo("Review PR");
    }

    @Nested
    class Dates {

        @ParameterizedTest(name = "{0} -> {1}")
        @CsvSource(delimiter = '|', value = {
                "x today | 2026-03-02",
                "x tomorrow | 2026-03-03",
                "x tmrw | 2026-03-03",
                "x in 3 days | 2026-03-05",
                "x in 2 weeks | 2026-03-16",
                "x in 1 month | 2026-04-02",
                "x next week | 2026-03-09",
                "x on fri | 2026-03-06",
                "x friday | 2026-03-06",
                "x on mon | 2026-03-02",
                "x next mon | 2026-03-09",
                "x this sat | 2026-03-07",
                "x mar 15 | 2026-03-15",
                "x March 15th | 2026-03-15",
                "x 15 march | 2026-03-15",
                "x 3rd of april | 2026-04-03",
                "x sept 5 | 2026-09-05",
                "x march 15, 2027 | 2027-03-15",
                "x on 2026-12-24 | 2026-12-24",
                "x jan 5 | 2027-01-05",
                "x feb 29 | 2028-02-29",
                "x starting mar 20 | 2026-03-20"})
        void resolvesRelativeAndExplicitDates(String input, LocalDate expected) {
            QuickAdd result = parse(input);

            assertThat(result.date()).isEqualTo(expected);
            assertThat(result.title()).isEqualTo("x");
        }

        @Test
        void impossibleDatesAreRejected() {
            assertThatThrownBy(() -> parse("x feb 30")).isInstanceOf(QuickAddException.class)
                    .hasMessageContaining("feb 30");
        }

        @ParameterizedTest
        @ValueSource(strings = {"Buy sun cream", "lemon tart", "May I ask", "Read 2 chapters", "Monitor setup",
                "Sat exam prep", "Wedding gifts"})
        void ordinaryWordsAreNotMistakenForDetails(String input) {
            QuickAdd result = parse(input);

            assertThat(result.title()).isEqualTo(input);
            assertThat(result.tokens()).isEmpty();
        }
    }

    @Nested
    class Times {

        @ParameterizedTest(name = "{0} -> {1}")
        @CsvSource(delimiter = '|', value = {
                "x 7am | 07:00",
                "x 7:30pm | 19:30",
                "x 7 pm | 19:00",
                "x 12am | 00:00",
                "x 12pm | 12:00",
                "x 19:30 | 19:30",
                "x 5:30 | 05:30",
                "x at 7 | 07:00",
                "x at 5 | 17:00",
                "x at 12 | 12:00",
                "x at 18:45 | 18:45",
                "x at noon | 12:00",
                "x midnight | 00:00"})
        void parsesTimes(String input, LocalTime expected) {
            QuickAdd result = parse(input);

            assertThat(result.startTime()).isEqualTo(expected);
            assertThat(result.title()).isEqualTo("x");
        }

        @Test
        void standaloneTimeParsingRequiresTheWholeInput() {
            assertThat(QuickAddParser.parseTime("7:30pm")).contains(LocalTime.of(19, 30));
            assertThat(QuickAddParser.parseTime(" 08:15 ")).contains(LocalTime.of(8, 15));
            // macOS/CLDR format "7:00 AM" with a narrow no-break space; the editor reads its own output back.
            assertThat(QuickAddParser.parseTime("7:00\u202FAM")).contains(LocalTime.of(7, 0));
            assertThat(QuickAddParser.parseTime("7:30pm tomorrow")).isEmpty();
            assertThat(QuickAddParser.parseTime("soon")).isEmpty();
            assertThat(QuickAddParser.parseTime("")).isEmpty();
        }
    }

    @Nested
    class Durations {

        @ParameterizedTest(name = "{0} -> {1} min")
        @CsvSource(delimiter = '|', value = {
                "x 1.5h | 90",
                "x 1,5h | 90",
                "x 90m | 90",
                "x 45 min | 45",
                "x for 30 minutes | 30",
                "x 2 hours | 120",
                "x 2hrs | 120",
                "x 1h30m | 90",
                "x 1h 30m | 90",
                "x 1 hour and 15 minutes | 75",
                "x 0.25h | 15"})
        void parsesDurations(String input, long minutes) {
            QuickAdd result = parse(input);

            assertThat(result.plannedDuration()).isEqualTo(Duration.ofMinutes(minutes));
            assertThat(result.title()).isEqualTo("x");
        }

        @ParameterizedTest
        @ValueSource(strings = {"x 25h", "x 0m"})
        void rejectsOutOfRangeDurations(String input) {
            assertThatThrownBy(() -> parse(input)).isInstanceOf(QuickAddException.class);
        }

        @Test
        void standaloneDurationParsing() {
            assertThat(QuickAddParser.parseDuration("1h 30m")).contains(Duration.ofMinutes(90));
            assertThat(QuickAddParser.parseDuration("45")).isEmpty();
            assertThat(QuickAddParser.parseDuration("30h")).isEmpty();
        }
    }

    @Nested
    class Repeats {

        private Recurrence repeat(String input) {
            return parse(input).recurrence();
        }

        @Test
        void dailyForms() {
            assertThat(repeat("x daily")).isEqualTo(Recurrence.daily());
            assertThat(repeat("x every day")).isEqualTo(Recurrence.daily());
            assertThat(repeat("x everyday")).isEqualTo(Recurrence.daily());
            assertThat(repeat("x every 3 days")).isEqualTo(Recurrence.everyNDays(3));
            assertThat(repeat("x every other day")).isEqualTo(Recurrence.everyNDays(2));
        }

        @Test
        void weekdayLists() {
            Set<DayOfWeek> monWedFri = EnumSet.of(MONDAY, WEDNESDAY, FRIDAY);
            assertThat(repeat("x every mon")).isEqualTo(Recurrence.weekly(MONDAY));
            assertThat(repeat("x every mon, wed and fri")).isEqualTo(Recurrence.everyNWeeks(1, monWedFri));
            assertThat(repeat("x every mon/wed & fri")).isEqualTo(Recurrence.everyNWeeks(1, monWedFri));
            assertThat(repeat("x every monday and thursday")).isEqualTo(Recurrence.weekly(MONDAY, THURSDAY));
            assertThat(repeat("x mondays and wednesdays")).isEqualTo(Recurrence.weekly(MONDAY, WEDNESDAY));
            assertThat(repeat("x on tuesdays")).isEqualTo(Recurrence.weekly(TUESDAY));
            assertThat(repeat("x every weekday")).isEqualTo(Recurrence.everyNWeeks(1, EnumSet.range(MONDAY, FRIDAY)));
            assertThat(repeat("x weekends")).isEqualTo(Recurrence.weekly(SATURDAY, SUNDAY));
        }

        @Test
        void weeklyWithoutDaysUsesTheStartDatesWeekday() {
            QuickAdd result = parse("x weekly next thu");

            assertThat(result.date()).isEqualTo(d("2026-03-05"));
            assertThat(result.recurrence()).isEqualTo(Recurrence.weekly(THURSDAY));
        }

        @Test
        void weeklyIntervals() {
            assertThat(repeat("x every other week")).isEqualTo(Recurrence.everyNWeeks(2, Set.of(VIEWED.getDayOfWeek())));
            assertThat(repeat("x every 3 weeks on tue,thu")).isEqualTo(Recurrence.everyNWeeks(3, Set.of(TUESDAY, THURSDAY)));
            assertThat(repeat("x weekly on sat")).isEqualTo(Recurrence.weekly(SATURDAY));
        }

        @Test
        void monthlyForms() {
            assertThat(repeat("x monthly")).isEqualTo(Recurrence.monthlyOnDay(VIEWED.getDayOfMonth()));
            assertThat(repeat("x every month on the 15th")).isEqualTo(Recurrence.monthlyOnDay(15));
            assertThat(repeat("x monthly on 31")).isEqualTo(Recurrence.monthlyOnDay(31));
            assertThat(repeat("x every 15th")).isEqualTo(Recurrence.monthlyOnDay(15));
            assertThat(repeat("x every 2 months on the 1st")).isEqualTo(Recurrence.everyNMonthsOnDay(2, 1));
        }

        @Test
        void endConditions() {
            assertThat(repeat("x daily until mar 31")).isEqualTo(Recurrence.daily().withEnd(RecurrenceEnd.until(d("2026-03-31"))));
            assertThat(repeat("x daily until 2026-06-30")).isEqualTo(Recurrence.daily().withEnd(RecurrenceEnd.until(d("2026-06-30"))));
            assertThat(repeat("x every mon 10 times")).isEqualTo(Recurrence.weekly(MONDAY).withEnd(RecurrenceEnd.count(10)));
            assertThat(repeat("x daily for 5 times")).isEqualTo(Recurrence.daily().withEnd(RecurrenceEnd.count(5)));
        }

        @Test
        void inconsistentRepeatsAreRejectedWithReadableMessages() {
            assertThatThrownBy(() -> parse("x until mar 31")).hasMessageContaining("only apply to repeating tasks");
            assertThatThrownBy(() -> parse("x daily until 2026-02-01 tomorrow")).hasMessage("The repeat ends before it starts.");
            assertThatThrownBy(() -> parse("x every 2 days on mon")).hasMessage("Weekdays only apply to weekly repeats.");
            assertThatThrownBy(() -> parse("x every 32nd")).hasMessage("A month has days 1 to 31.");
            assertThatThrownBy(() -> parse("x every 1000 days")).isInstanceOf(QuickAddException.class);
        }

        @Test
        void repeatWordsAreNotReadAsDates() {
            QuickAdd result = parse("x every 2 weeks");

            assertThat(result.date()).isEqualTo(VIEWED);
            assertThat(result.tokens()).containsExactly(new Token(Kind.REPEAT, "every 2 weeks"));
        }
    }

    @Nested
    class CategoriesAndQuotes {

        @Test
        void categoryKeepsItsCase() {
            assertThat(parse("Plan #Deep-Work").categoryName()).isEqualTo("Deep-Work");
            assertThat(parse("#health run").title()).isEqualTo("run");
        }

        @Test
        void hashInsideAWordIsNotACategory() {
            QuickAdd result = parse("Reply to email#1");

            assertThat(result.categoryName()).isNull();
            assertThat(result.title()).isEqualTo("Reply to email#1");
        }

        @Test
        void onlyOneCategoryIsAllowed() {
            assertThatThrownBy(() -> parse("x #work #health")).hasMessage("Use one #category per task.");
        }

        @Test
        void quotedTextStaysInTheTitle() {
            QuickAdd result = parse("\"Meet at noon with #team\" tomorrow");

            assertThat(result.title()).isEqualTo("Meet at noon with #team");
            assertThat(result.startTime()).isNull();
            assertThat(result.categoryName()).isNull();
            assertThat(result.date()).isEqualTo(d("2026-03-03"));
        }
    }

    @Test
    void detailsWithoutATitleAreRejected() {
        assertThatThrownBy(() -> parse("tomorrow 7am 1h")).hasMessage("Add a title before the details.");
        assertThatThrownBy(() -> parse("   ")).isInstanceOf(QuickAddException.class);
    }

    @Test
    void everythingAtOnce() {
        QuickAdd result = parse("Team standup every weekday at 9:15 for 15m #Work starting mar 9 until apr 30");

        assertThat(result.title()).isEqualTo("Team standup");
        assertThat(result.date()).isEqualTo(d("2026-03-09"));
        assertThat(result.startTime()).isEqualTo(LocalTime.of(9, 15));
        assertThat(result.plannedDuration()).isEqualTo(Duration.ofMinutes(15));
        assertThat(result.categoryName()).isEqualTo("Work");
        assertThat(result.recurrence()).isEqualTo(Recurrence.everyNWeeks(1, EnumSet.range(MONDAY, FRIDAY))
                .withEnd(RecurrenceEnd.until(d("2026-04-30"))));
    }
}
