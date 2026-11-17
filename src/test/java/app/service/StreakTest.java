package app.service;

import static org.assertj.core.api.Assertions.assertThat;

import app.domain.Occurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.domain.TaskId;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StreakTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 10);
    private static final Task TASK = new TaskDraft(null, "x", "", Schedule.once(TODAY), null, 0)
            .toTask(TaskId.of(1), Instant.EPOCH);

    /** Pattern of daily occurrences ending today: x = done, o = missed. */
    private static List<AgendaItem> days(String pattern) {
        List<AgendaItem> items = new ArrayList<>();
        for (int i = 0; i < pattern.length(); i++) {
            LocalDate date = TODAY.minusDays(pattern.length() - 1 - i);
            items.add(new AgendaItem(TASK, new Occurrence(TASK.id(), date, date, null, null, false), pattern.charAt(i) == 'x'));
        }
        return items;
    }

    @ParameterizedTest(name = "{0} -> current {1}, longest {2}")
    @CsvSource({
            "xxxx, 4, 4",
            "xxxo, 3, 3",
            "xxox, 1, 2",
            "oooo, 0, 0",
            "xxxxoxx, 2, 4",
            "o, 0, 0",
            "x, 1, 1"})
    void countsConsecutiveCompletionsAndTodayStaysOpen(String pattern, int current, int longest) {
        assertThat(Streak.of(days(pattern), TODAY)).isEqualTo(new Streak(current, longest));
    }

    @Test
    void futureOccurrencesAreIgnored() {
        List<AgendaItem> items = new ArrayList<>(days("xx"));
        LocalDate tomorrow = TODAY.plusDays(1);
        items.add(new AgendaItem(TASK, new Occurrence(TASK.id(), tomorrow, tomorrow, null, null, false), false));

        assertThat(Streak.of(items, TODAY)).isEqualTo(new Streak(2, 2));
    }

    @Test
    void dayStreakSkipsEmptyDaysAndKeepsTodayOpen() {
        List<DaySummary> days = List.of(
                summary(TODAY, 3, 1),
                summary(TODAY.minusDays(1), 2, 2),
                summary(TODAY.minusDays(2), 0, 0),
                summary(TODAY.minusDays(3), 1, 1),
                summary(TODAY.minusDays(4), 4, 3),
                summary(TODAY.minusDays(5), 1, 1));

        assertThat(Streak.dayStreak(days, TODAY)).isEqualTo(2);
        assertThat(Streak.dayStreak(List.of(summary(TODAY, 2, 2), summary(TODAY.minusDays(1), 1, 1)), TODAY)).isEqualTo(2);
        assertThat(Streak.dayStreak(List.of(summary(TODAY.minusDays(1), 1, 0)), TODAY)).isZero();
    }

    @ParameterizedTest
    @CsvSource({"0, 0, -1", "4, 0, 0", "4, 1, 1", "4, 2, 2", "4, 3, 3", "4, 4, 4", "3, 5, 4"})
    void heatLevels(int scheduled, int completed, int level) {
        assertThat(HeatmapDay.level(scheduled, completed)).isEqualTo(level);
    }

    private static DaySummary summary(LocalDate date, int scheduled, int completed) {
        return new DaySummary(date, Duration.ZERO, Duration.ZERO, scheduled, completed);
    }
}
