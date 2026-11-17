package app.ui.editor;

import app.domain.Category;
import app.domain.CategoryId;
import app.domain.QuickAddParser;
import app.domain.Recurrence;
import app.domain.RecurrenceEnd;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.service.TaskService;
import app.ui.Formats;
import app.ui.UiSupport;
import app.ui.ViewModel;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import javafx.beans.Observable;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableSet;

/**
 * Form state for creating or editing a task, validated on every change. Editing keeps the task's
 * identity, order, archive flag and occurrence overrides; only the edited fields change.
 */
public final class TaskEditorViewModel extends ViewModel {

    public enum Repeat {
        NEVER("Never"), DAILY("Daily"), WEEKLY("Weekly"), MONTHLY("Monthly");

        private final String label;

        Repeat(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum Ends {
        NEVER("Never"), ON_DATE("On date"), AFTER("After");

        private final String label;

        Ends(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private final TaskService tasks;
    private final Task original;
    private final int sortOrder;
    private final List<Category> categories;

    private final StringProperty title = new SimpleStringProperty(this, "title", "");
    private final StringProperty notes = new SimpleStringProperty(this, "notes", "");
    private final ObjectProperty<Category> category = new SimpleObjectProperty<>(this, "category");
    private final ObjectProperty<LocalDate> date = new SimpleObjectProperty<>(this, "date");
    private final BooleanProperty timed = new SimpleBooleanProperty(this, "timed");
    private final StringProperty timeText = new SimpleStringProperty(this, "timeText", "");
    private final StringProperty durationText = new SimpleStringProperty(this, "durationText", "");
    private final ObjectProperty<Repeat> repeat = new SimpleObjectProperty<>(this, "repeat", Repeat.NEVER);
    private final IntegerProperty interval = new SimpleIntegerProperty(this, "interval", 1);
    private final ObservableSet<DayOfWeek> weekdays = FXCollections.observableSet(EnumSet.noneOf(DayOfWeek.class));
    private final IntegerProperty monthDay = new SimpleIntegerProperty(this, "monthDay", 1);
    private final ObjectProperty<Ends> ends = new SimpleObjectProperty<>(this, "ends", Ends.NEVER);
    private final ObjectProperty<LocalDate> endDate = new SimpleObjectProperty<>(this, "endDate");
    private final IntegerProperty endCount = new SimpleIntegerProperty(this, "endCount", 10);

    private final ReadOnlyStringWrapper problem = new ReadOnlyStringWrapper(this, "problem", "");
    private final ReadOnlyBooleanWrapper valid = new ReadOnlyBooleanWrapper(this, "valid");

    /** New task on {@code date}. */
    public TaskEditorViewModel(UiSupport ui, TaskService tasks, List<Category> categories, LocalDate date, int sortOrder) {
        super(ui);
        this.tasks = tasks;
        this.original = null;
        this.sortOrder = sortOrder;
        this.categories = activeOrSelected(categories, null);
        this.date.set(date);
        this.monthDay.set(date.getDayOfMonth());
        this.endDate.set(date.plusMonths(1));
        watch();
    }

    /** Existing task. */
    public TaskEditorViewModel(UiSupport ui, TaskService tasks, List<Category> categories, Task task) {
        super(ui);
        this.tasks = tasks;
        this.original = task;
        this.sortOrder = task.sortOrder();
        this.categories = activeOrSelected(categories, task.categoryId());
        title.set(task.title());
        notes.set(task.notes());
        category.set(this.categories.stream().filter(c -> c.id().equals(task.categoryId())).findFirst().orElse(null));
        Schedule schedule = task.schedule();
        date.set(schedule.startDate());
        timed.set(schedule.startTime() != null);
        timeText.set(schedule.startTime() == null ? "" : Formats.time(schedule.startTime()));
        durationText.set(task.plannedDuration() == null ? "" : Formats.duration(task.plannedDuration()));
        monthDay.set(schedule.startDate().getDayOfMonth());
        endDate.set(schedule.startDate().plusMonths(1));
        load(schedule.recurrence());
        watch();
    }

    public boolean isNew() {
        return original == null;
    }

    public String windowTitle() {
        return isNew() ? "New Task" : "Edit Task";
    }

    public List<Category> categories() {
        return categories;
    }

    public StringProperty titleProperty() {
        return title;
    }

    public StringProperty notesProperty() {
        return notes;
    }

    /** null for no category. */
    public ObjectProperty<Category> categoryProperty() {
        return category;
    }

    public ObjectProperty<LocalDate> dateProperty() {
        return date;
    }

    public BooleanProperty timedProperty() {
        return timed;
    }

    public StringProperty timeTextProperty() {
        return timeText;
    }

    public StringProperty durationTextProperty() {
        return durationText;
    }

    public ObjectProperty<Repeat> repeatProperty() {
        return repeat;
    }

    public IntegerProperty intervalProperty() {
        return interval;
    }

    public ObservableSet<DayOfWeek> weekdays() {
        return weekdays;
    }

    public IntegerProperty monthDayProperty() {
        return monthDay;
    }

    public ObjectProperty<Ends> endsProperty() {
        return ends;
    }

    public ObjectProperty<LocalDate> endDateProperty() {
        return endDate;
    }

    public IntegerProperty endCountProperty() {
        return endCount;
    }

    /** Why the form cannot be saved, or empty. */
    public ReadOnlyStringProperty problemProperty() {
        return problem.getReadOnlyProperty();
    }

    public ReadOnlyBooleanProperty validProperty() {
        return valid.getReadOnlyProperty();
    }

    /** "days", "weeks" or "months" for the interval field. */
    public String intervalUnit() {
        String unit = switch (repeat.get()) {
            case WEEKLY -> "week";
            case MONTHLY -> "month";
            default -> "day";
        };
        return interval.get() == 1 ? unit : unit + "s";
    }

    /** Saves in the background. Completes normally with the stored task, or exceptionally (already reported). */
    public CompletableFuture<Task> save() {
        Optional<Task> built = build();
        if (built.isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalStateException(problem.get()));
        }
        Task task = built.get();
        if (isNew()) {
            TaskDraft draft = new TaskDraft(task.categoryId(), task.title(), task.notes(), task.schedule(),
                    task.plannedDuration(), sortOrder);
            return perform(() -> tasks.create(draft));
        }
        return perform(() -> tasks.update(task));
    }

    // ---------- Validation and building ----------

    private void watch() {
        Observable[] inputs = {title, notes, category, date, timed, timeText, durationText, repeat, interval,
                weekdays, monthDay, ends, endDate, endCount};
        for (Observable input : inputs) {
            input.addListener(o -> validate());
        }
        // Switching to weekly with nothing selected preselects the start date's weekday.
        repeat.addListener((obs, old, now) -> {
            if (now == Repeat.WEEKLY && weekdays.isEmpty() && date.get() != null) {
                weekdays.add(date.get().getDayOfWeek());
            }
        });
        validate();
    }

    private void validate() {
        build();
    }

    /** Builds the resulting task (with a placeholder id when new), setting {@link #problemProperty()}. */
    Optional<Task> build() {
        String problemText = check();
        problem.set(problemText);
        valid.set(problemText.isEmpty());
        if (!problemText.isEmpty()) {
            return Optional.empty();
        }
        try {
            LocalTime time = timed.get() ? QuickAddParser.parseTime(timeText.get()).orElseThrow() : null;
            Duration duration = durationText.get().isBlank() ? null
                    : QuickAddParser.parseDuration(durationText.get()).orElseThrow();
            Map<LocalDate, app.domain.OccurrenceOverride> overrides =
                    original == null ? Map.of() : original.schedule().overrides();
            Schedule schedule = new Schedule(date.get(), time, recurrence(), overrides);
            CategoryId categoryId = category.get() == null ? null : category.get().id();
            if (original == null) {
                return Optional.of(new TaskDraft(categoryId, title.get(), notes.get(), schedule, duration, sortOrder)
                        .toTask(app.domain.TaskId.of(Long.MAX_VALUE), java.time.Instant.EPOCH));
            }
            return Optional.of(new Task(original.id(), categoryId, title.get(), notes.get(), schedule, duration,
                    original.sortOrder(), original.archived(), original.createdAt(), original.updatedAt()));
        } catch (IllegalArgumentException | java.util.NoSuchElementException e) {
            problem.set(e.getMessage() == null ? "Check the highlighted fields." : e.getMessage());
            valid.set(false);
            return Optional.empty();
        }
    }

    private String check() {
        if (title.get() == null || title.get().isBlank()) {
            return "Enter a title.";
        }
        if (date.get() == null) {
            return "Choose a date.";
        }
        if (timed.get() && QuickAddParser.parseTime(timeText.get()).isEmpty()) {
            return "Enter a time like 9:30 or 2pm.";
        }
        if (!durationText.get().isBlank() && QuickAddParser.parseDuration(durationText.get()).isEmpty()) {
            return "Enter a planned time like 45m or 1h 30m (up to 24h).";
        }
        if (repeat.get() == Repeat.NEVER) {
            return "";
        }
        if (interval.get() < 1 || interval.get() > Recurrence.MAX_INTERVAL) {
            return "Repeat every 1 to " + Recurrence.MAX_INTERVAL + " " + intervalUnit() + ".";
        }
        if (repeat.get() == Repeat.WEEKLY && weekdays.isEmpty()) {
            return "Choose at least one weekday.";
        }
        if (repeat.get() == Repeat.MONTHLY && (monthDay.get() < 1 || monthDay.get() > 31)) {
            return "Choose a day of the month from 1 to 31.";
        }
        if (ends.get() == Ends.ON_DATE && (endDate.get() == null || endDate.get().isBefore(date.get()))) {
            return "The repeat must end on or after the start date.";
        }
        if (ends.get() == Ends.AFTER && endCount.get() < 1) {
            return "Repeat at least once.";
        }
        return "";
    }

    private Recurrence recurrence() {
        RecurrenceEnd end = switch (ends.get()) {
            case NEVER -> RecurrenceEnd.NEVER;
            case ON_DATE -> RecurrenceEnd.until(endDate.get());
            case AFTER -> RecurrenceEnd.count(endCount.get());
        };
        return switch (repeat.get()) {
            case NEVER -> Recurrence.NONE;
            case DAILY -> new Recurrence.Daily(interval.get(), end);
            case WEEKLY -> new Recurrence.Weekly(interval.get(), EnumSet.copyOf(weekdays), end);
            case MONTHLY -> new Recurrence.MonthlyByDay(interval.get(), monthDay.get(), end);
        };
    }

    private void load(Recurrence recurrence) {
        switch (recurrence) {
            case Recurrence.None none -> repeat.set(Repeat.NEVER);
            case Recurrence.Daily d -> {
                repeat.set(Repeat.DAILY);
                interval.set(d.interval());
            }
            case Recurrence.Weekly w -> {
                weekdays.addAll(w.days());
                repeat.set(Repeat.WEEKLY);
                interval.set(w.interval());
            }
            case Recurrence.MonthlyByDay m -> {
                repeat.set(Repeat.MONTHLY);
                interval.set(m.interval());
                monthDay.set(m.dayOfMonth());
            }
        }
        switch (recurrence.end()) {
            case RecurrenceEnd.Never never -> ends.set(Ends.NEVER);
            case RecurrenceEnd.Until until -> {
                ends.set(Ends.ON_DATE);
                endDate.set(until.date());
            }
            case RecurrenceEnd.Count count -> {
                ends.set(Ends.AFTER);
                endCount.set(count.occurrences());
            }
        }
    }

    /** Archived categories are offered only when the task already uses one. */
    private static List<Category> activeOrSelected(List<Category> all, CategoryId selected) {
        return all.stream().filter(c -> !c.archived() || c.id().equals(selected)).toList();
    }
}
