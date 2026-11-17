package app.service;

import app.domain.CategoryId;
import app.domain.Completion;
import app.domain.OccurrenceOverride;
import app.domain.Recurrence;
import app.domain.RecurrenceEngine;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.domain.TaskId;
import app.domain.TimeEntry;
import app.repository.CompletionRepository;
import app.repository.EntityNotFoundException;
import app.repository.TaskRepository;
import app.repository.TimeEntryRepository;
import app.repository.TransactionManager;
import app.service.undo.Command;
import app.service.undo.UndoManager;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Task lifecycle and scheduling. Every mutation goes through the undo history. */
public final class TaskService {

    private final TransactionManager tx;
    private final TaskRepository tasks;
    private final CompletionRepository completions;
    private final TimeEntryRepository timeEntries;
    private final RecurrenceEngine engine;
    private final EventBus bus;
    private final UndoManager undo;
    private final AgendaQuery agenda;

    public TaskService(TransactionManager tx, TaskRepository tasks, CompletionRepository completions,
                       TimeEntryRepository timeEntries, RecurrenceEngine engine, EventBus bus, UndoManager undo) {
        this.tx = Objects.requireNonNull(tx, "tx");
        this.tasks = Objects.requireNonNull(tasks, "tasks");
        this.completions = Objects.requireNonNull(completions, "completions");
        this.timeEntries = Objects.requireNonNull(timeEntries, "timeEntries");
        this.engine = Objects.requireNonNull(engine, "engine");
        this.bus = Objects.requireNonNull(bus, "bus");
        this.undo = Objects.requireNonNull(undo, "undo");
        this.agenda = new AgendaQuery(tasks, completions, engine);
    }

    public Task create(TaskDraft draft) {
        Objects.requireNonNull(draft, "draft");
        return undo.execute(new CreateTask(draft));
    }

    public Task update(Task changed) {
        return undo.execute(new EditTask("Edit Task", require(changed.id()), changed));
    }

    public void delete(TaskId id) {
        undo.execute(new DeleteTask(require(id).title(), id));
    }

    public Task setArchived(TaskId id, boolean archived) {
        Task task = require(id);
        return undo.execute(new EditTask(archived ? "Archive Task" : "Unarchive Task", task, task.withArchived(archived)));
    }

    /** Gives the tasks consecutive sort orders in this sequence, as one undo step. Duplicates are ignored. */
    public void reorder(List<TaskId> ordered) {
        arrange("Reorder Tasks", ordered, null, null);
    }

    /**
     * Moves a task into a category (null for none) and orders that category's tasks as given, which
     * must include {@code moved}. One undo step.
     */
    public void moveToCategory(TaskId moved, CategoryId category, List<TaskId> orderedTarget) {
        if (!orderedTarget.contains(moved)) {
            throw new IllegalArgumentException("The target order must include the moved task");
        }
        arrange("Move to Category", orderedTarget, moved, category);
    }

    private void arrange(String label, List<TaskId> ordered, TaskId moved, CategoryId category) {
        List<Task> before = new ArrayList<>();
        List<Task> after = new ArrayList<>();
        int position = 0;
        for (TaskId id : new LinkedHashSet<>(ordered)) {
            Task task = require(id);
            Task changed = task.withSortOrder(position++);
            if (id.equals(moved)) {
                changed = changed.withCategory(category);
            }
            if (!changed.equals(task)) {
                before.add(task);
                after.add(changed);
            }
        }
        if (!after.isEmpty()) {
            undo.execute(new EditTasks(label, before, after));
        }
    }

    public Task skipOccurrence(TaskId id, LocalDate originalDate) {
        Task task = requireOccurrence(id, originalDate);
        Task changed = task.withSchedule(task.schedule().withOverride(OccurrenceOverride.skip(originalDate)));
        return undo.execute(new EditTask("Skip Occurrence", task, changed));
    }

    /** @param newStartTime null keeps the series' start time */
    public Task moveOccurrence(TaskId id, LocalDate originalDate, LocalDate newDate, LocalTime newStartTime) {
        Task task = requireOccurrence(id, originalDate);
        Task changed = task.withSchedule(task.schedule().withOverride(
                OccurrenceOverride.move(originalDate, newDate, newStartTime)));
        return undo.execute(new EditTask("Move Occurrence", task, changed));
    }

    /**
     * Places one occurrence at a date and time (null for untimed), as the calendar does on drop. A
     * one-off task moves outright; a repeating task gets an override for that occurrence only, which
     * is removed again when the occurrence is put back where the rule has it.
     */
    public Task reschedule(TaskId id, LocalDate originalDate, LocalDate newDate, LocalTime newTime) {
        Task task = require(id);
        Schedule schedule = task.schedule();
        Schedule changed;
        if (!task.isRecurring()) {
            changed = new Schedule(newDate, newTime, Recurrence.NONE, Map.of());
        } else {
            requireOccurrence(id, originalDate);
            boolean seriesTime = Objects.equals(newTime, schedule.startTime());
            changed = newDate.equals(originalDate) && seriesTime
                    ? schedule.withoutOverride(originalDate)
                    : schedule.withOverride(OccurrenceOverride.move(originalDate, newDate, seriesTime ? null : newTime));
        }
        if (changed.equals(schedule)) {
            return task;
        }
        return undo.execute(new EditTask("Reschedule", task, task.withSchedule(changed)));
    }

