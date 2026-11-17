package app.service;

import app.domain.TaskId;
import app.domain.TimeEntry;
import app.domain.TimeEntryDraft;
import app.domain.TimeEntryId;
import app.repository.EntityNotFoundException;
import app.repository.TimeEntryRepository;
import app.repository.TransactionManager;
import app.service.undo.Command;
import app.service.undo.UndoManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Timers and time entries.
 * <ul>
 *   <li>One timer runs at a time: starting one stops any other. A running timer is an entry without
 *       an end, so it survives restarts.</li>
 *   <li>Entries never overlap: manual entries and edits that would overlap another entry (a running
 *       one counts up to now) are rejected, so tracked totals never double count.</li>
 *   <li>Adding, editing and deleting entries is undoable; starting and stopping timers is not.</li>
 * </ul>
 */
public final class TimeTrackingService {

    private final TransactionManager tx;
    private final TimeEntryRepository entries;
    private final EventBus bus;
    private final UndoManager undo;
    private final Clock clock;

    public TimeTrackingService(TransactionManager tx, TimeEntryRepository entries, EventBus bus, UndoManager undo,
                               Clock clock) {
        this.tx = Objects.requireNonNull(tx, "tx");
        this.entries = Objects.requireNonNull(entries, "entries");
        this.bus = Objects.requireNonNull(bus, "bus");
        this.undo = Objects.requireNonNull(undo, "undo");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    // ---------- Timers ----------

    /** Starts a timer for the task, stopping any other. Returns the existing entry if it is already running. */
    public TimeEntry start(TaskId taskId) {
        return mutate(() -> {
            Instant now = clock.instant();
            Optional<TimeEntry> alreadyRunning = Optional.empty();
            for (TimeEntry running : entries.findRunning()) {
                if (running.taskId().equals(taskId)) {
                    alreadyRunning = Optional.of(running);
                } else {
                    stopAt(running, now);
                }
            }
            return alreadyRunning.orElseGet(() -> entries.create(new TimeEntryDraft(taskId, now, null, "")));
        });
    }

    public Optional<TimeEntry> stop(TaskId taskId) {
        return mutate(() -> {
            Instant now = clock.instant();
            return entries.findRunning().stream()
                    .filter(e -> e.taskId().equals(taskId))
                    .findFirst()
                    .map(e -> stopAt(e, now));
        });
    }

    /** Stops the task's timer if it runs, otherwise starts it. @return true if a timer is now running */
    public boolean toggle(TaskId taskId) {
        return tx.inTransaction(() -> {
            if (stop(taskId).isPresent()) {
                return false;
            }
            start(taskId);
            return true;
        });
    }

    public List<TimeEntry> stopAll() {
        return mutate(() -> {
            Instant now = clock.instant();
            List<TimeEntry> stopped = new ArrayList<>();
            for (TimeEntry running : entries.findRunning()) {
                stopped.add(stopAt(running, now));
            }
            return stopped;
        });
    }

    public Optional<TimeEntry> running() {
        return entries.findRunning().stream().findFirst();
    }

    public List<TimeEntry> runningEntries() {
        return entries.findRunning();
    }

    // ---------- Entries ----------

    public TimeEntry addManual(TaskId taskId, Instant start, Instant end, String note) {
        Objects.requireNonNull(end, "end");
        if (!end.isAfter(start)) {
            throw new IllegalArgumentException("A time entry must end after it starts.");
        }
        // The undo manager must own the outermost transaction, so validation runs inside the command.
        return undo.execute(new AddEntry(new TimeEntryDraft(taskId, start, end, note)));
    }

    /** Edits an entry; a running entry may keep running (null end). */
    public TimeEntry update(TimeEntry changed) {
        if (changed.endedAt() != null && !changed.endedAt().isAfter(changed.startedAt())) {
            throw new IllegalArgumentException("A time entry must end after it starts.");
        }
        TimeEntry before = entries.findById(changed.id())
                .orElseThrow(() -> new EntityNotFoundException("TimeEntry", changed.id().value()));
        return undo.execute(new EditEntry(before, changed));
    }

    public void delete(TimeEntryId id) {
        TimeEntry entry = entries.findById(id).orElseThrow(() -> new EntityNotFoundException("TimeEntry", id.value()));
        undo.execute(new DeleteEntry(entry));
    }

    public List<TimeEntry> entriesForTask(TaskId taskId) {
        return entries.findByTask(taskId);
    }

    /** Entries intersecting {@code [from, to)}, running ones included. */
    public List<TimeEntry> entriesBetween(Instant from, Instant to) {
        return entries.findOverlapping(from, to);
    }

    /** Tracked time per task within {@code [from, to)}, clipped to the window; running timers count up to now. */
    public Map<TaskId, Duration> trackedBetween(Instant from, Instant to) {
        Instant now = clock.instant();
        Map<TaskId, Duration> totals = new LinkedHashMap<>();
        for (TimeEntry entry : entries.findOverlapping(from, to)) {
            totals.merge(entry.taskId(), TimeMath.overlap(entry, from, to, now), Duration::plus);
        }
        return totals;
    }

    // ---------- Internals ----------

    private void requireNoOverlap(TimeEntryId self, Instant start, Instant end) {
        Instant now = clock.instant();
        Instant effectiveEnd = end != null ? end : (now.isAfter(start) ? now : start.plusMillis(1));
        for (TimeEntry other : entries.findOverlapping(start, effectiveEnd)) {
            if (other.id().equals(self)) {
                continue;
            }
            Instant otherEnd = other.endedAt() != null ? other.endedAt() : now;
            if (other.startedAt().isBefore(effectiveEnd) && otherEnd.isAfter(start)) {
                throw new OverlappingTimeException(other);
            }
        }
    }

    private TimeEntry stopAt(TimeEntry running, Instant now) {
        // Guard against the wall clock having moved backwards since the timer started.
        Instant end = now.isBefore(running.startedAt()) ? running.startedAt() : now;
        return entries.update(new TimeEntry(running.id(), running.taskId(), running.startedAt(), end,
                running.note(), running.createdAt(), running.updatedAt()));
    }

    private <T> T mutate(Supplier<T> work) {
        return tx.inTransaction(() -> {
            T result = work.get();
            tx.afterCommit(() -> bus.publish(DataChanged.TIME_ENTRIES));
            return result;
        });
    }

    private final class AddEntry implements Command<TimeEntry> {
        private final TimeEntryDraft draft;
        private TimeEntry created;

        AddEntry(TimeEntryDraft draft) {
            this.draft = draft;
        }

        @Override
        public String label() {
            return "Add Time Entry";
        }

        @Override
        public TimeEntry execute() {
            return mutate(() -> {
                requireNoOverlap(created == null ? null : created.id(), draft.startedAt(), draft.endedAt());
                if (created == null) {
                    created = entries.create(draft);
                } else {
                    entries.insert(created);
                }
                return created;
            });
        }

        @Override
        public void undo() {
            mutate(() -> entries.delete(created.id()));
        }
    }

    private final class EditEntry implements Command<TimeEntry> {
        private final TimeEntry before;
        private final TimeEntry after;

        EditEntry(TimeEntry before, TimeEntry after) {
            this.before = before;
            this.after = after;
        }

        @Override
        public String label() {
            return "Edit Time Entry";
        }

        @Override
        public TimeEntry execute() {
            return mutate(() -> {
                requireNoOverlap(after.id(), after.startedAt(), after.endedAt());
                return entries.update(after);
            });
        }

        @Override
        public void undo() {
            mutate(() -> entries.update(before));
        }
    }

    private final class DeleteEntry implements Command<Void> {
        private final TimeEntry entry;

        DeleteEntry(TimeEntry entry) {
            this.entry = entry;
        }

        @Override
        public String label() {
            return "Delete Time Entry";
        }

        @Override
        public Void execute() {
            return mutate(() -> {
                entries.delete(entry.id());
                return null;
            });
        }

        @Override
        public void undo() {
            mutate(() -> {
                entries.insert(entry);
                return null;
            });
        }
    }
}
