package app.repository;

import app.domain.TaskId;
import app.domain.TimeEntry;
import app.domain.TimeEntryDraft;
import app.domain.TimeEntryId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface TimeEntryRepository {

    /** @throws ConstraintViolationException if the draft is running and the task already has a running entry */
    TimeEntry create(TimeEntryDraft draft);

    /** Stores an entry with its existing id and timestamps, e.g. to undo a delete or import data. */
    void insert(TimeEntry entry);

    /** @return the stored entry with a refreshed {@code updatedAt} */
    TimeEntry update(TimeEntry entry);

    boolean delete(TimeEntryId id);

    Optional<TimeEntry> findById(TimeEntryId id);

    /** Entries without an end, oldest first. */
    List<TimeEntry> findRunning();

    /** Entries intersecting {@code [from, to)}, running ones included; ordered by start. */
    List<TimeEntry> findOverlapping(Instant from, Instant to);

    /** Ordered by start. */
    List<TimeEntry> findByTask(TaskId taskId);

    /** Every entry, ordered by start. */
    List<TimeEntry> findAll();
}
