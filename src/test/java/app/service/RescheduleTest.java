package app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.OccurrenceOverride;
import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class RescheduleTest {

    private static final LocalDate MON = LocalDate.of(2026, 3, 2);

    private final ServiceFixture f = new ServiceFixture();

    @Test
    void oneOffTaskMovesOutrightAndCanGainOrLoseATime() {
        Task task = f.tasks.create(new TaskDraft(null, "Dentist", "", Schedule.once(MON), null, 0));

        Task moved = f.tasks.reschedule(task.id(), MON, MON.plusDays(2), LocalTime.of(15, 0));

        assertThat(moved.schedule()).isEqualTo(Schedule.once(MON.plusDays(2), LocalTime.of(15, 0)));
        assertThat(f.undo.state().undoLabel()).isEqualTo("Reschedule");
        f.undo.undo();
        assertThat(f.tasks.find(task.id()).orElseThrow().schedule()).isEqualTo(Schedule.once(MON));
    }

    @Test
    void repeatingTaskMovesOnlyThatOccurrence() {
        Task task = f.tasks.create(new TaskDraft(null, "Gym", "",
                Schedule.repeating(MON, LocalTime.of(7, 0), Recurrence.weekly(DayOfWeek.MONDAY)), null, 0));

        Task moved = f.tasks.reschedule(task.id(), MON, MON.plusDays(1), LocalTime.of(18, 0));
        assertThat(moved.schedule().overrides())
                .containsExactly(java.util.Map.entry(MON, OccurrenceOverride.move(MON, MON.plusDays(1), LocalTime.of(18, 0))));

        Task sameTimeOtherDay = f.tasks.reschedule(task.id(), MON, MON.plusDays(2), LocalTime.of(7, 0));
        assertThat(sameTimeOtherDay.schedule().overrides().get(MON))
                .isEqualTo(OccurrenceOverride.move(MON, MON.plusDays(2)));

        Task backHome = f.tasks.reschedule(task.id(), MON, MON, LocalTime.of(7, 0));
        assertThat(backHome.schedule().overrides()).isEmpty();
    }

    @Test
    void reschedulingToTheCurrentPlaceRecordsNothing() {
        Task task = f.tasks.create(new TaskDraft(null, "Gym", "", Schedule.once(MON, LocalTime.NOON), null, 0));
        f.undo.clear();

        f.tasks.reschedule(task.id(), MON, MON, LocalTime.NOON);

        assertThat(f.undo.state().canUndo()).isFalse();
    }

    @Test
    void rejectsDatesTheRuleDoesNotGenerate() {
        Task task = f.tasks.create(new TaskDraft(null, "Gym", "",
                Schedule.repeating(MON, Recurrence.weekly(DayOfWeek.MONDAY)), null, 0));

        assertThatThrownBy(() -> f.tasks.reschedule(task.id(), MON.plusDays(1), MON.plusDays(2), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void plannedDurationChangesAreUndoable() {
        Task task = f.tasks.create(new TaskDraft(null, "Gym", "", Schedule.once(MON), Duration.ofMinutes(30), 0));

        f.tasks.setPlannedDuration(task.id(), Duration.ofMinutes(75));
        assertThat(f.tasks.find(task.id()).orElseThrow().plannedDuration()).isEqualTo(Duration.ofMinutes(75));
        assertThat(f.undo.state().undoLabel()).isEqualTo("Change Duration");

        f.undo.undo();
        assertThat(f.tasks.find(task.id()).orElseThrow().plannedDuration()).isEqualTo(Duration.ofMinutes(30));
    }
}
