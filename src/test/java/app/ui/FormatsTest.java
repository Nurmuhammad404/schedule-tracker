package app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FormatsTest {

    @ParameterizedTest
    @CsvSource({"0, —", "-5, —", "45, 45m", "60, 1h", "90, 1h 30m", "1440, 24h"})
    void durations(long minutes, String expected) {
        assertThat(Formats.duration(Duration.ofMinutes(minutes))).isEqualTo(expected);
    }

    @Test
    void nullDurationIsADash() {
        assertThat(Formats.duration(null)).isEqualTo("—");
    }

    @Test
    void dateRangesCollapseSharedParts() {
        assertThat(Formats.dateRange(LocalDate.of(2026, 3, 2), LocalDate.of(2026, 3, 8), Locale.US))
                .isEqualTo("Mar 2 – 8, 2026");
        assertThat(Formats.dateRange(LocalDate.of(2026, 3, 30), LocalDate.of(2026, 4, 5), Locale.US))
                .isEqualTo("Mar 30 – Apr 5, 2026");
        assertThat(Formats.dateRange(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 3), Locale.US))
                .isEqualTo("Dec 28, 2026 – Jan 3, 2027");
    }

    @Test
    void localizedDatesAndTimes() {
        assertThat(Formats.longDate(LocalDate.of(2026, 3, 3), Locale.US)).isEqualTo("Tuesday, March 3");
        assertThat(Formats.shortDay(LocalDate.of(2026, 3, 3), Locale.US)).isEqualTo("Tue 3");
        assertThat(Formats.time(LocalTime.of(14, 5), Locale.GERMANY)).isEqualTo("14:05");
        assertThat(Formats.time(LocalTime.of(14, 5), Locale.US)).matches("2:05\\hPM");
    }

    @Test
    void recurrenceDescriptions() {
        assertThat(Formats.recurrence(app.domain.Recurrence.daily(), Locale.US)).isEqualTo("Daily");
        assertThat(Formats.recurrence(app.domain.Recurrence.everyNDays(3), Locale.US)).isEqualTo("Every 3 days");
        assertThat(Formats.recurrence(app.domain.Recurrence.weekly(java.time.DayOfWeek.WEDNESDAY, java.time.DayOfWeek.MONDAY), Locale.US))
                .isEqualTo("Every Mon, Wed");
        assertThat(Formats.recurrence(app.domain.Recurrence.everyNWeeks(2, java.util.Set.of(java.time.DayOfWeek.TUESDAY)), Locale.US))
                .isEqualTo("Every 2 weeks on Tue");
        assertThat(Formats.recurrence(app.domain.Recurrence.everyNWeeks(1,
                java.util.EnumSet.range(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.FRIDAY)), Locale.US)).isEqualTo("Weekdays");
        assertThat(Formats.recurrence(app.domain.Recurrence.monthlyOnDay(22)
                .withEnd(app.domain.RecurrenceEnd.until(LocalDate.of(2026, 12, 31))), Locale.US))
                .isEqualTo("Monthly on the 22nd, until Dec 31, 2026");
        assertThat(Formats.recurrence(app.domain.Recurrence.everyNMonthsOnDay(3, 11)
                .withEnd(app.domain.RecurrenceEnd.count(4)), Locale.US)).isEqualTo("Every 3 months on the 11th, 4 times");
    }

    @Test
    void shortDatesShowTheYearOnlyWhenItDiffers() {
        LocalDate today = LocalDate.of(2026, 3, 2);
        assertThat(Formats.shortDate(LocalDate.of(2026, 3, 3), today, Locale.US)).isEqualTo("Tue, Mar 3");
        assertThat(Formats.shortDate(LocalDate.of(2027, 1, 5), today, Locale.US)).isEqualTo("Tue, Jan 5, 2027");
    }
}
