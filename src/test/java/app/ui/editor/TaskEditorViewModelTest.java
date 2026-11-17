package app.ui.editor;

import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.THURSDAY;
import static org.assertj.core.api.Assertions.assertThat;

import app.domain.Category;
import app.domain.CategoryDraft;
import app.domain.OccurrenceOverride;
import app.domain.Recurrence;
import app.domain.RecurrenceEnd;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.ui.UiFixture;
import app.ui.editor.TaskEditorViewModel.Ends;
import app.ui.editor.TaskEditorViewModel.Repeat;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class TaskEditorViewModelTest {

    private static final LocalDate MAR_2 = LocalDate.of(2026, 3, 2);

    private final UiFixture f = new UiFixture();

    private TaskEditorViewModel newEditor(List<Category> categories) {
        return new TaskEditorViewModel(f.ui, f.services.tasks, categories, MAR_2, 7);
    }

    @Test
    void newTaskIsInvalidUntilTitledThenSavesEveryField() {
        Category health = f.services.categories.create(new CategoryDraft("Health", "#34C759", 0));
        TaskEditorViewModel editor = newEditor(List.of(health));
        assertThat(editor.validProperty().get()).isFalse();
        assertThat(editor.problemProperty().get()).isEqualTo("Enter a title.");

        editor.titleProperty().set("Gym");
        editor.categoryProperty().set(health);
        editor.timedProperty().set(true);
        editor.timeTextProperty().set("7:30am");
        editor.durationTextProperty().set("1h 30m");
        editor.repeatProperty().set(Repeat.WEEKLY);
        editor.weekdays().add(THURSDAY);
        editor.intervalProperty().set(2);
        editor.endsProperty().set(Ends.AFTER);
        editor.endCountProperty().set(5);
        editor.notesProperty().set("legs");
        assertThat(editor.validProperty().get()).isTrue();

        editor.save();

        Task saved = f.services.tasks.findAll(false).getFirst();
        assertThat(saved.title()).isEqualTo("Gym");
        assertThat(saved.notes()).isEqualTo("legs");
        assertThat(saved.categoryId()).isEqualTo(health.id());
        assertThat(saved.plannedDuration()).isEqualTo(Duration.ofMinutes(90));
        assertThat(saved.sortOrder()).isEqualTo(7);
        assertThat(saved.schedule()).isEqualTo(Schedule.repeating(MAR_2, LocalTime.of(7, 30),
                Recurrence.everyNWeeks(2, java.util.Set.of(MONDAY, THURSDAY)).withEnd(RecurrenceEnd.count(5))));
        assertThat(f.services.undo.state().undoLabel()).isEqualTo("New Task");
    }

    @Test
    void switchingToWeeklyPreselectsTheStartWeekday() {
        TaskEditorViewModel editor = newEditor(List.of());

        editor.repeatProperty().set(Repeat.WEEKLY);

        assertThat(editor.weekdays()).containsExactly(MONDAY);
        assertThat(editor.intervalUnit()).isEqualTo("week");
        editor.intervalProperty().set(3);
        assertThat(editor.intervalUnit()).isEqualTo("weeks");
    }

    @Test
    void reportsTheFirstProblemInPlainLanguage() {
        TaskEditorViewModel editor = newEditor(List.of());
        editor.titleProperty().set("x");

        editor.timedProperty().set(true);
        editor.timeTextProperty().set("lunchtime");
        assertThat(editor.problemProperty().get()).isEqualTo("Enter a time like 9:30 or 2pm.");
        editor.timeTextProperty().set("12:15");

        editor.durationTextProperty().set("forever");
        assertThat(editor.problemProperty().get()).startsWith("Enter a planned time");
        editor.durationTextProperty().set("");

        editor.repeatProperty().set(Repeat.WEEKLY);
        editor.weekdays().clear();
        assertThat(editor.problemProperty().get()).isEqualTo("Choose at least one weekday.");
        editor.weekdays().add(DayOfWeek.FRIDAY);

        editor.endsProperty().set(Ends.ON_DATE);
        editor.endDateProperty().set(MAR_2.minusDays(1));
        assertThat(editor.problemProperty().get()).isEqualTo("The repeat must end on or after the start date.");
        editor.endDateProperty().set(MAR_2);
        assertThat(editor.validProperty().get()).isTrue();
    }

    @Test
    void editingLoadsFieldsAndPreservesIdentityOrderAndOverrides() {
        Schedule schedule = Schedule.repeating(MAR_2, LocalTime.of(19, 5),
                        Recurrence.everyNMonthsOnDay(2, 31).withEnd(RecurrenceEnd.until(LocalDate.of(2026, 12, 31))))
                .withOverride(OccurrenceOverride.skip(LocalDate.of(2026, 3, 31)));
        Task original = f.services.tasks.create(new TaskDraft(null, "Rent", "", schedule, Duration.ofMinutes(15), 4));

        TaskEditorViewModel editor = new TaskEditorViewModel(f.ui, f.services.tasks, List.of(), original);

        assertThat(editor.isNew()).isFalse();
        assertThat(editor.repeatProperty().get()).isEqualTo(Repeat.MONTHLY);
        assertThat(editor.intervalProperty().get()).isEqualTo(2);
        assertThat(editor.monthDayProperty().get()).isEqualTo(31);
        assertThat(editor.endsProperty().get()).isEqualTo(Ends.ON_DATE);
        assertThat(editor.durationTextProperty().get()).isEqualTo("15m");
        assertThat(editor.validProperty().get()).as(editor.problemProperty().get()).isTrue();

        editor.titleProperty().set("Pay rent");
        editor.save();

        Task saved = f.services.tasks.find(original.id()).orElseThrow();
        assertThat(saved.title()).isEqualTo("Pay rent");
        assertThat(saved.sortOrder()).isEqualTo(4);
        assertThat(saved.schedule()).isEqualTo(schedule);
        assertThat(f.services.undo.state().undoLabel()).isEqualTo("Edit Task");
    }

    @Test
    void timeFormattedForUsersParsesBack() {
        assertThat(app.domain.QuickAddParser.parseTime(app.ui.Formats.time(LocalTime.of(19, 5), Locale.US)))
                .contains(LocalTime.of(19, 5));
    }

    @Test
    void archivedCategoriesAreOfferedOnlyWhenAlreadyUsed() {
        Category active = f.services.categories.create(new CategoryDraft("Active", "#000000", 0));
        Category old = f.services.categories.setArchived(
                f.services.categories.create(new CategoryDraft("Old", "#000000", 1)).id(), true);
        Task usesOld = f.services.tasks.create(new TaskDraft(old.id(), "Legacy", "", Schedule.once(MAR_2), null, 0));
        List<Category> all = List.of(active, old);

        assertThat(newEditor(all).categories()).containsExactly(active);
        TaskEditorViewModel editing = new TaskEditorViewModel(f.ui, f.services.tasks, all, usesOld);
        assertThat(editing.categories()).containsExactly(active, old);
        assertThat(editing.categoryProperty().get()).isEqualTo(old);
    }
}
