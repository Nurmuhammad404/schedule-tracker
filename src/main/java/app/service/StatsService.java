package app.service;

import app.domain.Category;
import app.domain.CategoryId;
import app.domain.RecurrenceEngine;
import app.domain.Task;
import app.domain.TaskId;
import app.domain.TimeEntry;
import app.domain.WeeklyGoal;
import app.repository.CategoryRepository;
import app.repository.CompletionRepository;
import app.repository.TaskRepository;
import app.repository.TimeEntryRepository;
import app.repository.TransactionManager;
import app.repository.WeeklyGoalRepository;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Read-only analytics. Day and week boundaries come from the clock's zone, so DST days last 23 or
 * 25 hours; weeks are ISO weeks starting Monday. Tracked time is always clipped to the range asked
 * for, with running timers counted up to now.
 */
public final class StatsService {

    static final String NO_CATEGORY = "No Category";
    static final String NO_CATEGORY_COLOR = "#8E8E93";
    /** How far back the day streak looks. */
    static final int DAY_STREAK_HORIZON_DAYS = 730;

    private final TransactionManager tx;
    private final TaskRepository tasks;
    private final CompletionRepository completions;
    private final TimeEntryRepository timeEntries;
    private final CategoryRepository categories;
    private final WeeklyGoalRepository goals;
    private final RecurrenceEngine engine;
    private final AgendaQuery agenda;
    private final Clock clock;

    public StatsService(TransactionManager tx, TaskRepository tasks, CompletionRepository completions,
                        TimeEntryRepository timeEntries, CategoryRepository categories, WeeklyGoalRepository goals,
                        RecurrenceEngine engine, Clock clock) {
        this.tx = Objects.requireNonNull(tx, "tx");
        this.tasks = Objects.requireNonNull(tasks, "tasks");
        this.completions = Objects.requireNonNull(completions, "completions");
        this.timeEntries = Objects.requireNonNull(timeEntries, "timeEntries");
        this.categories = Objects.requireNonNull(categories, "categories");
        this.goals = Objects.requireNonNull(goals, "goals");
        this.engine = Objects.requireNonNull(engine, "engine");
        this.agenda = new AgendaQuery(tasks, completions, engine);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    // ---------- Days ----------

    public DaySummary day(LocalDate date) {
        return daily(date, date).getFirst();
    }

    /** One summary per day in {@code [from, to]}, in order, including empty days. */
    public List<DaySummary> daily(LocalDate from, LocalDate to) {
        requireRange(from, to);
        ZoneId zone = clock.getZone();
        Instant now = clock.instant();
        return tx.readOnly(() -> {
            Map<LocalDate, List<AgendaItem>> byDate = agenda.load(from, to).stream()
                    .collect(Collectors.groupingBy(i -> i.occurrence().date()));
            List<TimeEntry> entries = timeEntries.findOverlapping(startOf(from), startOf(to.plusDays(1)));

            List<DaySummary> result = new ArrayList<>();
            for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
                List<AgendaItem> items = byDate.getOrDefault(date, List.of());
                Instant dayStart = date.atStartOfDay(zone).toInstant();
                Instant dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant();
                Duration planned = Duration.ZERO;
                int completed = 0;
                for (AgendaItem item : items) {
                    if (item.occurrence().plannedDuration() != null) {
                        planned = planned.plus(item.occurrence().plannedDuration());
                    }
                    if (item.completed()) {
                        completed++;
                    }
                }
                Duration actual = Duration.ZERO;
                for (TimeEntry entry : entries) {
                    actual = actual.plus(TimeMath.overlap(entry, dayStart, dayEnd, now));
                }
                result.add(new DaySummary(date, planned, actual, items.size(), completed));
            }
            return result;
        });
    }

    /** Days in {@code [from, to]} whose planned time exceeds {@code limit}. */
    public List<Overload> overloads(LocalDate from, LocalDate to, Duration limit) {
        return daily(from, to).stream()
                .filter(day -> day.planned().compareTo(limit) > 0)
                .map(day -> new Overload(day.date(), day.planned(), limit))
                .toList();
    }

    public List<HeatmapDay> heatmap(LocalDate from, LocalDate to) {
        return daily(from, to).stream()
                .map(d -> new HeatmapDay(d.date(), d.scheduled(), d.completed(), HeatmapDay.level(d.scheduled(), d.completed())))
                .toList();
    }

    /** Planned and tracked time per day or per ISO week; weekly buckets are clipped to the range. */
    public List<TrendPoint> trend(LocalDate from, LocalDate to, TrendPoint.Granularity granularity) {
        List<DaySummary> days = daily(from, to);
        Map<LocalDate, List<DaySummary>> buckets = new LinkedHashMap<>();
        for (DaySummary day : days) {
            LocalDate key = granularity == TrendPoint.Granularity.DAY ? day.date()
                    : day.date().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            buckets.computeIfAbsent(key, k -> new ArrayList<>()).add(day);
        }
        return buckets.values().stream().map(bucket -> new TrendPoint(
                bucket.getFirst().date(), bucket.getLast().date(),
                bucket.stream().map(DaySummary::planned).reduce(Duration.ZERO, Duration::plus),
                bucket.stream().map(DaySummary::actual).reduce(Duration.ZERO, Duration::plus))).toList();
    }

    // ---------- Categories and goals ----------

