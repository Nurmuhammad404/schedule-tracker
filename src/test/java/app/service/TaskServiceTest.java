package app.service;

import static java.time.DayOfWeek.MONDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.Completion;
import app.domain.OccurrenceOverride;
import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.domain.TaskId;
import app.domain.TimeEntryDraft;
import app.repository.EntityNotFoundException;
import app.service.undo.UndoState;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class TaskServiceTest {

    private static final LocalDate MAR_2 = LocalDate.of(2026, 3, 2);

    private final ServiceFixture f = new ServiceFixture();

    private static TaskDraft weeklyGym() {
        return new TaskDraft(null, "Gym", "", Schedule.repeating(MAR_2, LocalTime.of(7, 0), Recurrence.weekly(MONDAY)),
                Duration.ofMinutes(60), 0);
    }

    @Test
    void createPublishesAfterCommitAndIsUndoable() {
        Task created = f.tasks.create(weeklyGym());

        assertThat(f.tasks.find(created.id())).contains(created);
        assertThat(f.dataEvents()).contains(DataChanged.TASKS);
        assertThat(f.deliveredInsideTransaction).containsOnly(false);
        assertThat(f.undo.state()).isEqualTo(new UndoState(true, false, "New Task", ""));

        f.undo.undo();
        assertThat(f.tasks.find(created.id())).isEmpty();

        f.undo.redo();
        assertThat(f.tasks.find(created.id())).contains(created);
    }

    @Test
    void redoOfCreateKeepsIdSoLaterHistoryStillApplies() {
        Task created = f.tasks.create(weeklyGym());
        f.completions.setCompleted(created.id(), MAR_2, true);

        f.undo.undo();
        f.undo.undo();
        assertThat(f.db.taskRows).isEmpty();

        f.undo.redo();
        f.undo.redo();
        assertThat(f.completions.isCompleted(created.id(), MAR_2)).isTrue();
    }

    @Test
    void updateIsUndoableToThePreviousVersion() {
        Task created = f.tasks.create(weeklyGym());
        Task renamed = new Task(created.id(), null, "Gym (heavy)", "squats", created.schedule(),
                Duration.ofMinutes(90), 0, false, created.createdAt(), created.updatedAt());

        f.tasks.update(renamed);
        assertThat(f.tasks.find(created.id())).get().extracting(Task::title).isEqualTo("Gym (heavy)");
        assertThat(f.undo.state().undoLabel()).isEqualTo("Edit Task");

        f.undo.undo();
        assertThat(f.tasks.find(created.id())).get().extracting(Task::title, Task::plannedDuration)
                .containsExactly("Gym", Duration.ofMinutes(60));
    }

    @Test
    void deleteUndoRestoresCompletionsAndTimeEntries() {
        Task created = f.tasks.create(weeklyGym());
        f.completions.setCompleted(created.id(), MAR_2, true);
        f.db.timeEntries.create(new TimeEntryDraft(created.id(), ServiceFixture.T0, ServiceFixture.T0.plusSeconds(600), "set 1"));
        List<Completion> completionsBefore = f.db.completions.findByTask(created.id());
        var entriesBefore = f.db.timeEntries.findByTask(created.id());

        f.tasks.delete(created.id());
        assertThat(f.db.completionRows).isEmpty();
        assertThat(f.db.timeEntryRows).isEmpty();
        assertThat(f.undo.state().undoLabel()).isEqualTo("Delete “Gym”");

        f.undo.undo();
        assertThat(f.db.completions.findByTask(created.id())).isEqualTo(completionsBefore);
        assertThat(f.db.timeEntries.findByTask(created.id())).isEqualTo(entriesBefore);
        assertThat(f.dataEvents()).contains(DataChanged.TASKS, DataChanged.COMPLETIONS, DataChanged.TIME_ENTRIES);
    }

    @Test
    void occurrenceOverridesAreUndoableEdits() {
        Task task = f.tasks.create(weeklyGym());
        LocalDate mar9 = MAR_2.plusWeeks(1);

        f.tasks.skipOccurrence(task.id(), MAR_2);
        f.tasks.moveOccurrence(task.id(), mar9, mar9.plusDays(1), LocalTime.of(18, 0));

        assertThat(f.tasks.agenda(MAR_2, MAR_2.plusDays(14))).extracting(i -> i.occurrence().date())
                .containsExactly(mar9.plusDays(1), MAR_2.plusWeeks(2));

        f.undo.undo();
        assertThat(f.tasks.find(task.id()).orElseThrow().schedule().overrides())
                .containsOnlyKeys(MAR_2).containsValue(OccurrenceOverride.skip(MAR_2));

        f.tasks.resetOccurrence(task.id(), MAR_2);
        assertThat(f.tasks.find(task.id()).orElseThrow().schedule().overrides()).isEmpty();
    }

    @Test
    void overridingADateTheRuleDoesNotGenerateIsRejected() {
        Task task = f.tasks.create(weeklyGym());

        assertThatThrownBy(() -> f.tasks.skipOccurrence(task.id(), MAR_2.plusDays(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(f.undo.state().undoLabel()).isEqualTo("New Task");
    }

    @Test
    void agendaJoinsCompletionByOriginalDateEvenWhenMoved() {
        Task task = f.tasks.create(weeklyGym());
        LocalDate mar9 = MAR_2.plusWeeks(1);
        f.tasks.moveOccurrence(task.id(), MAR_2, mar9.plusDays(2), null);
        f.completions.setCompleted(task.id(), MAR_2, true);

        List<AgendaItem> week2 = f.tasks.agenda(mar9, mar9.plusDays(6));

        assertThat(week2).extracting(i -> i.occurrence().date(), AgendaItem::completed)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(mar9, false),
                        org.assertj.core.groups.Tuple.tuple(mar9.plusDays(2), true));
    }

    @Test
    void agendaOrdersByDateTimeThenSortOrder() {
        Task late = f.tasks.create(new TaskDraft(null, "Late", "", Schedule.once(MAR_2, LocalTime.of(20, 0)), null, 0));
        Task allDayB = f.tasks.create(new TaskDraft(null, "All-day B", "", Schedule.once(MAR_2), null, 2));
        Task allDayA = f.tasks.create(new TaskDraft(null, "All-day A", "", Schedule.once(MAR_2), null, 1));
        Task early = f.tasks.create(new TaskDraft(null, "Early", "", Schedule.once(MAR_2, LocalTime.of(6, 0)), null, 9));

        assertThat(f.tasks.agenda(MAR_2, MAR_2)).extracting(i -> i.task().id())
                .containsExactly(allDayA.id(), allDayB.id(), early.id(), late.id());
    }

    @Test
    void archivedTasksDisappearFromAgendaAndArchivingIsUndoable() {
        Task task = f.tasks.create(weeklyGym());

        f.tasks.setArchived(task.id(), true);
        assertThat(f.tasks.agenda(MAR_2, MAR_2)).isEmpty();

        f.undo.undo();
        assertThat(f.tasks.agenda(MAR_2, MAR_2)).hasSize(1);
    }

    @Test
    void operationsOnMissingTasksFailWithoutTouchingHistory() {
        assertThatThrownBy(() -> f.tasks.delete(TaskId.of(404))).isInstanceOf(EntityNotFoundException.class);
        assertThat(f.undo.state()).isEqualTo(UndoState.EMPTY);
        assertThat(f.events).isEmpty();
    }
}
