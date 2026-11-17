package app.repository;

import app.domain.Completion;
import app.domain.TaskId;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface CompletionRepository {

    /** @throws ConstraintViolationException if the occurrence is already completed or the task is unknown */
    void insert(Completion completion);

    boolean delete(TaskId taskId, LocalDate occurrenceDate);

    Optional<Completion> find(TaskId taskId, LocalDate occurrenceDate);

    /** Completions whose occurrence date is within {@code [from, to]}, ordered by date then task. */
    List<Completion> findBetween(LocalDate from, LocalDate to);

    /** Ordered by occurrence date. */
    List<Completion> findByTask(TaskId taskId);

    /** Every completion, ordered by task then occurrence date. */
    List<Completion> findAll();
}
