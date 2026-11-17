package app.ui.screens.today;

import app.domain.Category;
import app.domain.CategoryId;
import app.domain.QuickAdd;
import app.domain.QuickAddException;
import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskId;
import app.service.AgendaItem;
import app.service.CategoryService;
import app.service.CompletionService;
import app.service.DataChanged;
import app.service.QuickAddService;
import app.service.TaskService;
import app.service.TimeTrackingService;
import app.ui.Formats;
import app.ui.UiSupport;
import app.ui.ViewModel;
import app.ui.editor.TaskEditorViewModel;
import app.ui.timer.TimeEntriesViewModel;
import app.ui.shell.NavigateRequested;
import app.ui.shell.NewTaskRequested;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * One day's plan: occurrences grouped by category in manual order, completion toggles, planned
 * versus tracked time, the keyboard quick-add bar, and reordering. Every change is undoable through
 * the services.
 */
public final class TodayViewModel extends ViewModel {

    static final String NO_CATEGORY = "No Category";

    /** Everything one refresh needs, loaded in a single background call. */
    record DayData(List<AgendaItem> items, Map<TaskId, Duration> tracked, List<Category> categories,
                   java.util.Set<TaskId> running, Duration dailyLimit) {
    }

    private final TaskService tasks;
    private final CompletionService completions;
    private final TimeTrackingService timeTracking;
    private final CategoryService categories;
    private final QuickAddService quickAdd;
    private final app.service.settings.SettingsService settings;
    private final Clock clock;

    private final ReadOnlyObjectWrapper<LocalDate> date;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(this, "title");
    private final ReadOnlyStringWrapper subtitle = new ReadOnlyStringWrapper(this, "subtitle");
    private final ObservableList<TodayRow> rows = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper summary = new ReadOnlyStringWrapper(this, "summary", "");
    private final ReadOnlyDoubleWrapper progress = new ReadOnlyDoubleWrapper(this, "progress");
    private final ReadOnlyStringWrapper overloadWarning = new ReadOnlyStringWrapper(this, "overloadWarning", "");

    private final app.ui.quickadd.QuickAddModel quick;

    private List<Category> categoryList = List.of();
    private Runnable onFocusQuickAdd = () -> { };
    private Consumer<TaskEditorViewModel> onOpenEditor = editor -> { };
    private Consumer<TimeEntriesViewModel> onOpenTimeEntries = entries -> { };

    public TodayViewModel(UiSupport ui, TaskService tasks, CompletionService completions,
                          TimeTrackingService timeTracking, CategoryService categories,
                          QuickAddService quickAdd, app.service.settings.SettingsService settings, Clock clock) {
        super(ui);
        this.tasks = tasks;
        this.completions = completions;
        this.timeTracking = timeTracking;
        this.categories = categories;
        this.quickAdd = quickAdd;
        this.settings = settings;
        this.clock = clock;
        this.date = new ReadOnlyObjectWrapper<>(this, "date", today());
        this.quick = new app.ui.quickadd.QuickAddModel(quickAdd, clock, () -> date.get());
        updateTitles();

        date.addListener((obs, old, now) -> {
            updateTitles();
            quick.update();
            invalidate();
        });
        refreshOn(DataChanged.class, app.service.settings.SettingChanged.class);
        on(NewTaskRequested.class, request -> {
            if (request.withEditor()) {
                newTaskInEditor();
            } else {
                onFocusQuickAdd.run();
            }
        });
        on(NavigateRequested.class, request -> {
            if (isActive()) {
                switch (request.direction()) {
                    case PREVIOUS -> previousDay();
                    case NEXT -> nextDay();
                    case TODAY -> goToToday();
                }
            }
        });
    }

    // ---------- Properties ----------

    public ReadOnlyObjectProperty<LocalDate> dateProperty() {
        return date.getReadOnlyProperty();
    }

