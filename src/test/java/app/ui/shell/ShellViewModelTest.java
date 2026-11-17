package app.ui.shell;

import static org.assertj.core.api.Assertions.assertThat;

import app.domain.Schedule;
import app.domain.TaskDraft;
import app.ui.UiFixture;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ShellViewModelTest {

    private final UiFixture f = new UiFixture();
    private final ShellViewModel shell = new ShellViewModel(f.ui, f.services.undo);

    @Test
    void editMenuTextFollowsUndoHistory() {
        assertThat(shell.undoTextProperty().get()).isEqualTo("Undo");
        assertThat(shell.canUndoProperty().get()).isFalse();

        f.services.tasks.create(new TaskDraft(null, "Gym", "", Schedule.once(LocalDate.of(2026, 3, 2)), null, 0));
        assertThat(shell.undoTextProperty().get()).isEqualTo("Undo New Task");
        assertThat(shell.canUndoProperty().get()).isTrue();

        shell.undo();
        assertThat(f.background.writes).isEqualTo(1);
        assertThat(f.services.db.taskRows).isEmpty();
        assertThat(shell.redoTextProperty().get()).isEqualTo("Redo New Task");
        assertThat(shell.undoTextProperty().get()).isEqualTo("Undo");

        shell.redo();
        assertThat(f.services.db.taskRows).hasSize(1);
    }

    @Test
    void newTaskShowsTodayAndAsksItForATask() {
        List<NewTaskRequested> requests = new ArrayList<>();
        f.services.bus.subscribe(NewTaskRequested.class, requests::add);
        shell.select(Screen.STATS);

        shell.newTask();

        assertThat(shell.selectedProperty().get()).isEqualTo(Screen.TODAY);
        assertThat(requests).containsExactly(new NewTaskRequested(false));

        shell.select(Screen.WEEK);
        shell.newTaskWithEditor();
        assertThat(shell.selectedProperty().get()).isEqualTo(Screen.TODAY);
        assertThat(requests).endsWith(new NewTaskRequested(true));
    }

    @Test
    void navigationIsBroadcastForTheVisibleScreen() {
        List<NavigateRequested> requests = new ArrayList<>();
        f.services.bus.subscribe(NavigateRequested.class, requests::add);

        shell.navigate(NavigateRequested.Direction.NEXT);

        assertThat(requests).containsExactly(new NavigateRequested(NavigateRequested.Direction.NEXT));
    }

    @Test
    void selectionCanNeverBeCleared() {
        shell.select(Screen.WEEK);

        shell.selectedProperty().set(null);

        assertThat(shell.selectedProperty().get()).isEqualTo(Screen.WEEK);
    }
}
