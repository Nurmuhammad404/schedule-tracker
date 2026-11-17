package app.repository.jdbc;

import static app.repository.jdbc.TestDatabase.T0;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.domain.TaskId;
import app.domain.TimeEntry;
import app.domain.TimeEntryDraft;
import app.domain.TimeEntryId;
import app.repository.ConstraintViolationException;
import app.repository.ConstraintViolationException.Kind;
import app.repository.EntityNotFoundException;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JdbcTimeEntryRepositoryTest {

    @TempDir
    Path dir;

    private TestDatabase db;
    private Task gym;
    private Task read;

    @BeforeEach
    void setUp() {
        db = TestDatabase.in(dir);
        gym = db.tasks.create(new TaskDraft(null, "Gym", "", Schedule.once(LocalDate.of(2026, 3, 2)), null, 0));
        read = db.tasks.create(new TaskDraft(null, "Read", "", Schedule.once(LocalDate.of(2026, 3, 2)), null, 0));
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    private static Instant at(int hour, int minute) {
        return Instant.parse("2026-03-02T00:00:00Z").plus(Duration.ofHours(hour).plusMinutes(minute));
    }

    @Test
    void createAndFindRunningEntry() {
        TimeEntry running = db.timeEntries.create(new TimeEntryDraft(gym.id(), at(9, 0), null, "warm-up"));

        assertThat(running.isRunning()).isTrue();
        assertThat(running.createdAt()).isEqualTo(T0);
        assertThat(db.timeEntries.findRunning()).containsExactly(running);
        assertThat(db.timeEntries.findById(running.id())).contains(running);
    }

    @Test
    void atMostOneRunningEntryPerTask() {
        db.timeEntries.create(new TimeEntryDraft(gym.id(), at(9, 0), null, ""));
        TimeEntry otherTask = db.timeEntries.create(new TimeEntryDraft(read.id(), at(9, 5), null, ""));

        assertThatThrownBy(() -> db.timeEntries.create(new TimeEntryDraft(gym.id(), at(9, 10), null, "")))
                .isInstanceOfSatisfying(ConstraintViolationException.class, e -> assertThat(e.kind()).isEqualTo(Kind.UNIQUE));
        assertThat(db.timeEntries.findRunning()).hasSize(2).contains(otherTask);
    }

    @Test
    void stoppingAnEntryAllowsANewOneAndRefreshesUpdatedAt() {
        TimeEntry running = db.timeEntries.create(new TimeEntryDraft(gym.id(), at(9, 0), null, ""));
        Instant later = db.clock.advance(Duration.ofMinutes(30));

        TimeEntry stopped = db.timeEntries.update(new TimeEntry(running.id(), gym.id(), running.startedAt(), at(9, 30),
                "done", running.createdAt(), running.updatedAt()));
        TimeEntry next = db.timeEntries.create(new TimeEntryDraft(gym.id(), at(10, 0), null, ""));

        assertThat(stopped.updatedAt()).isEqualTo(later);
        assertThat(db.timeEntries.findById(running.id())).contains(stopped);
        assertThat(db.timeEntries.findRunning()).containsExactly(next);
    }

    @Test
    void findOverlappingUsesHalfOpenIntervalsAndIncludesRunningEntries() {
        TimeEntry endsAtFrom = db.timeEntries.create(new TimeEntryDraft(gym.id(), at(8, 0), at(9, 0), ""));
        TimeEntry inside = db.timeEntries.create(new TimeEntryDraft(gym.id(), at(9, 0), at(10, 0), ""));
        TimeEntry spanning = db.timeEntries.create(new TimeEntryDraft(read.id(), at(7, 0), at(12, 0), ""));
        TimeEntry running = db.timeEntries.create(new TimeEntryDraft(gym.id(), at(11, 0), null, ""));
        TimeEntry startsAtTo = db.timeEntries.create(new TimeEntryDraft(read.id(), at(11, 30), at(12, 0), ""));

        assertThat(db.timeEntries.findOverlapping(at(9, 0), at(11, 30))).containsExactly(spanning, inside, running);
        assertThat(endsAtFrom).isNotNull();
        assertThat(startsAtTo).isNotNull();
        assertThat(db.timeEntries.findByTask(gym.id())).containsExactly(endsAtFrom, inside, running);
    }

    @Test
    void emptyNoteIsStoredAsNullAndReadBackAsEmpty() {
        TimeEntry entry = db.timeEntries.create(new TimeEntryDraft(gym.id(), at(9, 0), at(9, 30), "  "));

        Object stored = db.tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT note FROM time_entries WHERE id = ?")) {
                ps.setLong(1, entry.id().value());
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getObject(1);
                }
            }
        });

        assertThat(stored).isNull();
        assertThat(db.timeEntries.findById(entry.id())).get().extracting(TimeEntry::note).isEqualTo("");
    }

    @Test
    void entryForUnknownTaskIsRejected() {
        assertThatThrownBy(() -> db.timeEntries.create(new TimeEntryDraft(TaskId.of(999), at(9, 0), null, "")))
                .isInstanceOfSatisfying(ConstraintViolationException.class,
                        e -> assertThat(e.kind()).isEqualTo(Kind.FOREIGN_KEY));
    }

    @Test
    void updateOfMissingEntryThrowsAndDeleteReportsResult() {
        TimeEntry ghost = new TimeEntryDraft(gym.id(), at(9, 0), null, "").toTimeEntry(TimeEntryId.of(99), T0);
        TimeEntry real = db.timeEntries.create(new TimeEntryDraft(gym.id(), at(9, 0), at(9, 5), ""));

        assertThatThrownBy(() -> db.timeEntries.update(ghost)).isInstanceOf(EntityNotFoundException.class);
        assertThat(db.timeEntries.delete(real.id())).isTrue();
        assertThat(db.timeEntries.delete(real.id())).isFalse();
    }

    @Test
    void insertPreservesIdAndTimestamps() {
        TimeEntry original = new TimeEntryDraft(read.id(), at(6, 0), at(7, 0), "early")
                .toTimeEntry(TimeEntryId.of(500), T0.minusSeconds(86_400));

        db.timeEntries.insert(original);

        assertThat(db.timeEntries.findById(original.id())).contains(original);
    }
}
