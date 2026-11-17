package app.repository.jdbc;

import static app.repository.jdbc.TestDatabase.T0;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.Completion;
import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.domain.TaskId;
import app.repository.ConstraintViolationException;
import app.repository.ConstraintViolationException.Kind;
import java.nio.file.Path;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JdbcCompletionRepositoryTest {

    private static final LocalDate MAR_2 = LocalDate.of(2026, 3, 2);

    @TempDir
    Path dir;

    private TestDatabase db;
    private Task gym;
    private Task read;

    @BeforeEach
    void setUp() {
        db = TestDatabase.in(dir);
        gym = db.tasks.create(new TaskDraft(null, "Gym", "", Schedule.repeating(MAR_2, Recurrence.daily()), null, 0));
        read = db.tasks.create(new TaskDraft(null, "Read", "", Schedule.repeating(MAR_2, Recurrence.daily()), null, 0));
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    @Test
    void insertFindAndDelete() {
        Completion completion = new Completion(gym.id(), MAR_2, T0);

        db.completions.insert(completion);

        assertThat(db.completions.find(gym.id(), MAR_2)).contains(completion);
        assertThat(db.completions.find(read.id(), MAR_2)).isEmpty();
        assertThat(db.completions.delete(gym.id(), MAR_2)).isTrue();
        assertThat(db.completions.delete(gym.id(), MAR_2)).isFalse();
        assertThat(db.completions.find(gym.id(), MAR_2)).isEmpty();
    }

    @Test
    void occurrenceCanOnlyBeCompletedOnce() {
        db.completions.insert(new Completion(gym.id(), MAR_2, T0));

        assertThatThrownBy(() -> db.completions.insert(new Completion(gym.id(), MAR_2, T0.plusSeconds(1))))
                .isInstanceOfSatisfying(ConstraintViolationException.class, e -> assertThat(e.kind()).isEqualTo(Kind.UNIQUE));
    }

    @Test
    void completionForUnknownTaskIsRejected() {
        assertThatThrownBy(() -> db.completions.insert(new Completion(TaskId.of(999), MAR_2, T0)))
                .isInstanceOfSatisfying(ConstraintViolationException.class,
                        e -> assertThat(e.kind()).isEqualTo(Kind.FOREIGN_KEY));
    }

    @Test
    void findBetweenIsInclusiveAndOrdered() {
        Completion gym2 = new Completion(gym.id(), MAR_2, T0);
        Completion read2 = new Completion(read.id(), MAR_2, T0);
        Completion gym4 = new Completion(gym.id(), MAR_2.plusDays(2), T0);
        Completion gym5 = new Completion(gym.id(), MAR_2.plusDays(3), T0);
        db.completions.insert(gym5);
        db.completions.insert(read2);
        db.completions.insert(gym4);
        db.completions.insert(gym2);

        assertThat(db.completions.findBetween(MAR_2, MAR_2.plusDays(2))).containsExactly(gym2, read2, gym4);
        assertThat(db.completions.findByTask(gym.id())).containsExactly(gym2, gym4, gym5);
    }
}