    /** Tracked time per category in {@code [from, to]}, largest first; categories without time are omitted. */
    public List<CategoryHours> hoursByCategory(LocalDate from, LocalDate to) {
        requireRange(from, to);
        return tx.readOnly(() -> {
            Map<CategoryId, Duration> totals = trackedByCategory(startOf(from), startOf(to.plusDays(1)));
            Map<CategoryId, Category> byId = categories.findAll(true).stream()
                    .collect(Collectors.toMap(Category::id, Function.identity()));
            List<CategoryHours> result = new ArrayList<>();
            totals.forEach((id, tracked) -> {
                Category category = id == null ? null : byId.get(id);
                result.add(category == null
                        ? new CategoryHours(null, NO_CATEGORY, NO_CATEGORY_COLOR, tracked)
                        : new CategoryHours(id, category.name(), category.color(), tracked));
            });
            result.sort(Comparator.comparing(CategoryHours::tracked).reversed().thenComparing(CategoryHours::name));
            return result;
        });
    }

    /** Progress of every non-archived category's goal for the ISO week containing {@code dayInWeek}. */
    public List<GoalProgress> goals(LocalDate dayInWeek) {
        LocalDate monday = dayInWeek.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        Instant weekStart = startOf(monday);
        Instant weekEnd = startOf(monday.plusWeeks(1));
        Instant now = clock.instant();
        return tx.readOnly(() -> {
            Map<CategoryId, Duration> tracked = trackedByCategory(weekStart, weekEnd);
            Map<CategoryId, WeeklyGoal> goalsById = goals.findAll().stream()
                    .collect(Collectors.toMap(WeeklyGoal::categoryId, Function.identity()));
            double elapsed = GoalStatus.elapsedFraction(weekStart, weekEnd, now);
            List<GoalProgress> result = new ArrayList<>();
            for (Category category : categories.findAll(false)) {
                WeeklyGoal goal = goalsById.get(category.id());
                if (goal == null) {
                    continue;
                }
                Duration done = tracked.getOrDefault(category.id(), Duration.ZERO);
                Duration expected = Duration.ofSeconds(Math.round(goal.target().toSeconds() * elapsed));
                result.add(new GoalProgress(category, goal.target(), done, expected,
                        GoalStatus.evaluate(goal.target(), done, weekStart, weekEnd, now)));
            }
            return result;
        });
    }

    // ---------- Streaks ----------

    public Streak streak(TaskId taskId, LocalDate today) {
        return tx.readOnly(() -> tasks.findById(taskId).map(task -> streak(task, today)).orElse(Streak.NONE));
    }

    /** Repeating, non-archived tasks with any streak, longest current streak first. */
    public List<TaskStreak> streaks(LocalDate today, int limit) {
        return tx.readOnly(() -> tasks.findAll(false).stream()
                .filter(Task::isRecurring)
                .filter(task -> !task.schedule().startDate().isAfter(today))
                .map(task -> new TaskStreak(task, streak(task, today)))
                .filter(s -> s.streak().longest() > 0)
                .sorted(Comparator.comparingInt((TaskStreak s) -> s.streak().current()).reversed()
                        .thenComparing(Comparator.comparingInt((TaskStreak s) -> s.streak().longest()).reversed())
                        .thenComparing(s -> s.task().title()))
                .limit(limit)
                .toList());
    }

    /** Consecutive fully completed days ending today; see {@link Streak#dayStreak}. */
    public int dayStreak(LocalDate today) {
        LocalDate earliest = tx.readOnly(() -> tasks.findAll(false).stream()
                .map(t -> t.schedule().startDate()).min(Comparator.naturalOrder()).orElse(today));
        LocalDate from = earliest.isAfter(today) ? today
                : earliest.isBefore(today.minusDays(DAY_STREAK_HORIZON_DAYS)) ? today.minusDays(DAY_STREAK_HORIZON_DAYS)
                : earliest;
        return Streak.dayStreak(daily(from, today), today);
    }

    private Streak streak(Task task, LocalDate today) {
        LocalDate start = task.schedule().startDate();
        if (start.isAfter(today)) {
            return Streak.NONE;
        }
        var done = completions.findByTask(task.id()).stream()
                .map(c -> c.occurrenceDate()).collect(Collectors.toSet());
        List<AgendaItem> items = engine.occurrences(task, start, today).stream()
                .map(o -> new AgendaItem(task, o, done.contains(o.originalDate())))
                .toList();
        return Streak.of(items, today);
    }

    // ---------- Helpers ----------

    private Map<CategoryId, Duration> trackedByCategory(Instant from, Instant to) {
        Instant now = clock.instant();
        Map<TaskId, CategoryId> categoryOf = new HashMap<>();
        tasks.findAll(true).forEach(task -> categoryOf.put(task.id(), task.categoryId()));
        Map<CategoryId, Duration> totals = new HashMap<>();
        for (TimeEntry entry : timeEntries.findOverlapping(from, to)) {
            Duration clipped = TimeMath.overlap(entry, from, to, now);
            if (!clipped.isZero()) {
                totals.merge(categoryOf.get(entry.taskId()), clipped, Duration::plus);
            }
        }
        return totals;
    }

    private Instant startOf(LocalDate date) {
        return date.atStartOfDay(clock.getZone()).toInstant();
    }

    private static void requireRange(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from " + from + " is after to " + to);
        }
    }
}
