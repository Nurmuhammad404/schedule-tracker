package app.ui.screens.week;

import app.domain.Category;
import app.domain.CategoryId;
import app.domain.Task;
import app.domain.TaskId;
import app.domain.TimeEntry;
import app.service.AgendaItem;
import app.service.CategoryService;
import app.service.CompletionService;
import app.service.DataChanged;
import app.service.TaskService;
import app.service.TimeTrackingService;
import app.ui.Formats;
import app.ui.UiSupport;
import app.ui.ViewModel;
import app.ui.editor.TaskEditorViewModel;
import app.ui.shell.NavigateRequested;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * A week as a time-blocking calendar: timed occurrences become blocks at their planned time and
 * length, untimed ones sit in an all-day strip, and tracked time is overlaid per day. Positions are
 * minutes from local midnight in the clock's zone.
 */
public final class WeekViewModel extends ViewModel {

    public static final int MINUTES_PER_DAY = 24 * 60;
    /** Length shown for timed occurrences without a planned duration. */
    public static final Duration ESTIMATE = Duration.ofMinutes(30);
    public static final int MIN_DURATION_MINUTES = 15;

    /**
     * @param estimated the task has no planned duration; {@link #ESTIMATE} is shown instead
     * @param tracked   time tracked on this task during this day
     */
    public record PlannedBlock(AgendaItem item, int startMinute, int endMinute, boolean estimated,
                               Duration tracked, String color) {
    }

    /** One day's part of a time entry. */
    public record TrackedBlock(TimeEntry entry, String title, int startMinute, int endMinute, String color,
                               boolean running) {
    }

    /** An occurrence without a start time, shown in the all-day strip. */
    public record UntimedItem(AgendaItem item, String color) {
    }

    /** @param overloaded planned time exceeds the daily limit from Settings */
    public record Day(LocalDate date, boolean today, List<PlannedBlock> planned, List<UntimedItem> untimed,
                      List<TrackedBlock> tracked, Duration plannedTotal, Duration trackedTotal,
                      int scheduled, int completed, boolean overloaded) {
    }

    record WeekData(List<AgendaItem> items, List<TimeEntry> entries, Map<TaskId, Task> tasks,
                    List<Category> categories, Duration dailyLimit) {
    }

    private final TaskService tasks;
    private final CompletionService completions;
    private final TimeTrackingService timeTracking;
    private final CategoryService categories;
    private final app.service.settings.SettingsService settings;
    private final Clock clock;
    private Duration dailyLimit = Duration.ofHours(8);
    private final ReadOnlyObjectWrapper<LocalDate> weekStart;
    private final ReadOnlyStringWrapper rangeText = new ReadOnlyStringWrapper(this, "rangeText");
    private final ReadOnlyStringWrapper summary = new ReadOnlyStringWrapper(this, "summary", "");
    private final ObservableList<Day> days = FXCollections.observableArrayList();
    private List<Category> categoryList = List.of();
    private Consumer<TaskEditorViewModel> onOpenEditor = editor -> { };

    public WeekViewModel(UiSupport ui, TaskService tasks, CompletionService completions,
                         TimeTrackingService timeTracking, CategoryService categories,
                         app.service.settings.SettingsService settings, Clock clock) {
        super(ui);
        this.tasks = tasks;
        this.completions = completions;
        this.timeTracking = timeTracking;
        this.categories = categories;
        this.settings = settings;
        this.clock = clock;
        this.weekStart = new ReadOnlyObjectWrapper<>(this, "weekStart", mondayOf(today()));
        rangeText.bind(Bindings.createStringBinding(
                () -> Formats.dateRange(weekStart.get(), weekStart.get().plusDays(6)), weekStart));
        weekStart.addListener((obs, old, now) -> invalidate());
        refreshOn(DataChanged.class, app.service.settings.SettingChanged.class);
        on(NavigateRequested.class, request -> {
            if (isActive()) {
                switch (request.direction()) {
                    case PREVIOUS -> previousWeek();
                    case NEXT -> nextWeek();
                    case TODAY -> thisWeek();
                }
            }
        });
    }