    /** "Today", "Tomorrow", "Yesterday" or the weekday name. */
    public ReadOnlyStringProperty titleProperty() {
        return title.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty subtitleProperty() {
        return subtitle.getReadOnlyProperty();
    }

    public ObservableList<TodayRow> rows() {
        return rows;
    }

    /** "Planned 4h · Tracked 1h 15m · 1 of 4 done". */
    public ReadOnlyStringProperty summaryProperty() {
        return summary.getReadOnlyProperty();
    }

    /** Tracked over planned, capped at 1. */
    public ReadOnlyDoubleProperty progressProperty() {
        return progress.getReadOnlyProperty();
    }

    /** Empty unless the day's planned time exceeds the daily limit set in Settings. */
    public ReadOnlyStringProperty overloadWarningProperty() {
        return overloadWarning.getReadOnlyProperty();
    }

    public StringProperty quickTextProperty() {
        return quick.textProperty();
    }

    /** What the quick-add line will create, as short labels: title, date, time, repeat, duration, category. */
    public ObservableList<String> previewChips() {
        return quick.chips();
    }

    public ReadOnlyStringProperty quickErrorProperty() {
        return quick.errorProperty();
    }

    public void setOnFocusQuickAdd(Runnable handler) {
        onFocusQuickAdd = handler == null ? () -> { } : handler;
    }

    public void setOnOpenEditor(Consumer<TaskEditorViewModel> handler) {
        onOpenEditor = handler == null ? editor -> { } : handler;
    }

    public void setOnOpenTimeEntries(Consumer<TimeEntriesViewModel> handler) {
        onOpenTimeEntries = handler == null ? entries -> { } : handler;
    }

    // ---------- Navigation ----------

    public void previousDay() {
        date.set(date.get().minusDays(1));
    }

    public void nextDay() {
        date.set(date.get().plusDays(1));
    }

    public void goToToday() {
        date.set(today());
    }

    // ---------- Task actions ----------

    public void toggle(AgendaItem item) {
        perform(() -> completions.toggle(item.task().id(), item.occurrence().originalDate()));
    }

    public void delete(AgendaItem item) {
        perform(() -> {
            tasks.delete(item.task().id());
        });
    }

    /** Skips a repeating task's occurrence; for a one-off task this does nothing. */
    public void skip(AgendaItem item) {
        if (item.task().isRecurring()) {
            perform(() -> tasks.skipOccurrence(item.task().id(), item.occurrence().originalDate()));
        }
    }

    /** Moves this occurrence (or a one-off task) to the next day. */
    public void postpone(AgendaItem item) {
        Task task = item.task();
        LocalDate target = item.occurrence().date().plusDays(1);
        if (task.isRecurring()) {
            perform(() -> tasks.moveOccurrence(task.id(), item.occurrence().originalDate(), target, null));
        } else {
            Schedule moved = new Schedule(target, task.schedule().startTime(), Recurrence.NONE, Map.of());
            perform(() -> tasks.update(task.withSchedule(moved)));
        }
    }

    /** Starts this task's timer (stopping any other) or stops it if it is running. */
    public void toggleTimer(AgendaItem item) {
        perform(() -> timeTracking.toggle(item.task().id()));
    }

    public void openTimeEntries(AgendaItem item) {
        onOpenTimeEntries.accept(new TimeEntriesViewModel(ui, timeTracking, item.task(), clock));
    }

    public void edit(AgendaItem item) {
        onOpenEditor.accept(new TaskEditorViewModel(ui, tasks, categoryList, item.task()));
    }

    public void newTaskInEditor() {
        onOpenEditor.accept(new TaskEditorViewModel(ui, tasks, categoryList, date.get(), nextSortOrder()));
    }

    // ---------- Reordering ----------

    /**
     * Drops a dragged task onto a row: onto a header puts it first in that category; onto a task
     * puts it before or after that task, adopting its category.
     */
    public void drop(TaskId moved, int rowIndex, boolean after) {
        if (rows.isEmpty()) {
            return;
        }
        int index = Math.max(0, Math.min(rowIndex, rows.size() - 1));
        switch (rows.get(index)) {
            case TodayRow.Group group -> move(moved, group.categoryId(), 0);
            case TodayRow.Item target -> {
                if (target.item().task().id().equals(moved)) {
                    return;
                }
                List<TaskId> group = groupOrder(target.categoryId(), moved);
                int position = group.indexOf(target.item().task().id());
                move(moved, target.categoryId(), after ? position + 1 : position);
            }
        }
    }

    public void moveUp(TaskId id) {
        shift(id, -1);
    }

    public void moveDown(TaskId id) {
        shift(id, 1);
    }

    private void shift(TaskId id, int delta) {
        findItem(id).ifPresent(item -> {
            List<TaskId> group = groupOrder(item.categoryId(), null);
            int target = group.indexOf(id) + delta;
            if (target >= 0 && target < group.size()) {
                move(id, item.categoryId(), target);
            }
        });
    }

    private void move(TaskId moved, CategoryId category, int index) {
        Task task = findItem(moved).map(i -> i.item().task()).orElse(null);
        if (task == null) {
            return;
        }
        List<TaskId> order = groupOrder(category, moved);
        order.add(Math.max(0, Math.min(index, order.size())), moved);
        if (Objects.equals(task.categoryId(), category)) {
            perform(() -> tasks.reorder(order));
        } else {
            perform(() -> tasks.moveToCategory(moved, category, order));
        }
    }

    /** Task ids of one group in display order, without {@code excluded}; a task listed twice appears once. */
    private List<TaskId> groupOrder(CategoryId category, TaskId excluded) {
        LinkedHashSet<TaskId> ids = new LinkedHashSet<>();
        for (TodayRow row : rows) {
            if (row instanceof TodayRow.Item item && Objects.equals(item.categoryId(), category)
                    && !item.item().task().id().equals(excluded)) {
                ids.add(item.item().task().id());
            }
        }
        return new ArrayList<>(ids);
    }

    private java.util.Optional<TodayRow.Item> findItem(TaskId id) {
        return rows.stream()
                .filter(TodayRow.Item.class::isInstance)
                .map(TodayRow.Item.class::cast)
                .filter(i -> i.item().task().id().equals(id))
                .findFirst();
    }

    // ---------- Quick add ----------

    public void submitQuickAdd() {
        quick.submittable().ifPresent(parsed -> {
            int sortOrder = nextSortOrder();
            perform(() -> quickAdd.create(parsed, sortOrder)).thenAccept(created -> quick.clear());
        });
    }

    public void clearQuickAdd() {
        quick.clear();
    }

    // ---------- Loading ----------

    @Override
    protected void refresh() {
        LocalDate day = date.get();
        ZoneId zone = clock.getZone();
        load(() -> new DayData(
                tasks.agenda(day, day),
                timeTracking.trackedBetween(day.atStartOfDay(zone).toInstant(), day.plusDays(1).atStartOfDay(zone).toInstant()),
                categories.findAll(true),
                timeTracking.runningEntries().stream().map(e -> e.taskId())
                        .collect(java.util.stream.Collectors.toUnmodifiableSet()),
                Duration.ofMinutes(settings.get(app.service.settings.AppSettings.DAILY_LIMIT_MINUTES))), this::apply);
    }

    private void apply(DayData data) {
        categoryList = data.categories();
        rows.setAll(buildRows(data));

        Duration planned = data.items().stream().map(i -> i.occurrence().plannedDuration())
                .filter(Objects::nonNull).reduce(Duration.ZERO, Duration::plus);
        Duration tracked = data.tracked().values().stream().reduce(Duration.ZERO, Duration::plus);
        long done = data.items().stream().filter(AgendaItem::completed).count();
        summary.set(data.items().isEmpty() && tracked.isZero() ? ""
                : "Planned " + Formats.duration(planned) + "  ·  Tracked " + Formats.duration(tracked)
                + "  ·  " + done + " of " + data.items().size() + " done");
        progress.set(planned.isZero() ? 0 : Math.min(1, (double) tracked.toSeconds() / planned.toSeconds()));
        overloadWarning.set(planned.compareTo(data.dailyLimit()) > 0
                ? "Planned " + Formats.duration(planned) + " is " + Formats.duration(planned.minus(data.dailyLimit()))
                + " over your " + Formats.duration(data.dailyLimit()) + " daily limit."
                : "");
        quick.setCategories(data.categories());
    }

    /**
     * Groups by category (in category order, uncategorized last) and orders each group manually by
     * sort order. Without any categorized task the list is flat.
     */
    static List<TodayRow> buildRows(DayData data) {
        Map<CategoryId, Category> byId = data.categories().stream()
                .collect(Collectors.toMap(Category::id, c -> c, (a, b) -> a, LinkedHashMap::new));
        Comparator<AgendaItem> manual = Comparator
                .comparingInt((AgendaItem i) -> i.task().sortOrder())
                .thenComparingLong(i -> i.task().id().value())
                .thenComparing(i -> i.occurrence().originalDate());

        Map<CategoryId, List<AgendaItem>> groups = new LinkedHashMap<>();
        for (Category category : data.categories()) {
            groups.put(category.id(), new ArrayList<>());
        }
        List<AgendaItem> uncategorized = new ArrayList<>();
        for (AgendaItem item : data.items()) {
            CategoryId id = item.task().categoryId();
            if (id != null && groups.containsKey(id)) {
                groups.get(id).add(item);
            } else {
                uncategorized.add(item);
            }
        }

        boolean flat = groups.values().stream().allMatch(List::isEmpty);
        List<TodayRow> rows = new ArrayList<>();
        for (Map.Entry<CategoryId, List<AgendaItem>> group : groups.entrySet()) {
            if (!group.getValue().isEmpty()) {
                Category category = byId.get(group.getKey());
                addGroup(rows, category.id(), category.name(), category.color(), group.getValue(), data, manual, false);
            }
        }
        if (!uncategorized.isEmpty()) {
            addGroup(rows, null, NO_CATEGORY, null, uncategorized, data, manual, flat);
        }
        return rows;
    }

    private static void addGroup(List<TodayRow> rows, CategoryId id, String name, String color,
                                 List<AgendaItem> items, DayData data, Comparator<AgendaItem> order, boolean flat) {
        items.sort(order);
        if (!flat) {
            int done = (int) items.stream().filter(AgendaItem::completed).count();
            rows.add(new TodayRow.Group(id, name, color, items.size(), done));
        }
        for (AgendaItem item : items) {
            rows.add(new TodayRow.Item(item, data.tracked().getOrDefault(item.task().id(), Duration.ZERO), color,
                    data.running().contains(item.task().id())));
        }
    }

    private int nextSortOrder() {
        return rows.stream()
                .filter(TodayRow.Item.class::isInstance)
                .mapToInt(r -> ((TodayRow.Item) r).item().task().sortOrder())
                .max().orElse(-1) + 1;
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private void updateTitles() {
        LocalDate shown = date.get();
        LocalDate today = today();
        title.set(shown.equals(today) ? "Today"
                : shown.equals(today.plusDays(1)) ? "Tomorrow"
                : shown.equals(today.minusDays(1)) ? "Yesterday"
                : shown.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.getDefault(Locale.Category.FORMAT)));
        subtitle.set(Formats.longDate(shown) + (shown.getYear() == today.getYear() ? "" : ", " + shown.getYear()));
    }
}
