package app.ui.screens.week;

import static org.assertj.core.api.Assertions.assertThat;

import app.domain.CategoryDraft;
import app.domain.OccurrenceOverride;
import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.ui.UiFixture;
import app.ui.editor.TaskEditorViewModel;
import app.ui.screens.week.WeekViewModel.Day;
import app.ui.screens.week.WeekViewModel.PlannedBlock;
import app.ui.screens.week.WeekViewModel.TrackedBlock;
import app.ui.shell.NavigateRequested;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeekViewModelTest {

    // ServiceFixture's clock reads Monday 2026-03-02, 09:00 in New York.
    private static final LocalDate MON = LocalDate.of(2026, 3, 2);

    private final UiFixture f = new UiFixture();
    private final WeekViewModel vm = new WeekViewModel(f.ui, f.services.tasks, f.services.completions,
            f.services.timeTracking, f.services.categories, f.services.settings, f.services.clock);

    private Instant local(LocalDate date, int hour, int minute) {
        return date.atTime(hour, minute).atZone(f.services.clock.getZone()).toInstant();
    }

    private Day day(LocalDate date) {
        return vm.days().stream().filter(d -> d.date().equals(date)).findFirst().orElseThrow();
    }

    @Test
    void startsOnMondayWithSevenDaysAndMarksToday() {
        f.services.clock.set(Instant.parse("2026-03-05T15:00:00Z"));
        WeekViewModel thursday = new WeekViewModel(f.ui, f.services.tasks, f.services.completions,
                f.services.timeTracking, f.services.categories, f.services.settings, f.services.clock);

        thursday.activate();

        assertThat(thursday.weekStartProperty().get()).isEqualTo(MON);
        assertThat(thursday.days()).hasSize(7).extracting(Day::today)
                .containsExactly(false, false, false, true, false, false, false);
    }

    @Test
    void timedOccurrencesBecomeBlocksAndUntimedGoToTheAllDayStrip() {
        var health = f.services.categories.create(new CategoryDraft("Health", "#34C759", 0));
        f.services.tasks.create(new TaskDraft(health.id(), "Gym", "",
                Schedule.repeating(MON, LocalTime.of(7, 0), Recurrence.weekly(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)),
                Duration.ofMinutes(90), 0));
        f.services.tasks.create(new TaskDraft(null, "Call", "", Schedule.once(MON, LocalTime.of(23, 45)), null, 0));
        f.services.tasks.create(new TaskDraft(null, "Groceries", "", Schedule.once(MON.plusDays(1)), Duration.ofHours(1), 0));

        vm.activate();

        assertThat(day(MON).planned()).extracting(PlannedBlock::startMinute, PlannedBlock::endMinute,
                        PlannedBlock::estimated, PlannedBlock::color)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(420, 510, false, "#34C759"),
                        org.assertj.core.groups.Tuple.tuple(1425, 1440, true, null));
        assertThat(day(MON.plusDays(1)).untimed()).extracting(u -> u.item().task().title()).containsExactly("Groceries");
        assertThat(day(MON.plusDays(2)).planned()).hasSize(1);
        assertThat(day(MON).plannedTotal()).isEqualTo(Duration.ofMinutes(90));
        assertThat(day(MON.plusDays(1)).plannedTotal()).isEqualTo(Duration.ofHours(1));
        assertThat(vm.summaryProperty().get()).startsWith("Planned 4h  ·  Tracked —");
    }

    @Test
    void trackedTimeIsSplitAtMidnightAndRunningTimersCountUntilNow() {
        Task task = f.services.tasks.create(new TaskDraft(null, "Deploy", "", Schedule.once(MON, LocalTime.of(10, 0)),
                Duration.ofHours(2), 0));
        f.services.timeTracking.addManual(task.id(), local(MON.minusDays(1), 23, 0), local(MON, 1, 30), "");
        f.services.timeTracking.start(task.id());
        f.services.clock.advance(Duration.ofMinutes(20));

        vm.activate();

        assertThat(day(MON).tracked()).extracting(TrackedBlock::startMinute, TrackedBlock::endMinute, TrackedBlock::running)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(0, 90, false),
                        org.assertj.core.groups.Tuple.tuple(540, 560, true));
        assertThat(day(MON).trackedTotal()).isEqualTo(Duration.ofMinutes(110));
        assertThat(day(MON).planned().getFirst().tracked()).isEqualTo(Duration.ofMinutes(110));
    }

    @Test
    void entryRunningPastMidnightFillsTheRestOfTheDay() {
        Task task = f.services.tasks.create(new TaskDraft(null, "Night", "", Schedule.once(MON), null, 0));
        f.services.timeTracking.addManual(task.id(), local(MON, 22, 0), local(MON.plusDays(1), 2, 0), "");

        vm.activate();

        assertThat(day(MON).tracked()).extracting(TrackedBlock::endMinute).containsExactly(1440);
        assertThat(day(MON.plusDays(1)).tracked()).extracting(TrackedBlock::startMinute).containsExactly(0);
    }

    @Test
    void draggingARecurringBlockMovesOnlyThatOccurrence() {
        Task gym = f.services.tasks.create(new TaskDraft(null, "Gym", "",
                Schedule.repeating(MON, LocalTime.of(7, 0), Recurrence.daily()), Duration.ofHours(1), 0));
        vm.activate();

        vm.reschedule(day(MON).planned().getFirst().item(), MON.plusDays(1), 18 * 60 + 15);

        assertThat(f.services.tasks.find(gym.id()).orElseThrow().schedule().overrides())
                .containsEntry(MON, OccurrenceOverride.move(MON, MON.plusDays(1), LocalTime.of(18, 15)));
        assertThat(day(MON).planned()).isEmpty();
        assertThat(day(MON.plusDays(1)).planned()).extracting(PlannedBlock::startMinute).containsExactly(420, 1095);
        assertThat(f.services.undo.state().undoLabel()).isEqualTo("Reschedule");
    }

    @Test
    void droppingAnUntimedItemGivesItATimeAndResizeSetsPlannedTime() {
        Task task = f.services.tasks.create(new TaskDraft(null, "Write", "", Schedule.once(MON), null, 0));
        vm.activate();

        vm.reschedule(day(MON).untimed().getFirst().item(), MON, 10 * 60);
        assertThat(f.services.tasks.find(task.id()).orElseThrow().schedule()).isEqualTo(Schedule.once(MON, LocalTime.of(10, 0)));

        vm.resize(day(MON).planned().getFirst().item(), 5);
        assertThat(f.services.tasks.find(task.id()).orElseThrow().plannedDuration()).isEqualTo(Duration.ofMinutes(15));
        vm.resize(day(MON).planned().getFirst().item(), 105);
        assertThat(day(MON).planned()).extracting(PlannedBlock::endMinute).containsExactly(705);
    }

    @Test
    void doubleClickOnAnEmptySlotOpensAPrefilledEditor() {
        List<TaskEditorViewModel> editors = new ArrayList<>();
        vm.setOnOpenEditor(editors::add);
        vm.activate();

        vm.newTaskAt(MON.plusDays(3), 14 * 60 + 30);

        assertThat(editors).singleElement().satisfies(editor -> {
            assertThat(editor.dateProperty().get()).isEqualTo(MON.plusDays(3));
            assertThat(editor.timedProperty().get()).isTrue();
            assertThat(app.domain.QuickAddParser.parseTime(editor.timeTextProperty().get())).contains(LocalTime.of(14, 30));
        });
    }

    @Test
    void navigationByButtonsAndMenu() {
        vm.activate();

        vm.nextWeek();
        assertThat(vm.rangeTextProperty().get()).contains("9").contains("15");
        f.services.bus.publish(new NavigateRequested(NavigateRequested.Direction.TODAY));
        assertThat(vm.weekStartProperty().get()).isEqualTo(MON);

        vm.deactivate();
        f.services.bus.publish(new NavigateRequested(NavigateRequested.Direction.NEXT));
        assertThat(vm.weekStartProperty().get()).isEqualTo(MON);
    }

    @Test
    void nowLineUsesTheClock() {
        assertThat(vm.nowMinute()).isEqualTo(9 * 60);
        ZonedDateTime later = f.services.clock.instant().atZone(f.services.clock.getZone()).plusMinutes(95);
        f.services.clock.set(later.toInstant());
        assertThat(vm.nowMinute()).isEqualTo(10 * 60 + 35);
    }

    @Test
    void daysPlannedBeyondTheLimitAreFlagged() {
        f.services.settings.set(app.service.settings.AppSettings.DAILY_LIMIT_MINUTES, 120);
        f.services.tasks.create(new TaskDraft(null, "Long", "", Schedule.once(MON.plusDays(1), LocalTime.NOON),
                Duration.ofMinutes(150), 0));

        vm.activate();

        assertThat(vm.days()).extracting(Day::overloaded).containsExactly(false, true, false, false, false, false, false);
        assertThat(vm.dailyLimit()).isEqualTo(Duration.ofHours(2));
    }
}
