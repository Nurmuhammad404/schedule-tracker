package app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.Category;
import app.domain.CategoryDraft;
import app.domain.OccurrenceOverride;
import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.repository.EntityNotFoundException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** ServiceFixture's clock: Monday 2026-03-02, 09:00 in New York. */
class StatsServiceAnalyticsTest {

    private static final LocalDate MON = LocalDate.of(2026, 3, 2);

    private final ServiceFixture f = new ServiceFixture();

    private Instant local(LocalDate date, int hour, int minute) {
        return date.atTime(hour, minute).atZone(ServiceFixture.ZONE).toInstant();
    }

    private Category category(String name) {
        return f.categories.create(new CategoryDraft(name, "#007AFF", f.categories.findAll(true).size()));
    }

    private Task task(Category category, String title, Schedule schedule, Duration planned) {
        return f.tasks.create(new TaskDraft(category == null ? null : category.id(), title, "", schedule, planned, 0));
    }

    @Test
    void hoursByCategoryClipsToTheRangeAndGroupsUncategorized() {
        Category work = category("Work");
        Category health = category("Health");
        Task report = task(work, "Report", Schedule.once(MON), null);
        Task gym = task(health, "Gym", Schedule.once(MON), null);
        Task loose = task(null, "Errand", Schedule.once(MON), null);
        f.timeTracking.addManual(report.id(), local(MON.minusDays(1), 23, 0), local(MON, 2, 0), "");
        f.timeTracking.addManual(gym.id(), local(MON, 6, 0), local(MON, 7, 0), "");
        f.timeTracking.addManual(loose.id(), local(MON, 7, 0), local(MON, 7, 30), "");
        f.timeTracking.start(report.id());
        f.clock.advance(Duration.ofMinutes(45));

        List<CategoryHours> hours = f.stats.hoursByCategory(MON, MON);

        assertThat(hours).extracting(CategoryHours::name, CategoryHours::tracked).containsExactly(
                org.assertj.core.groups.Tuple.tuple("Work", Duration.ofMinutes(165)),
                org.assertj.core.groups.Tuple.tuple("Health", Duration.ofHours(1)),
                org.assertj.core.groups.Tuple.tuple("No Category", Duration.ofMinutes(30)));
        assertThat(hours.getLast().categoryId()).isNull();
    }

    @Test
    void weeklyTrendBucketsByIsoWeekAndClipsTheEdges() {
        task(null, "Daily", Schedule.repeating(MON.minusDays(3), Recurrence.daily()), Duration.ofMinutes(30));

        List<TrendPoint> weekly = f.stats.trend(MON.minusDays(2), MON.plusDays(8), TrendPoint.Granularity.WEEK);

        assertThat(weekly).extracting(TrendPoint::start, TrendPoint::end, TrendPoint::planned).containsExactly(
                org.assertj.core.groups.Tuple.tuple(MON.minusDays(2), MON.minusDays(1), Duration.ofHours(1)),
                org.assertj.core.groups.Tuple.tuple(MON, MON.plusDays(6), Duration.ofMinutes(210)),
                org.assertj.core.groups.Tuple.tuple(MON.plusDays(7), MON.plusDays(8), Duration.ofHours(1)));
        assertThat(f.stats.trend(MON, MON.plusDays(6), TrendPoint.Granularity.DAY)).hasSize(7)
                .allSatisfy(p -> assertThat(p.planned()).isEqualTo(Duration.ofMinutes(30)));
    }

    @Test
    void goalsReportProgressAndStatusForTheWeek() {
        Category work = category("Work");
        Category health = category("Health");
        category("No goal");
        f.categories.setWeeklyGoal(work.id(), Duration.ofHours(10));
        f.categories.setWeeklyGoal(health.id(), Duration.ofHours(2));
        Task report = task(work, "Report", Schedule.once(MON), null);
        Task gym = task(health, "Gym", Schedule.once(MON), null);
        f.timeTracking.addManual(report.id(), local(MON.plusDays(1), 9, 0), local(MON.plusDays(1), 10, 0), "");
        f.timeTracking.addManual(gym.id(), local(MON, 6, 0), local(MON, 8, 0), "");
        f.clock.set(local(MON.plusDays(5), 12, 0));

        List<GoalProgress> goals = f.stats.goals(MON.plusDays(2));

        assertThat(goals).extracting(g -> g.category().name(), GoalProgress::tracked, GoalProgress::status).containsExactly(
                org.assertj.core.groups.Tuple.tuple("Work", Duration.ofHours(1), GoalStatus.AT_RISK),
                org.assertj.core.groups.Tuple.tuple("Health", Duration.ofHours(2), GoalStatus.ACHIEVED));
        assertThat(goals.getFirst().fraction()).isEqualTo(0.1);
        assertThat(goals.getFirst().expectedFraction()).isBetween(0.78, 0.80);
    }