    /** Sets the planned time per occurrence (null for none); applies to every occurrence of a series. */
    public Task setPlannedDuration(TaskId id, java.time.Duration planned) {
        Task task = require(id);
        if (Objects.equals(task.plannedDuration(), planned)) {
            return task;
        }
        Task changed = new Task(task.id(), task.categoryId(), task.title(), task.notes(), task.schedule(), planned,
                task.sortOrder(), task.archived(), task.createdAt(), task.updatedAt());
        return undo.execute(new EditTask("Change Duration", task, changed));
    }

    public Task resetOccurrence(TaskId id, LocalDate originalDate) {
        Task task = require(id);
        if (!task.schedule().overrides().containsKey(originalDate)) {
            return task;
        }
        Task changed = task.withSchedule(task.schedule().withoutOverride(originalDate));
        return undo.execute(new EditTask("Reset Occurrence", task, changed));
    }

    public Optional<Task> find(TaskId id) {
        return tasks.findById(id);
    }

    public List<Task> findAll(boolean includeArchived) {
        return tasks.findAll(includeArchived);
    }

    /** Occurrences falling within {@code [from, to]} with completion state, ordered for display. */
    public List<AgendaItem> agenda(LocalDate from, LocalDate to) {
        return tx.readOnly(() -> agenda.load(from, to));
    }

    private Task require(TaskId id) {
        return tasks.findById(id).orElseThrow(() -> new EntityNotFoundException("Task", id.value()));
    }

    private Task requireOccurrence(TaskId id, LocalDate originalDate) {
        Task task = require(id);
        if (!engine.generates(task.schedule(), originalDate)) {
            throw new IllegalArgumentException(task.title() + " has no occurrence on " + originalDate);
        }
        return task;
    }

    /** Everything a task delete removes, so it can be put back exactly. */
    private record TaskSnapshot(Task task, List<Completion> completions, List<TimeEntry> timeEntries) {
    }

    private TaskSnapshot snapshotAndDelete(TaskId id) {
        TaskSnapshot snapshot = new TaskSnapshot(
                require(id), completions.findByTask(id), timeEntries.findByTask(id));
        tasks.delete(id);
        return snapshot;
    }

    private void restore(TaskSnapshot snapshot) {
        tasks.insert(snapshot.task());
        snapshot.completions().forEach(completions::insert);
        snapshot.timeEntries().forEach(timeEntries::insert);
    }

    private <T> T mutate(Supplier<T> work, DataChanged... events) {
        return tx.inTransaction(() -> {
            T result = work.get();
            tx.afterCommit(() -> {
                for (DataChanged event : events) {
                    bus.publish(event);
                }
            });
            return result;
        });
    }

    private final class CreateTask implements Command<Task> {
        private final TaskDraft draft;
        private Task created;
        private TaskSnapshot removed;

        CreateTask(TaskDraft draft) {
            this.draft = draft;
        }

        @Override
        public String label() {
            return "New Task";
        }

        @Override
        public Task execute() {
            return mutate(() -> {
                if (removed == null) {
                    created = tasks.create(draft);
                } else {
                    restore(removed);
                }
                return created;
            }, DataChanged.TASKS, DataChanged.COMPLETIONS, DataChanged.TIME_ENTRIES);
        }

        @Override
        public void undo() {
            // Snapshot rather than plain delete: completions or time logged since creation survive a redo.
            mutate(() -> removed = snapshotAndDelete(created.id()),
                    DataChanged.TASKS, DataChanged.COMPLETIONS, DataChanged.TIME_ENTRIES);
        }
    }

    private final class EditTask implements Command<Task> {
        private final String label;
        private final Task before;
        private final Task after;

        EditTask(String label, Task before, Task after) {
            this.label = label;
            this.before = before;
            this.after = after;
        }

        @Override
        public String label() {
            return label;
        }

        @Override
        public Task execute() {
            return mutate(() -> tasks.update(after), DataChanged.TASKS);
        }

        @Override
        public void undo() {
            mutate(() -> tasks.update(before), DataChanged.TASKS);
        }
    }

    private final class EditTasks implements Command<Void> {
        private final String label;
        private final List<Task> before;
        private final List<Task> after;

        EditTasks(String label, List<Task> before, List<Task> after) {
            this.label = label;
            this.before = List.copyOf(before);
            this.after = List.copyOf(after);
        }

        @Override
        public String label() {
            return label;
        }

        @Override
        public Void execute() {
            return mutate(() -> {
                after.forEach(tasks::update);
                return null;
            }, DataChanged.TASKS);
        }

        @Override
        public void undo() {
            mutate(() -> {
                before.forEach(tasks::update);
                return null;
            }, DataChanged.TASKS);
        }
    }

    private final class DeleteTask implements Command<Void> {
        private final String title;
        private final TaskId id;
        private TaskSnapshot removed;

        DeleteTask(String title, TaskId id) {
            this.title = title;
            this.id = id;
        }

        @Override
        public String label() {
            return "Delete “" + title + "”";
        }

        @Override
        public Void execute() {
            return mutate(() -> {
                removed = snapshotAndDelete(id);
                return null;
            }, DataChanged.TASKS, DataChanged.COMPLETIONS, DataChanged.TIME_ENTRIES);
        }

        @Override
        public void undo() {
            mutate(() -> {
                restore(removed);
                return null;
            }, DataChanged.TASKS, DataChanged.COMPLETIONS, DataChanged.TIME_ENTRIES);
        }
    }
}
