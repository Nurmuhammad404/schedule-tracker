package app.ui.screens.stats;

import static org.assertj.core.api.Assertions.assertThat;

import app.domain.CategoryDraft;
import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.service.TrendPoint;
import app.ui.UiFixture;
import app.ui.screens.stats.StatsViewModel.Period;
import app.ui.screens.stats.StatsViewModel.Snapshot;
import java.time.Duration;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class StatsViewModelTest {

    // ServiceFixture's clock reads Monday 2026-03-02, 09:00 in New York.
    private static final LocalDate MON = LocalDate.of(2026, 3, 2);

    private final UiFixture f = new UiFixture();
    private final StatsViewModel vm = new StatsViewModel(f.ui, f.services.stats, f.services.settings, f.services.clock);

    @Test
    void thisWeekUsesDailyTrendAndTheConfiguredLimit() {
        var work = f.services.categories.create(new CategoryDraft("Work", "#007AFF", 0));
        f.services.categories.setWeeklyGoal(work.id(), Duration.ofHours(10));
        Task report = f.services.tasks.create(new TaskDraft(work.id(), "Report", "", Schedule.once(MON), Duration.ofHours(9), 0));
        f.services.tasks.create(new TaskDraft(null, "Journal", "", Schedule.repeating(MON.minusDays(3), Recurrence.daily()), null, 1));
        var start = MON.atTime(6, 0).atZone(f.services.clock.getZone()).toInstant();
        f.services.timeTracking.addManual(report.id(), start, start.plusSeconds(2 * 3600), "");
        f.services.completions.setCompleted(report.id(), MON, true);

        vm.activate();

        Snapshot s = vm.snapshotProperty().get();
        assertThat(s.from()).isEqualTo(MON);
        assertThat(s.to()).isEqualTo(MON.plusDays(6));
        assertThat(s.granularity()).isEqualTo(TrendPoint.Granularity.DAY);
        assertThat(s.trend()).hasSize(7);
        assertThat(s.tracked()).isEqualTo(Duration.ofHours(2));
        assertThat(s.overloadedDays()).isEqualTo(1);
        assertThat(s.dailyLimit()).isEqualTo(Duration.ofHours(8));
        // 8 occurrences this week (the report plus 7 journal entries), 1 completed.
        assertThat(s.completionRate()).isEqualTo("13%");
        assertThat(s.hours()).singleElement().extracting(h -> h.name()).isEqualTo("Work");
        assertThat(s.goals()).singleElement().extracting(g -> g.tracked()).isEqualTo(Duration.ofHours(2));
        assertThat(s.heatmap()).hasSize(StatsViewModel.HEATMAP_WEEKS * 7);
        assertThat(s.heatmap().getFirst().date().getDayOfWeek()).isEqualTo(java.time.DayOfWeek.MONDAY);
    }

    @Test
    void longerPeriodsUseWeeklyTrend() {
        vm.activate();

        vm.periodProperty().set(Period.TWELVE_WEEKS);

        Snapshot s = vm.snapshotProperty().get();
        assertThat(s.from()).isEqualTo(MON.minusWeeks(11));
        assertThat(s.granularity()).isEqualTo(TrendPoint.Granularity.WEEK);
        assertThat(s.trend()).hasSize(12);
        assertThat(s.completionRate()).isEqualTo("—");
    }

    @Test
    void settingChangesRefreshTheScreen() {
        f.services.tasks.create(new TaskDraft(null, "Long", "", Schedule.once(MON), Duration.ofHours(5), 0));
        vm.activate();
        assertThat(vm.snapshotProperty().get().overloadedDays()).isZero();

        f.services.settings.set(app.service.settings.AppSettings.DAILY_LIMIT_MINUTES, 240);

        assertThat(vm.snapshotProperty().get().overloadedDays()).isEqualTo(1);
    }
}
