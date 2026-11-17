package app.service;

import app.domain.Occurrence;
import app.domain.Task;
import java.util.Objects;

/** One occurrence as the UI shows it: the task, where the occurrence falls, and whether it is done. */
public record AgendaItem(Task task, Occurrence occurrence, boolean completed) {

    public AgendaItem {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(occurrence, "occurrence");
    }
}
