package app.service;

import static org.assertj.core.api.Assertions.assertThat;

import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class StatsServiceTest {

    private static final LocalDate MAR_2 = LocalDate.of(2026, 3, 2);

    private final ServiceFixture f = new ServiceFixture();

    @Test
    void summarizesPlannedActualAndCompletionPerDay() {
        Task gym = f.tasks.create(new TaskDraft(null, "Gym", "",
                Schedule.repeating(MAR_2, LocalTime.of(7, 0), Recurrence.daily()), Duration.ofMinutes(60), 0));
        f.tasks.create(new TaskDraft(null, "Read", "", Schedule.once(MAR_2), Duration.ofMinutes(30), 0));
        f.tasks.create(new TaskDraft(null, "Call mom", "", Schedule.once(MAR_2), null, 0));
        f.completions.setCompleted(gym.id(), MAR_2, true);
        ZonedDateTime morning = MAR_2.atTime(7, 0).atZone(ServiceFixture.ZONE);
        f.timeTracking.addManual(gym.id(), morning.toInstant(), morning.plusMinutes(50).toInstant(), "");

        List<DaySummary> days = f.stats.daily(MAR_2, MAR_2.plusDays(1));

        assertThat(days).containsExactly(
                new DaySummary(MAR_2, Duration.ofMinutes(90), Duration.ofMinutes(50), 3, 1),
                new DaySummary(MAR_2.plusDays(1), Duration.ofMinutes(60), Duration.ZERO, 1, 0));
        assertThat(days.getFirst().completionRate()).isEqualTo(1.0 / 3);
    }

    @Test
    void trackedTimeIsSplitAtLocalMidnight() {
        Task task = f.tasks.create(new TaskDraft(null, "Night shift", "", Schedule.once(MAR_2), null, 0));
        ZonedDateTime start = MAR_2.atTime(23, 0).atZone(ServiceFixture.ZONE);
        f.timeTracking.addManual(task.id(), start.toInstant(), start.plusHours(3).toInstant(), "");

        List<DaySummary> days = f.stats.daily(MAR_2, MAR_2.plusDays(1));

        assertThat(days).extracting(DaySummary::actual).containsExactly(Duration.ofHours(1), Duration.ofHours(2));
    }

    @Test
    void springForwardDayIsTwentyThreeHoursLong() {
        // America/New_York skips 02:00-03:00 on 2026-03-08.
        LocalDate dstDay = LocalDate.of(2026, 3, 8);
        Task task = f.tasks.create(new TaskDraft(null, "All day", "", Schedule.once(dstDay), null, 0));
        ZonedDateTime start = dstDay.minusDays(1).atTime(12, 0).atZone(ServiceFixture.ZONE);
        f.timeTracking.addManual(task.id(), start.toInstant(), start.plusHours(48).toInstant(), "");

        assertThat(f.stats.daily(dstDay.minusDays(1), dstDay.plusDays(1))).extracting(DaySummary::actual)
                .containsExactly(Duration.ofHours(12), Duration.ofHours(23), Duration.ofHours(13));
    }

    @Test
    void emptyDaysAreIncluded() {
        assertThat(f.stats.daily(MAR_2, MAR_2.plusDays(2))).extracting(DaySummary::scheduled).containsExactly(0, 0, 0);
        assertThat(f.stats.day(MAR_2).completionRate()).isZero();
    }
}
