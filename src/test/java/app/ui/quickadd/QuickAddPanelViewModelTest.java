package app.ui.quickadd;

import static org.assertj.core.api.Assertions.assertThat;

import app.domain.CategoryDraft;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.ui.UiFixture;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class QuickAddPanelViewModelTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);

    private final UiFixture f = new UiFixture();
    private final QuickAddPanelViewModel vm = new QuickAddPanelViewModel(f.ui, f.services.quickAdd,
            f.services.categories, f.services.clock);

    @Test
    void submitsToTodayAtTheEndOfTheManualOrder() {
        f.services.tasks.create(new TaskDraft(null, "Existing", "", Schedule.once(TODAY), null, 4));
        f.services.categories.create(new CategoryDraft("Health", "#34C759", 0));
        vm.activate();

        vm.model().textProperty().set("stretch #health");
        assertThat(vm.model().chips()).contains("#health");

        assertThat(vm.submit()).isCompletedWithValue(true);

        Task created = f.services.tasks.findAll(false).stream().filter(t -> t.title().equals("stretch")).findFirst().orElseThrow();
        assertThat(created.schedule().startDate()).isEqualTo(TODAY);
        assertThat(created.sortOrder()).isEqualTo(5);
        assertThat(vm.model().textProperty().get()).isEmpty();
    }

    @Test
    void invalidOrEmptyLinesAreNotSubmitted() {
        assertThat(vm.submit()).isCompletedWithValue(false);
        assertThat(vm.model().errorProperty().get()).isEqualTo("Type a task first.");

        vm.model().textProperty().set("tomorrow");
        assertThat(vm.submit()).isCompletedWithValue(false);
        assertThat(vm.model().errorProperty().get()).isEqualTo("Add a title before the details.");
        assertThat(f.services.db.taskRows).isEmpty();
    }

    @Test
    void unknownCategoriesAreMarkedNew() {
        vm.activate();

        vm.model().textProperty().set("read #books");

        assertThat(vm.model().chips()).contains("#books (new)");
    }
}
