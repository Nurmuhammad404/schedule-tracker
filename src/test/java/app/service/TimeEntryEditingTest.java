package app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.domain.TimeEntry;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TimeEntryEditingTest {

    private final ServiceFixture f = new ServiceFixture();
    private Task gym;
    private Task read;

    private static Instant at(int hour, int minute) {
        return Instant.parse("2026-03-02T00:00:00Z").plus(Duration.ofHours(hour).plusMinutes(minute));
    }

    @BeforeEach
    void setUp() {
        gym = f.tasks.create(new TaskDraft(null, "Gym", "", Schedule.once(LocalDate.of(2026, 3, 2)), null, 0));
        read = f.tasks.create(new TaskDraft(null, "Read", "", Schedule.once(LocalDate.of(2026, 3, 2)), null, 0));
        f.undo.clear();
    }

    @Test
    void manualEntriesMayTouchButNotOverlap() {
        f.timeTracking.addManual(gym.id(), at(8, 0), at(9, 0), "");

        f.timeTracking.addManual(read.id(), at(9, 0), at(9, 30), "");
        assertThatThrownBy(() -> f.timeTracking.addManual(read.id(), at(8, 30), at(8, 45), ""))
                .isInstanceOf(OverlappingTimeException.class)
                .hasMessage("This overlaps another time entry.");
        assertThatThrownBy(() -> f.timeTracking.addManual(gym.id(), at(7, 0), at(10, 0), ""))
                .isInstanceOf(OverlappingTimeException.class);
        assertThat(f.db.timeEntryRows).hasSize(2);
    }

    @Test
    void aRunningTimerBlocksEntriesUpToNow() {
        // ServiceFixture's clock reads 14:00Z.
        f.timeTracking.start(gym.id());
        f.clock.advance(Duration.ofMinutes(30));

        assertThatThrownBy(() -> f.timeTracking.addManual(read.id(), at(14, 10), at(14, 20), ""))
                .isInstanceOf(OverlappingTimeException.class);
        f.timeTracking.addManual(read.id(), at(13, 0), at(14, 0), "");
    }

    @Test
    void addEditAndDeleteAreUndoableWithStableIds() {
        TimeEntry added = f.timeTracking.addManual(gym.id(), at(8, 0), at(9, 0), "warm-up");
        assertThat(f.undo.state().undoLabel()).isEqualTo("Add Time Entry");

        f.undo.undo();
        assertThat(f.db.timeEntryRows).isEmpty();
        f.undo.redo();
        assertThat(f.db.timeEntries.findById(added.id())).contains(added);

        TimeEntry edited = f.timeTracking.update(new TimeEntry(added.id(), gym.id(), at(8, 15), at(9, 0), "",
                added.createdAt(), added.updatedAt()));
        assertThat(edited.startedAt()).isEqualTo(at(8, 15));
        f.undo.undo();
        assertThat(f.db.timeEntries.findById(added.id()).orElseThrow().startedAt()).isEqualTo(at(8, 0));

        f.timeTracking.delete(added.id());
        assertThat(f.db.timeEntryRows).isEmpty();
        f.undo.undo();
        assertThat(f.db.timeEntries.findById(added.id())).isPresent();
        assertThat(f.dataEvents()).contains(DataChanged.TIME_ENTRIES);
        assertThat(f.deliveredInsideTransaction).containsOnly(false);
    }

    @Test
    void editingCannotCreateAnOverlapOrAnInvertedEntry() {
        TimeEntry first = f.timeTracking.addManual(gym.id(), at(8, 0), at(9, 0), "");
        f.timeTracking.addManual(read.id(), at(9, 0), at(10, 0), "");

        assertThatThrownBy(() -> f.timeTracking.update(new TimeEntry(first.id(), gym.id(), at(8, 0), at(9, 30), "",
                first.createdAt(), first.updatedAt()))).isInstanceOf(OverlappingTimeException.class);
        assertThatThrownBy(() -> f.timeTracking.update(new TimeEntry(first.id(), gym.id(), at(8, 0), at(8, 0), "",
                first.createdAt(), first.updatedAt()))).hasMessage("A time entry must end after it starts.");
        // Moving an entry over its own old span is fine.
        f.timeTracking.update(new TimeEntry(first.id(), gym.id(), at(7, 30), at(8, 30), "", first.createdAt(), first.updatedAt()));
    }

    @Test
    void toggleStartsAndStopsWithoutTouchingUndoHistory() {
        assertThat(f.timeTracking.toggle(gym.id())).isTrue();
        assertThat(f.timeTracking.running()).get().extracting(TimeEntry::taskId).isEqualTo(gym.id());

        assertThat(f.timeTracking.toggle(read.id())).isTrue();
        assertThat(f.timeTracking.runningEntries()).extracting(TimeEntry::taskId).containsExactly(read.id());

        f.clock.advance(Duration.ofMinutes(5));
        assertThat(f.timeTracking.toggle(read.id())).isFalse();
        assertThat(f.timeTracking.running()).isEmpty();
        assertThat(f.undo.state().canUndo()).isFalse();
    }

    @Test
    void deletingAMissingEntryFails() {
        assertThatThrownBy(() -> f.timeTracking.delete(app.domain.TimeEntryId.of(404)))
                .isInstanceOf(app.repository.EntityNotFoundException.class);
    }
}
