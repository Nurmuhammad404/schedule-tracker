package app.repository;

import app.domain.Task;
import app.domain.TaskDraft;
import app.domain.TaskId;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Persists tasks as aggregates: the task row, its recurrence rule, and its occurrence overrides. */
public interface TaskRepository {

    Task create(TaskDraft draft);

    /** Stores a task with its existing id and timestamps, e.g. to undo a delete or import data. */
    void insert(Task task);

    /** Replaces the whole aggregate. @return the stored task with a refreshed {@code updatedAt} */
    Task update(Task task);

    /** Deletes the task together with its rule, overrides, completions and time entries. */
    boolean delete(TaskId id);

    Optional<Task> findById(TaskId id);

    /** Ordered by sort order, then id. */
    List<Task> findAll(boolean includeArchived);

    /**
     * Non-archived tasks that may have occurrences in {@code [from, to]}: a superset that the
     * recurrence engine narrows down. Includes tasks with an occurrence moved into the range.
     */
    List<Task> findScheduledBetween(LocalDate from, LocalDate to);
}