    @Test
    void goalsCanBeClearedAndRequireAnExistingCategory() {
        Category work = category("Work");
        f.categories.setWeeklyGoal(work.id(), Duration.ofHours(4));
        assertThat(f.categories.weeklyGoal(work.id())).contains(Duration.ofHours(4));

        f.categories.setWeeklyGoal(work.id(), null);

        assertThat(f.categories.weeklyGoal(work.id())).isEmpty();
        assertThat(f.stats.goals(MON)).isEmpty();
        assertThat(f.dataEvents()).contains(DataChanged.CATEGORIES);
        assertThatThrownBy(() -> f.categories.setWeeklyGoal(app.domain.CategoryId.of(404), Duration.ofHours(1)))
                .isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void overloadsAreDaysPlannedBeyondTheLimit() {
        task(null, "Long", Schedule.once(MON, LocalTime.of(9, 0)), Duration.ofHours(6));
        task(null, "Longer", Schedule.once(MON), Duration.ofHours(3));
        task(null, "Exact", Schedule.once(MON.plusDays(1)), Duration.ofHours(8));

        List<Overload> overloads = f.stats.overloads(MON, MON.plusDays(6), Duration.ofHours(8));

        assertThat(overloads).singleElement().satisfies(o -> {
            assertThat(o.date()).isEqualTo(MON);
            assertThat(o.excess()).isEqualTo(Duration.ofHours(1));
        });
    }

    @Test
    void heatmapLevelsFollowCompletionRate() {
        Task a = task(null, "A", Schedule.repeating(MON, Recurrence.daily()), null);
        task(null, "B", Schedule.repeating(MON, Recurrence.daily()), null);
        f.completions.setCompleted(a.id(), MON, true);

        assertThat(f.stats.heatmap(MON.minusDays(1), MON.plusDays(1))).extracting(HeatmapDay::level)
                .containsExactly(-1, 2, 0);
    }

    @Test
    void taskStreaksIgnoreSkippedOccurrencesAndRankByCurrentStreak() {
        Task daily = task(null, "Journal", Schedule.repeating(MON.minusDays(4), Recurrence.daily()), null);
        Task other = task(null, "Stretch", Schedule.repeating(MON.minusDays(4), Recurrence.daily()), null);
        task(null, "Never done", Schedule.repeating(MON.minusDays(4), Recurrence.daily()), null);
        for (int d = 4; d >= 1; d--) {
            if (d != 2) {
                f.completions.setCompleted(daily.id(), MON.minusDays(d), true);
            }
        }
        f.tasks.skipOccurrence(daily.id(), MON.minusDays(2));
        f.completions.setCompleted(other.id(), MON.minusDays(4), true);

        assertThat(f.stats.streak(daily.id(), MON)).isEqualTo(new Streak(3, 3));
        assertThat(f.stats.streaks(MON, 10)).extracting(s -> s.task().title(), TaskStreak::streak).containsExactly(
                org.assertj.core.groups.Tuple.tuple("Journal", new Streak(3, 3)),
                org.assertj.core.groups.Tuple.tuple("Stretch", new Streak(0, 1)));
    }

    @Test
    void dayStreakCountsFullyCompletedDays() {
        Task daily = task(null, "Journal", Schedule.repeating(MON.minusDays(3), Recurrence.daily()), null);
        f.completions.setCompleted(daily.id(), MON.minusDays(3), true);
        f.completions.setCompleted(daily.id(), MON.minusDays(1), true);
        f.tasks.moveOccurrence(daily.id(), MON.minusDays(2), MON.plusDays(3), null);

        // Day -2 is empty (its occurrence moved away), today is still open.
        assertThat(f.stats.dayStreak(MON)).isEqualTo(2);

        f.completions.setCompleted(daily.id(), MON, true);
        assertThat(f.stats.dayStreak(MON)).isEqualTo(3);
        assertThat(f.tasks.find(daily.id()).orElseThrow().schedule().overrides())
                .containsKey(MON.minusDays(2)).containsValue(OccurrenceOverride.move(MON.minusDays(2), MON.plusDays(3)));
    }
}
