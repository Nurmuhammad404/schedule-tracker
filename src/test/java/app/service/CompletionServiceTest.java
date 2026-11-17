package app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.Completion;
import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import java.time.Duration;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CompletionServiceTest {

    private static final LocalDate MAR_2 = LocalDate.of(2026, 3, 2);

    private final ServiceFixture f = new ServiceFixture();
    private Task everyOtherDay;

    @BeforeEach
    void setUp() {
        everyOtherDay = f.tasks.create(new TaskDraft(null, "Run", "",
                Schedule.repeating(MAR_2, Recurrence.everyNDays(2)), null, 0));
        f.undo.clear();
        f.clearEvents();
    }

    @Test
    void toggleCompletesWithClockTimeAndPublishesAfterCommit() {
        assertThat(f.completions.toggle(everyOtherDay.id(), MAR_2)).isTrue();

        assertThat(f.db.completions.find(everyOtherDay.id(), MAR_2))
                .contains(new Completion(everyOtherDay.id(), MAR_2, ServiceFixture.T0));
        assertThat(f.dataEvents()).containsExactly(DataChanged.COMPLETIONS);
        assertThat(f.deliveredInsideTransaction).containsOnly(false);
        assertThat(f.undo.state().undoLabel()).isEqualTo("Complete Task");

        assertThat(f.completions.toggle(everyOtherDay.id(), MAR_2)).isFalse();
        assertThat(f.completions.isCompleted(everyOtherDay.id(), MAR_2)).isFalse();
        assertThat(f.undo.state().undoLabel()).isEqualTo("Mark Incomplete");
    }

    @Test
    void undoOfUncompleteRestoresOriginalCompletionTime() {
        f.completions.setCompleted(everyOtherDay.id(), MAR_2, true);
        f.clock.advance(Duration.ofHours(3));
        f.completions.setCompleted(everyOtherDay.id(), MAR_2, false);

        f.undo.undo();

        assertThat(f.db.completions.find(everyOtherDay.id(), MAR_2)).get()
                .extracting(Completion::completedAt).isEqualTo(ServiceFixture.T0);
    }

    @Test
    void undoAndRedoRoundTrip() {
        f.completions.setCompleted(everyOtherDay.id(), MAR_2, true);

        f.undo.undo();
        assertThat(f.completions.isCompleted(everyOtherDay.id(), MAR_2)).isFalse();

        f.clock.advance(Duration.ofHours(1));
        f.undo.redo();
        assertThat(f.db.completions.find(everyOtherDay.id(), MAR_2)).get()
                .extracting(Completion::completedAt).isEqualTo(ServiceFixture.T0);
    }

    @Test
    void settingTheCurrentStateIsANoOpWithoutUndoStep() {
        f.completions.setCompleted(everyOtherDay.id(), MAR_2, false);

        assertThat(f.undo.state().canUndo()).isFalse();
        assertThat(f.events).isEmpty();
    }

    @Test
    void rejectsDatesTheTaskDoesNotOccurOn() {
        assertThatThrownBy(() -> f.completions.toggle(everyOtherDay.id(), MAR_2.plusDays(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(f.db.completionRows).isEmpty();
    }
}