    public ReadOnlyObjectProperty<LocalDate> weekStartProperty() {
        return weekStart.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty rangeTextProperty() {
        return rangeText.getReadOnlyProperty();
    }

    /** "Planned 18h · Tracked 6h 40m · 12 of 30 done". */
    public ReadOnlyStringProperty summaryProperty() {
        return summary.getReadOnlyProperty();
    }

    public ObservableList<Day> days() {
        return days;
    }

    public LocalDate today() {
        return LocalDate.now(clock);
    }

    /** Minutes since local midnight, for the "now" line. */
    public int nowMinute() {
        LocalTime now = LocalTime.now(clock);
        return now.getHour() * 60 + now.getMinute();
    }

    public Duration dailyLimit() {
        return dailyLimit;
    }

    public void setOnOpenEditor(Consumer<TaskEditorViewModel> handler) {
        onOpenEditor = handler == null ? editor -> { } : handler;
    }

    public void previousWeek() {
        weekStart.set(weekStart.get().minusWeeks(1));
    }

    public void nextWeek() {
        weekStart.set(weekStart.get().plusWeeks(1));
    }

    public void thisWeek() {
        weekStart.set(mondayOf(today()));
    }

    /** Drop of a block or untimed item at a day and start minute (already snapped by the view). */
    public void reschedule(AgendaItem item, LocalDate date, int startMinute) {
        int minute = Math.max(0, Math.min(startMinute, MINUTES_PER_DAY - MIN_DURATION_MINUTES));
        LocalTime time = LocalTime.of(minute / 60, minute % 60);
        perform(() -> tasks.reschedule(item.task().id(), item.occurrence().originalDate(), date, time));
    }

    /** Resize of a block: sets the task's planned duration, clamped to [15 min, 24 h]. */
    public void resize(AgendaItem item, int minutes) {
        int clamped = Math.max(MIN_DURATION_MINUTES, Math.min(minutes, MINUTES_PER_DAY));
        perform(() -> tasks.setPlannedDuration(item.task().id(), Duration.ofMinutes(clamped)));
    }

    public void toggle(AgendaItem item) {
        perform(() -> completions.toggle(item.task().id(), item.occurrence().originalDate()));
    }

    public void toggleTimer(AgendaItem item) {
        perform(() -> timeTracking.toggle(item.task().id()));
    }

    public void edit(AgendaItem item) {
        onOpenEditor.accept(new TaskEditorViewModel(ui, tasks, categoryList, item.task()));
    }

    /** Double-click on an empty slot: a new task at that time. */
    public void newTaskAt(LocalDate date, int startMinute) {
        TaskEditorViewModel editor = new TaskEditorViewModel(ui, tasks, categoryList, date, 0);
        editor.timedProperty().set(true);
        editor.timeTextProperty().set(Formats.time(LocalTime.of(startMinute / 60, startMinute % 60)));
        onOpenEditor.accept(editor);
    }

    @Override
    protected void refresh() {
        LocalDate start = weekStart.get();
        ZoneId zone = clock.getZone();
        Instant from = start.atStartOfDay(zone).toInstant();
        Instant to = start.plusDays(7).atStartOfDay(zone).toInstant();
        load(() -> new WeekData(
                tasks.agenda(start, start.plusDays(6)),
                timeTracking.entriesBetween(from, to),
                tasks.findAll(true).stream().collect(Collectors.toMap(Task::id, t -> t)),
                categories.findAll(true),
                Duration.ofMinutes(settings.get(app.service.settings.AppSettings.DAILY_LIMIT_MINUTES))), data -> {
            categoryList = data.categories();
            dailyLimit = data.dailyLimit();
            List<Day> built = buildDays(start, data, zone, clock.instant(), today());
            days.setAll(built);
            Duration planned = built.stream().map(Day::plannedTotal).reduce(Duration.ZERO, Duration::plus);
            Duration tracked = built.stream().map(Day::trackedTotal).reduce(Duration.ZERO, Duration::plus);
            int scheduled = built.stream().mapToInt(Day::scheduled).sum();
            int completed = built.stream().mapToInt(Day::completed).sum();
            summary.set("Planned " + Formats.duration(planned) + "  ·  Tracked " + Formats.duration(tracked)
                    + "  ·  " + completed + " of " + scheduled + " done");
        });
    }

    static List<Day> buildDays(LocalDate weekStart, WeekData data, ZoneId zone, Instant now, LocalDate today) {
        Map<CategoryId, String> colors = data.categories().stream()
                .collect(Collectors.toMap(Category::id, Category::color));
        Map<LocalDate, List<AgendaItem>> byDate = data.items().stream()
                .collect(Collectors.groupingBy(i -> i.occurrence().date()));

        List<Day> days = new ArrayList<>(7);
        for (int d = 0; d < 7; d++) {
            LocalDate date = weekStart.plusDays(d);
            Instant dayStart = date.atStartOfDay(zone).toInstant();
            Instant dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant();

            List<TrackedBlock> tracked = new ArrayList<>();
            Map<TaskId, Duration> trackedByTask = new HashMap<>();
            Duration trackedTotal = Duration.ZERO;
            for (TimeEntry entry : data.entries()) {
                Instant end = entry.endedAt() != null ? entry.endedAt() : now;
                Instant from = entry.startedAt().isAfter(dayStart) ? entry.startedAt() : dayStart;
                Instant to = end.isBefore(dayEnd) ? end : dayEnd;
                if (!to.isAfter(from)) {
                    continue;
                }
                Duration length = Duration.between(from, to);
                trackedTotal = trackedTotal.plus(length);
                trackedByTask.merge(entry.taskId(), length, Duration::plus);
                Task task = data.tasks().get(entry.taskId());
                int startMinute = from.equals(dayStart) ? 0 : minuteOfDay(from, zone);
                int endMinute = to.equals(dayEnd) ? MINUTES_PER_DAY : Math.max(startMinute, minuteOfDay(to, zone));
                tracked.add(new TrackedBlock(entry, task == null ? "" : task.title(), startMinute, endMinute,
                        task == null ? null : colors.get(task.categoryId()), entry.isRunning()));
            }

            List<PlannedBlock> planned = new ArrayList<>();
            List<UntimedItem> untimed = new ArrayList<>();
            Duration plannedTotal = Duration.ZERO;
            int completed = 0;
            List<AgendaItem> items = byDate.getOrDefault(date, List.of());
            for (AgendaItem item : items) {
                Duration duration = item.occurrence().plannedDuration();
                if (duration != null) {
                    plannedTotal = plannedTotal.plus(duration);
                }
                if (item.completed()) {
                    completed++;
                }
                if (item.occurrence().isAllDay()) {
                    untimed.add(new UntimedItem(item, colors.get(item.task().categoryId())));
                    continue;
                }
                LocalTime time = item.occurrence().startTime();
                int start = time.getHour() * 60 + time.getMinute();
                int length = (int) (duration != null ? duration : ESTIMATE).toMinutes();
                planned.add(new PlannedBlock(item, start, Math.min(MINUTES_PER_DAY, start + length), duration == null,
                        trackedByTask.getOrDefault(item.task().id(), Duration.ZERO),
                        colors.get(item.task().categoryId())));
            }
            days.add(new Day(date, date.equals(today), planned, untimed, tracked, plannedTotal, trackedTotal,
                    items.size(), completed, plannedTotal.compareTo(data.dailyLimit()) > 0));
        }
        return days;
    }

    private static int minuteOfDay(Instant instant, ZoneId zone) {
        LocalTime time = instant.atZone(zone).toLocalTime();
        return time.getHour() * 60 + time.getMinute();
    }

    private static LocalDate mondayOf(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }
}
