package app.service;

import app.domain.Category;
import app.domain.CategoryDraft;
import app.domain.CategoryId;
import app.domain.Completion;
import app.domain.Task;
import app.domain.TaskDraft;
import app.domain.TaskId;
import app.domain.TimeEntry;
import app.domain.TimeEntryDraft;
import app.domain.TimeEntryId;
import app.domain.WeeklyGoal;
import app.repository.SettingsRepository;
import app.repository.WeeklyGoalRepository;
import app.repository.CategoryRepository;
import app.repository.CompletionRepository;
import app.repository.ConstraintViolationException;
import app.repository.ConstraintViolationException.Kind;
import app.repository.EntityNotFoundException;
import app.repository.TaskRepository;
import app.repository.TimeEntryRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * In-memory repositories sharing one store, mimicking the schema's constraints and cascades closely
 * enough for service tests: unique keys, foreign keys, one running entry per task, ON DELETE actions.
 */
public final class FakeDatabase {

    private record CompletionKey(TaskId taskId, LocalDate date) {
    }

    private final Clock clock;
    private long nextId = 1;
    public final Map<CategoryId, Category> categoryRows = new LinkedHashMap<>();
    public final Map<TaskId, Task> taskRows = new LinkedHashMap<>();
    public final Map<CompletionKey, Completion> completionRows = new LinkedHashMap<>();
    public final Map<TimeEntryId, TimeEntry> timeEntryRows = new LinkedHashMap<>();
    public final Map<CategoryId, WeeklyGoal> goalRows = new LinkedHashMap<>();

    public final FakeTransactionManager tx = new FakeTransactionManager();
    public final CategoryRepository categories = new Categories();
    public final TaskRepository tasks = new Tasks();
    public final CompletionRepository completions = new Completions();
    public final TimeEntryRepository timeEntries = new TimeEntries();
    public final WeeklyGoalRepository goals = new Goals();
    public final Map<String, String> settingRows = new LinkedHashMap<>();
    public final SettingsRepository settings = new SettingsRepository() {
        @Override
        public Optional<String> find(String key) {
            return Optional.ofNullable(settingRows.get(key));
        }

        @Override
        public void put(String key, String value) {
            settingRows.put(key, value);
        }

        @Override
        public Map<String, String> findAll() {
            return Map.copyOf(settingRows);
        }
    };

    public FakeDatabase(Clock clock) {
        this.clock = clock;
    }

    private long nextId() {
        return nextId++;
    }

    private static ConstraintViolationException violation(Kind kind, String message) {
        return new ConstraintViolationException(kind, message, null);
    }

    private void requireCategory(CategoryId id) {
        if (id != null && !categoryRows.containsKey(id)) {
            throw violation(Kind.FOREIGN_KEY, "category " + id);
        }
    }

    private void requireTask(TaskId id) {
        if (!taskRows.containsKey(id)) {
            throw violation(Kind.FOREIGN_KEY, "task " + id);
        }
    }

    private final class Categories implements CategoryRepository {
        @Override
        public Category create(CategoryDraft draft) {
            Category category = draft.toCategory(CategoryId.of(nextId()), clock.instant());
            insert(category);
            return category;
        }

        @Override
        public void insert(Category category) {
            boolean nameTaken = categoryRows.values().stream()
                    .anyMatch(c -> !c.id().equals(category.id()) && c.name().equalsIgnoreCase(category.name()));
            if (nameTaken || categoryRows.containsKey(category.id())) {
                throw violation(Kind.UNIQUE, "category " + category.name());
            }
            categoryRows.put(category.id(), category);
        }

        @Override
        public Category update(Category category) {
            if (!categoryRows.containsKey(category.id())) {
                throw new EntityNotFoundException("Category", category.id().value());
            }
            Category updated = category.withUpdatedAt(clock.instant());
            categoryRows.put(category.id(), updated);
            return updated;
        }

        @Override
        public boolean delete(CategoryId id) {
            if (categoryRows.remove(id) == null) {
                return false;
            }
            goalRows.remove(id);
            taskRows.replaceAll((taskId, t) -> id.equals(t.categoryId())
                    ? new Task(t.id(), null, t.title(), t.notes(), t.schedule(), t.plannedDuration(), t.sortOrder(),
                    t.archived(), t.createdAt(), t.updatedAt())
                    : t);
            return true;
        }

        @Override
        public Optional<Category> findById(CategoryId id) {
            return Optional.ofNullable(categoryRows.get(id));
        }

        @Override
        public List<Category> findAll(boolean includeArchived) {
            return categoryRows.values().stream()
                    .filter(c -> includeArchived || !c.archived())
                    .sorted(Comparator.comparingInt(Category::sortOrder).thenComparing(Category::name, String.CASE_INSENSITIVE_ORDER))
                    .toList();
        }
    }

    private final class Tasks implements TaskRepository {
        @Override
        public Task create(TaskDraft draft) {
            Task task = draft.toTask(TaskId.of(nextId()), clock.instant());
            insert(task);
            return task;
        }

        @Override
        public void insert(Task task) {
            if (taskRows.containsKey(task.id())) {
                throw violation(Kind.UNIQUE, "task " + task.id());
            }
            requireCategory(task.categoryId());
            taskRows.put(task.id(), task);
        }

        @Override
        public Task update(Task task) {
            if (!taskRows.containsKey(task.id())) {
                throw new EntityNotFoundException("Task", task.id().value());
            }
            requireCategory(task.categoryId());
            Task updated = task.withUpdatedAt(clock.instant());
            taskRows.put(task.id(), updated);
            return updated;
        }

