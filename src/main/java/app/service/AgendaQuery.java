package app.service;

import app.domain.Completion;
import app.domain.Occurrence;
import app.domain.RecurrenceEngine;
import app.domain.Task;
import app.domain.TaskId;
import app.repository.CompletionRepository;
import app.repository.TaskRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Expands tasks into occurrences and joins completion state. Callers supply the transaction. */
final class AgendaQuery {

    private static final Comparator<AgendaItem> ORDER = Comparator
            .comparing((AgendaItem i) -> i.occurrence().date())
            .thenComparing(i -> i.occurrence().startTime(), Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparingInt(i -> i.task().sortOrder())
            .thenComparingLong(i -> i.task().id().value())
            .thenComparing(i -> i.occurrence().originalDate());

    private record Key(TaskId taskId, LocalDate originalDate) {
    }

    private final TaskRepository tasks;
    private final CompletionRepository completions;
    private final RecurrenceEngine engine;

    AgendaQuery(TaskRepository tasks, CompletionRepository completions, RecurrenceEngine engine) {
        this.tasks = tasks;
        this.completions = completions;
        this.engine = engine;
    }

    List<AgendaItem> load(LocalDate from, LocalDate to) {
        List<Task> candidates = tasks.findScheduledBetween(from, to);
        List<AgendaItem> pending = new ArrayList<>();
        LocalDate earliest = null;
        LocalDate latest = null;
        for (Task task : candidates) {
            for (Occurrence occurrence : engine.occurrences(task, from, to)) {
                pending.add(new AgendaItem(task, occurrence, false));
                LocalDate original = occurrence.originalDate();
                earliest = earliest == null || original.isBefore(earliest) ? original : earliest;
                latest = latest == null || original.isAfter(latest) ? original : latest;
            }
        }
        if (pending.isEmpty()) {
            return List.of();
        }

        // Completions are keyed by original date, which can lie outside the range for moved occurrences.
        Set<Key> done = new HashSet<>();
        for (Completion completion : completions.findBetween(earliest, latest)) {
            done.add(new Key(completion.taskId(), completion.occurrenceDate()));
        }
        List<AgendaItem> result = new ArrayList<>(pending.size());
        for (AgendaItem item : pending) {
            boolean completed = done.contains(new Key(item.task().id(), item.occurrence().originalDate()));
            result.add(new AgendaItem(item.task(), item.occurrence(), completed));
        }
        result.sort(ORDER);
        return List.copyOf(result);
    }
}
