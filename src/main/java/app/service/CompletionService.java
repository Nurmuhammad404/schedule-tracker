package app.service;

import app.domain.Completion;
import app.domain.RecurrenceEngine;
import app.domain.Task;
import app.domain.TaskId;
import app.repository.CompletionRepository;
import app.repository.EntityNotFoundException;
import app.repository.TaskRepository;
import app.repository.TransactionManager;
import app.service.undo.Command;
import app.service.undo.UndoManager;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Completion state of occurrences, identified by task and original date. Changes are undoable. */
public final class CompletionService {

    private final TransactionManager tx;
    private final TaskRepository tasks;
    private final CompletionRepository completions;
    private final RecurrenceEngine engine;
    private final EventBus bus;
    private final UndoManager undo;
    private final Clock clock;

    public CompletionService(TransactionManager tx, TaskRepository tasks, CompletionRepository completions,
                             RecurrenceEngine engine, EventBus bus, UndoManager undo, Clock clock) {
        this.tx = Objects.requireNonNull(tx, "tx");
        this.tasks = Objects.requireNonNull(tasks, "tasks");
        this.completions = Objects.requireNonNull(completions, "completions");
        this.engine = Objects.requireNonNull(engine, "engine");
        this.bus = Objects.requireNonNull(bus, "bus");
        this.undo = Objects.requireNonNull(undo, "undo");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** @return the new completion state */
    public boolean toggle(TaskId taskId, LocalDate originalDate) {
        boolean completed = isCompleted(taskId, originalDate);
        setCompleted(taskId, originalDate, !completed);
        return !completed;
    }

    /** Does nothing, and records no undo step, when the occurrence is already in the requested state. */
    public void setCompleted(TaskId taskId, LocalDate originalDate, boolean completed) {
        Task task = tasks.findById(taskId).orElseThrow(() -> new EntityNotFoundException("Task", taskId.value()));
        if (!engine.generates(task.schedule(), originalDate)) {
            throw new IllegalArgumentException(task.title() + " has no occurrence on " + originalDate);
        }
        if (isCompleted(taskId, originalDate) == completed) {
            return;
        }
        undo.execute(new SetCompletion(taskId, originalDate, completed));
    }

    public boolean isCompleted(TaskId taskId, LocalDate originalDate) {
        return completions.find(taskId, originalDate).isPresent();
    }

    public List<Completion> completionsBetween(LocalDate from, LocalDate to) {
        return completions.findBetween(from, to);
    }

    private final class SetCompletion implements Command<Boolean> {
        private final TaskId taskId;
        private final LocalDate date;
        private final boolean completed;
        private Optional<Completion> before;
        private Completion after;

        SetCompletion(TaskId taskId, LocalDate date, boolean completed) {
            this.taskId = taskId;
            this.date = date;
            this.completed = completed;
        }

        @Override
        public String label() {
            return completed ? "Complete Task" : "Mark Incomplete";
        }

        @Override
        public Boolean execute() {
            tx.runInTransaction(() -> {
                if (before == null) {
                    before = completions.find(taskId, date);
                    after = completed ? before.orElseGet(() -> new Completion(taskId, date, clock.instant())) : null;
                }
                apply(after);
            });
            return completed;
        }

        @Override
        public void undo() {
            // Re-inserting the original row keeps its completedAt instead of stamping a new one.
            tx.runInTransaction(() -> apply(before.orElse(null)));
        }

        private void apply(Completion target) {
            completions.delete(taskId, date);
            if (target != null) {
                completions.insert(target);
            }
            tx.afterCommit(() -> bus.publish(DataChanged.COMPLETIONS));
        }
    }
}