        @Override
        public boolean delete(TaskId id) {
            if (taskRows.remove(id) == null) {
                return false;
            }
            completionRows.keySet().removeIf(k -> k.taskId().equals(id));
            timeEntryRows.values().removeIf(e -> e.taskId().equals(id));
            return true;
        }

        @Override
        public Optional<Task> findById(TaskId id) {
            return Optional.ofNullable(taskRows.get(id));
        }

        @Override
        public List<Task> findAll(boolean includeArchived) {
            return taskRows.values().stream()
                    .filter(t -> includeArchived || !t.archived())
                    .sorted(Comparator.comparingInt(Task::sortOrder).thenComparingLong(t -> t.id().value()))
                    .toList();
        }

        /** The contract allows a superset; the engine filters. */
        @Override
        public List<Task> findScheduledBetween(LocalDate from, LocalDate to) {
            return findAll(false);
        }
    }

    private final class Completions implements CompletionRepository {
        @Override
        public void insert(Completion completion) {
            requireTask(completion.taskId());
            CompletionKey key = new CompletionKey(completion.taskId(), completion.occurrenceDate());
            if (completionRows.putIfAbsent(key, completion) != null) {
                throw violation(Kind.UNIQUE, "completion " + key);
            }
        }

        @Override
        public boolean delete(TaskId taskId, LocalDate occurrenceDate) {
            return completionRows.remove(new CompletionKey(taskId, occurrenceDate)) != null;
        }

        @Override
        public Optional<Completion> find(TaskId taskId, LocalDate occurrenceDate) {
            return Optional.ofNullable(completionRows.get(new CompletionKey(taskId, occurrenceDate)));
        }

        @Override
        public List<Completion> findBetween(LocalDate from, LocalDate to) {
            return completionRows.values().stream()
                    .filter(c -> !c.occurrenceDate().isBefore(from) && !c.occurrenceDate().isAfter(to))
                    .sorted(Comparator.comparing(Completion::occurrenceDate).thenComparingLong(c -> c.taskId().value()))
                    .toList();
        }

        @Override
        public List<Completion> findAll() {
            return completionRows.values().stream()
                    .sorted(Comparator.comparingLong((Completion c) -> c.taskId().value()).thenComparing(Completion::occurrenceDate))
                    .toList();
        }

        @Override
        public List<Completion> findByTask(TaskId taskId) {
            return completionRows.values().stream()
                    .filter(c -> c.taskId().equals(taskId))
                    .sorted(Comparator.comparing(Completion::occurrenceDate))
                    .toList();
        }
    }

    private final class TimeEntries implements TimeEntryRepository {
        @Override
        public TimeEntry create(TimeEntryDraft draft) {
            TimeEntry entry = draft.toTimeEntry(TimeEntryId.of(nextId()), clock.instant());
            insert(entry);
            return entry;
        }

        @Override
        public void insert(TimeEntry entry) {
            requireTask(entry.taskId());
            if (timeEntryRows.containsKey(entry.id()) || entry.isRunning() && runningFor(entry.taskId(), entry.id())) {
                throw violation(Kind.UNIQUE, "time entry " + entry.id());
            }
            timeEntryRows.put(entry.id(), entry);
        }

        @Override
        public TimeEntry update(TimeEntry entry) {
            if (!timeEntryRows.containsKey(entry.id())) {
                throw new EntityNotFoundException("TimeEntry", entry.id().value());
            }
            if (entry.isRunning() && runningFor(entry.taskId(), entry.id())) {
                throw violation(Kind.UNIQUE, "running entry for " + entry.taskId());
            }
            TimeEntry updated = entry.withUpdatedAt(clock.instant());
            timeEntryRows.put(entry.id(), updated);
            return updated;
        }

        private boolean runningFor(TaskId taskId, TimeEntryId except) {
            return timeEntryRows.values().stream()
                    .anyMatch(e -> e.isRunning() && e.taskId().equals(taskId) && !e.id().equals(except));
        }

        @Override
        public boolean delete(TimeEntryId id) {
            return timeEntryRows.remove(id) != null;
        }

        @Override
        public Optional<TimeEntry> findById(TimeEntryId id) {
            return Optional.ofNullable(timeEntryRows.get(id));
        }

        @Override
        public List<TimeEntry> findRunning() {
            return sorted(timeEntryRows.values().stream().filter(TimeEntry::isRunning).toList());
        }

        @Override
        public List<TimeEntry> findOverlapping(Instant from, Instant to) {
            return sorted(timeEntryRows.values().stream()
                    .filter(e -> e.startedAt().isBefore(to) && (e.isRunning() || e.endedAt().isAfter(from)))
                    .toList());
        }

        @Override
        public List<TimeEntry> findAll() {
            return sorted(List.copyOf(timeEntryRows.values()));
        }

        @Override
        public List<TimeEntry> findByTask(TaskId taskId) {
            return sorted(timeEntryRows.values().stream().filter(e -> e.taskId().equals(taskId)).toList());
        }

        private List<TimeEntry> sorted(List<TimeEntry> entries) {
            return entries.stream()
                    .sorted(Comparator.comparing(TimeEntry::startedAt).thenComparingLong(e -> e.id().value()))
                    .toList();
        }
    }

    private final class Goals implements WeeklyGoalRepository {
        @Override
        public Optional<WeeklyGoal> find(CategoryId categoryId) {
            return Optional.ofNullable(goalRows.get(categoryId));
        }

        @Override
        public List<WeeklyGoal> findAll() {
            return List.copyOf(goalRows.values());
        }

        @Override
        public void put(WeeklyGoal goal) {
            requireCategory(goal.categoryId());
            goalRows.put(goal.categoryId(), goal);
        }

        @Override
        public boolean delete(CategoryId categoryId) {
            return goalRows.remove(categoryId) != null;
        }
    }
}
