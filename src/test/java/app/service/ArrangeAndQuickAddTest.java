package app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.Category;
import app.domain.CategoryDraft;
import app.domain.QuickAdd;
import app.domain.QuickAddException;
import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ArrangeAndQuickAddTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);

    private final ServiceFixture f = new ServiceFixture();

    private Task task(String title, int sortOrder) {
        return f.tasks.create(new TaskDraft(null, title, "", Schedule.once(TODAY), null, sortOrder));
    }

    private List<String> titlesBySortOrder() {
        return f.tasks.findAll(false).stream().map(Task::title).toList();
    }

    @Test
    void reorderIsOneUndoStepAndSkipsUnchangedTasks() {
        Task a = task("A", 0);
        Task b = task("B", 1);
        Task c = task("C", 2);
        f.clearEvents();

        f.tasks.reorder(List.of(c.id(), a.id(), b.id()));

        assertThat(titlesBySortOrder()).containsExactly("C", "A", "B");
        assertThat(f.undo.state().undoLabel()).isEqualTo("Reorder Tasks");
        assertThat(f.dataEvents()).containsExactly(DataChanged.TASKS);

        f.undo.undo();
        assertThat(titlesBySortOrder()).containsExactly("A", "B", "C");

        f.undo.redo();
        assertThat(titlesBySortOrder()).containsExactly("C", "A", "B");
    }

    @Test
    void reorderingIntoTheCurrentOrderRecordsNothing() {
        Task a = task("A", 0);
        Task b = task("B", 1);
        f.undo.clear();

        f.tasks.reorder(List.of(a.id(), b.id(), a.id()));

        assertThat(f.undo.state().canUndo()).isFalse();
    }

    @Test
    void moveToCategoryChangesCategoryAndOrderTogether() {
        Category work = f.categories.create(new CategoryDraft("Work", "#007AFF", 0));
        Task inWork = f.tasks.create(new TaskDraft(work.id(), "Report", "", Schedule.once(TODAY), null, 0));
        Task loose = task("Email", 5);

        f.tasks.moveToCategory(loose.id(), work.id(), List.of(loose.id(), inWork.id()));

        assertThat(f.tasks.find(loose.id()).orElseThrow()).extracting(Task::categoryId, Task::sortOrder)
                .containsExactly(work.id(), 0);
        assertThat(f.tasks.find(inWork.id()).orElseThrow().sortOrder()).isEqualTo(1);

        f.undo.undo();
        assertThat(f.tasks.find(loose.id()).orElseThrow()).extracting(Task::categoryId, Task::sortOrder)
                .containsExactly(null, 5);
        assertThatThrownBy(() -> f.tasks.moveToCategory(loose.id(), work.id(), List.of(inWork.id())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void quickAddCreatesTaskAndReusesCategoryIgnoringCase() {
        Category health = f.categories.create(new CategoryDraft("Health", "#34C759", 0));
        QuickAdd parsed = f.quickAdd.parse("gym every mon,wed 1.5h #HEALTH tomorrow", TODAY);

        assertThat(f.quickAdd.isNewCategory(parsed)).isFalse();
        Task created = f.quickAdd.create(parsed, 3);

        assertThat(created.categoryId()).isEqualTo(health.id());
        assertThat(created.schedule()).isEqualTo(Schedule.repeating(TODAY.plusDays(1),
                Recurrence.weekly(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)));
        assertThat(created.plannedDuration()).isEqualTo(Duration.ofMinutes(90));
        assertThat(created.sortOrder()).isEqualTo(3);
        assertThat(f.categories.findAll(true)).hasSize(1);
        assertThat(f.undo.state().undoLabel()).isEqualTo("New Task");
    }

    @Test
    void quickAddCreatesMissingCategoryWithPaletteColor() {
        f.categories.create(new CategoryDraft("Work", "#000000", 0));
        QuickAdd parsed = f.quickAdd.parse("stretch #Mobility", TODAY);

        assertThat(f.quickAdd.isNewCategory(parsed)).isTrue();
        Task created = f.quickAdd.create(parsed, 0);

        Category mobility = f.categories.find(created.categoryId()).orElseThrow();
        assertThat(mobility.name()).isEqualTo("Mobility");
        assertThat(mobility.color()).isEqualTo(QuickAddService.PALETTE.get(1));
    }

    @Test
    void parseUsesTheClockForRelativeDates() {
        // ServiceFixture's clock reads 2026-03-02 in New York; the viewed day is a week later.
        QuickAdd parsed = f.quickAdd.parse("x tomorrow", TODAY.plusWeeks(1));

        assertThat(parsed.date()).isEqualTo(TODAY.plusDays(1));
        assertThatThrownBy(() -> f.quickAdd.parse("tomorrow", TODAY)).isInstanceOf(QuickAddException.class);
    }
}
