package app.ui.screens.today;

import static org.assertj.core.api.Assertions.assertThat;

import app.domain.Category;
import app.domain.CategoryDraft;
import app.domain.OccurrenceOverride;
import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.service.AgendaItem;
import app.ui.UiFixture;
import app.ui.editor.TaskEditorViewModel;
import app.ui.shell.NavigateRequested;
import app.ui.shell.NewTaskRequested;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class TodayViewModelTest {

    // ServiceFixture's clock reads Monday 2026-03-02, 09:00 in New York.
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);

    private final UiFixture f = new UiFixture();
    private final TodayViewModel vm = new TodayViewModel(f.ui, f.services.tasks, f.services.completions,
            f.services.timeTracking, f.services.categories, f.services.quickAdd, f.services.settings, f.services.clock);

    private Category category(String name, int order) {
        return f.services.categories.create(new CategoryDraft(name, "#007AFF", order));
    }

    private Task task(String title, Category category, int sortOrder) {
        return f.services.tasks.create(new TaskDraft(category == null ? null : category.id(), title, "",
                Schedule.once(TODAY), Duration.ofMinutes(30), sortOrder));
    }

    private List<String> labels() {
        return vm.rows().stream().map(row -> switch (row) {
            case TodayRow.Group g -> "[" + g.name() + " " + g.done() + "/" + g.total() + "]";
            case TodayRow.Item i -> i.item().task().title();
        }).toList();
    }

    private AgendaItem item(String title) {
        return vm.rows().stream().filter(TodayRow.Item.class::isInstance).map(r -> ((TodayRow.Item) r).item())
                .filter(i -> i.task().title().equals(title)).findFirst().orElseThrow();
    }

    private int rowIndex(String title) {
        return labels().indexOf(title);
    }

    @Test
    void groupsByCategoryOrderWithUncategorizedLastAndManualOrderWithin() {
        Category work = category("Work", 1);
        Category health = category("Health", 0);
        task("Report", work, 2);
        task("Email", work, 1);
        task("Gym", health, 0);
        task("Groceries", null, 0);
        f.services.completions.toggle(item0("Gym").task().id(), TODAY);

        vm.activate();

        assertThat(labels()).containsExactly(
                "[Health 1/1]", "Gym", "[Work 0/2]", "Email", "Report", "[No Category 0/1]", "Groceries");
    }

    private AgendaItem item0(String title) {
        return f.services.tasks.agenda(TODAY, TODAY).stream().filter(i -> i.task().title().equals(title)).findFirst().orElseThrow();
    }

    @Test
    void listIsFlatWhenNothingIsCategorized() {
        category("Unused", 0);
        task("B", null, 1);
        task("A", null, 0);

        vm.activate();

        assertThat(labels()).containsExactly("A", "B");
    }

    @Test
    void summarizesPlannedTrackedAndDone() {
        Task report = task("Report", null, 0);
        task("Email", null, 1);
        ZonedDateTime nine = TODAY.atTime(9, 0).atZone(f.services.clock.getZone());
        f.services.timeTracking.addManual(report.id(), nine.toInstant(), nine.plusMinutes(15).toInstant(), "");
        f.services.completions.toggle(report.id(), TODAY);

        vm.activate();

        assertThat(vm.summaryProperty().get()).isEqualTo("Planned 1h  ·  Tracked 15m  ·  1 of 2 done");
        assertThat(vm.progressProperty().get()).isEqualTo(0.25);
        assertThat(vm.rows()).filteredOn(TodayRow.Item.class::isInstance).first()
                .extracting(r -> ((TodayRow.Item) r).tracked()).isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    void emptyDayHasNoSummary() {
        vm.activate();

        assertThat(vm.rows()).isEmpty();
        assertThat(vm.summaryProperty().get()).isEmpty();
    }

    @Test
    void navigatesBetweenDaysAndRespondsToMenuOnlyWhenVisible() {
        f.services.tasks.create(new TaskDraft(null, "Tomorrow's", "", Schedule.once(TODAY.plusDays(1)), null, 0));
        vm.activate();
        assertThat(vm.titleProperty().get()).isEqualTo("Today");

        vm.nextDay();
        assertThat(vm.titleProperty().get()).isEqualTo("Tomorrow");
        assertThat(labels()).containsExactly("Tomorrow's");

        f.services.bus.publish(new NavigateRequested(NavigateRequested.Direction.PREVIOUS));
        f.services.bus.publish(new NavigateRequested(NavigateRequested.Direction.PREVIOUS));
        assertThat(vm.titleProperty().get()).isEqualTo("Yesterday");

        vm.deactivate();
        f.services.bus.publish(new NavigateRequested(NavigateRequested.Direction.TODAY));
        assertThat(vm.dateProperty().get()).isEqualTo(TODAY.minusDays(1));

        vm.activate();
        f.services.bus.publish(new NavigateRequested(NavigateRequested.Direction.TODAY));
        assertThat(vm.dateProperty().get()).isEqualTo(TODAY);
        vm.previousDay();
        vm.previousDay();
        assertThat(vm.titleProperty().get()).isEqualTo("Saturday");
    }

    @Test
    void quickAddPreviewsSubmitsAndClears() {
        category("Health", 0);
        vm.activate();

        vm.quickTextProperty().set("gym every mon,wed 1.5h #health tomorrow");
        assertThat(vm.previewChips()).containsExactly(
                "“gym”", "Tue, Mar 3", "Every Mon, Wed", "1h 30m", "#health");
        assertThat(vm.quickErrorProperty().get()).isEmpty();

        vm.submitQuickAdd();

        assertThat(vm.quickTextProperty().get()).isEmpty();
        assertThat(vm.previewChips()).isEmpty();
        Task created = f.services.tasks.findAll(false).getFirst();
        assertThat(created.schedule().recurrence()).isEqualTo(Recurrence.weekly(java.time.DayOfWeek.MONDAY,
                java.time.DayOfWeek.WEDNESDAY));
        assertThat(created.categoryId()).isNotNull();
    }

    @Test
    void quickAddMarksUnknownCategoriesAndShowsErrors() {
        vm.activate();

        vm.quickTextProperty().set("stretch #mobility");
        assertThat(vm.previewChips()).contains("#mobility (new)");

        vm.quickTextProperty().set("tomorrow 7am");
        assertThat(vm.previewChips()).isEmpty();
        assertThat(vm.quickErrorProperty().get()).isEqualTo("Add a title before the details.");

        vm.submitQuickAdd();
        assertThat(f.services.db.taskRows).isEmpty();
        assertThat(vm.quickTextProperty().get()).isEqualTo("tomorrow 7am");
    }

    @Test
    void quickAddWithoutADateUsesTheViewedDay() {
        vm.activate();
        vm.nextDay();

        vm.quickTextProperty().set("water plants");
        vm.submitQuickAdd();

        assertThat(labels()).containsExactly("water plants");
        assertThat(f.services.tasks.findAll(false).getFirst().schedule().startDate()).isEqualTo(TODAY.plusDays(1));
    }

    @Test
    void newTaskRequestsFocusQuickAddOrOpenTheEditor() {
        List<String> calls = new ArrayList<>();
        List<TaskEditorViewModel> editors = new ArrayList<>();
        vm.setOnFocusQuickAdd(() -> calls.add("focus"));
        vm.setOnOpenEditor(editors::add);
        vm.activate();
        vm.nextDay();

        f.services.bus.publish(new NewTaskRequested(false));
        f.services.bus.publish(new NewTaskRequested(true));

        assertThat(calls).containsExactly("focus");
        assertThat(editors).singleElement().satisfies(editor -> {
            assertThat(editor.isNew()).isTrue();
            assertThat(editor.dateProperty().get()).isEqualTo(TODAY.plusDays(1));
        });
    }

    @Test
    void dropReordersWithinAGroupAsOneUndoStep() {
        task("A", null, 0);
        task("B", null, 1);
        task("C", null, 2);
        vm.activate();

        vm.drop(item("C").task().id(), rowIndex("A"), false);
        assertThat(labels()).containsExactly("C", "A", "B");

        vm.drop(item("C").task().id(), rowIndex("B"), true);
        assertThat(labels()).containsExactly("A", "B", "C");

        f.services.undo.undo();
        assertThat(labels()).containsExactly("C", "A", "B");
        assertThat(f.services.undo.state().undoLabel()).isEqualTo("Reorder Tasks");
    }

    @Test
    void dropOntoAnotherGroupMovesTheTaskIntoThatCategory() {
        Category work = category("Work", 0);
        task("Report", work, 0);
        task("Email", work, 1);
        task("Groceries", null, 0);
        vm.activate();

        vm.drop(item("Groceries").task().id(), rowIndex("Email"), false);
        assertThat(labels()).containsExactly("[Work 0/3]", "Report", "Groceries", "Email");
        assertThat(f.services.undo.state().undoLabel()).isEqualTo("Move to Category");

        vm.drop(item("Groceries").task().id(), rowIndex("[Work 0/3]"), false);
        assertThat(labels()).containsExactly("[Work 0/3]", "Groceries", "Report", "Email");
    }

    @Test
    void keyboardMovesStayWithinTheGroup() {
        task("A", null, 0);
        task("B", null, 1);
        vm.activate();

        vm.moveUp(item("A").task().id());
        assertThat(labels()).containsExactly("A", "B");
        assertThat(f.services.undo.state().undoLabel()).isEqualTo("New Task");

        vm.moveDown(item("A").task().id());
        assertThat(labels()).containsExactly("B", "A");
    }

    @Test
    void toggleSkipAndPostpone() {
        Task once = task("Dentist", null, 0);
        Task daily = f.services.tasks.create(new TaskDraft(null, "Inbox", "", Schedule.repeating(TODAY, Recurrence.daily()), null, 1));
        vm.activate();

        vm.toggle(item("Dentist"));
        assertThat(item("Dentist").completed()).isTrue();

        vm.postpone(item("Dentist"));
        assertThat(f.services.tasks.find(once.id()).orElseThrow().schedule().startDate()).isEqualTo(TODAY.plusDays(1));

        vm.postpone(item("Inbox"));
        assertThat(f.services.tasks.find(daily.id()).orElseThrow().schedule().overrides())
                .containsEntry(TODAY, OccurrenceOverride.move(TODAY, TODAY.plusDays(1)));
        assertThat(labels()).isEmpty();

        vm.nextDay();
        vm.skip(item("Inbox"));
        assertThat(labels()).containsExactly("Dentist", "Inbox");
    }

    @Test
    void deleteIsUndoable() {
        task("Dentist", null, 0);
        vm.activate();

        vm.delete(item("Dentist"));
        assertThat(vm.rows()).isEmpty();

        f.services.undo.undo();
        assertThat(labels()).containsExactly("Dentist");
    }

    @Test
    void timerToggleMarksTheRunningRow() {
        task("Report", null, 0);
        task("Email", null, 1);
        vm.activate();

        vm.toggleTimer(item("Report"));
        assertThat(vm.rows()).filteredOn(r -> r instanceof TodayRow.Item i && i.running())
                .extracting(r -> ((TodayRow.Item) r).item().task().title()).containsExactly("Report");

        vm.toggleTimer(item("Email"));
        assertThat(vm.rows()).filteredOn(r -> r instanceof TodayRow.Item i && i.running())
                .extracting(r -> ((TodayRow.Item) r).item().task().title()).containsExactly("Email");

        vm.toggleTimer(item("Email"));
        assertThat(vm.rows()).noneMatch(r -> r instanceof TodayRow.Item i && i.running());
    }

    @Test
    void timeEntriesOpenForTheTask() {
        task("Report", null, 0);
        List<app.ui.timer.TimeEntriesViewModel> opened = new ArrayList<>();
        vm.setOnOpenTimeEntries(opened::add);
        vm.activate();

        vm.openTimeEntries(item("Report"));

        assertThat(opened).singleElement().extracting(e -> e.task().title()).isEqualTo("Report");
    }

    @Test
    void warnsWhenThePlannedDayExceedsTheLimitAndFollowsSettingChanges() {
        f.services.tasks.create(new TaskDraft(null, "Deep work", "", Schedule.once(TODAY), Duration.ofHours(7), 0));
        f.services.tasks.create(new TaskDraft(null, "Meetings", "", Schedule.once(TODAY), Duration.ofMinutes(90), 1));
        vm.activate();

        assertThat(vm.overloadWarningProperty().get())
                .isEqualTo("Planned 8h 30m is 30m over your 8h daily limit.");

        f.services.settings.set(app.service.settings.AppSettings.DAILY_LIMIT_MINUTES, 9 * 60);
        assertThat(vm.overloadWarningProperty().get()).isEmpty();
    }
}
