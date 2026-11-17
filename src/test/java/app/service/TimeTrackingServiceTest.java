package app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.domain.TaskId;
import app.domain.TimeEntry;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TimeTrackingServiceTest {

    private final ServiceFixture f = new ServiceFixture();
    private Task gym;
    private Task read;

    @BeforeEach
    void setUp() {
        gym = f.tasks.create(new TaskDraft(null, "Gym", "", Schedule.once(LocalDate.of(2026, 3, 2)), null, 0));
        read = f.tasks.create(new TaskDraft(null, "Read", "", Schedule.once(LocalDate.of(2026, 3, 2)), null, 0));
        f.clearEvents();
    }

    @Test
    void startingATimerStopsTheOtherOne() {
        TimeEntry first = f.timeTracking.start(gym.id());
        Instant switchAt = f.clock.advance(Duration.ofMinutes(25));

        TimeEntry second = f.timeTracking.start(read.id());

        assertThat(f.db.timeEntries.findById(first.id())).get().extracting(TimeEntry::endedAt).isEqualTo(switchAt);
        assertThat(f.timeTracking.running()).contains(second);
        assertThat(f.dataEvents()).containsOnly(DataChanged.TIME_ENTRIES);
        assertThat(f.deliveredInsideTransaction).containsOnly(false);
    }

    @Test
    void startingTheRunningTaskAgainKeepsTheSameEntry() {
        TimeEntry first = f.timeTracking.start(gym.id());
        f.clock.advance(Duration.ofMinutes(5));

        assertThat(f.timeTracking.start(gym.id())).isEqualTo(first);
        assertThat(f.db.timeEntryRows).hasSize(1);
    }

    @Test
    void stopEndsOnlyThatTasksTimer() {
        f.timeTracking.start(gym.id());
        Instant stopAt = f.clock.advance(Duration.ofMinutes(40));

        assertThat(f.timeTracking.stop(read.id())).isEmpty();
        assertThat(f.timeTracking.stop(gym.id())).get().satisfies(e -> {
            assertThat(e.endedAt()).isEqualTo(stopAt);
            assertThat(e.duration(stopAt)).isEqualTo(Duration.ofMinutes(40));
        });
        assertThat(f.timeTracking.running()).isEmpty();
    }

    @Test
    void stopNeverEndsBeforeStartWhenClockMovesBackwards() {
        TimeEntry started = f.timeTracking.start(gym.id());
        f.clock.advance(Duration.ofMinutes(-10));

        assertThat(f.timeTracking.stopAll()).singleElement()
                .extracting(TimeEntry::endedAt).isEqualTo(started.startedAt());
    }

    @Test
    void manualEntriesMustHaveAPositiveDuration() {
        Instant start = ServiceFixture.T0.minus(Duration.ofHours(2));

        TimeEntry entry = f.timeTracking.addManual(gym.id(), start, start.plus(Duration.ofMinutes(45)), "morning");

        assertThat(entry.isRunning()).isFalse();
        assertThatThrownBy(() -> f.timeTracking.addManual(gym.id(), start, start, ""))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void trackedBetweenClipsToWindowAndCountsRunningTimerUntilNow() {
        Instant windowStart = ServiceFixture.T0;
        Instant windowEnd = windowStart.plus(Duration.ofHours(2));
        f.timeTracking.addManual(gym.id(), windowStart.minus(Duration.ofMinutes(30)), windowStart.plus(Duration.ofMinutes(30)), "");
        f.timeTracking.addManual(read.id(), windowStart.plus(Duration.ofMinutes(60)), windowStart.plus(Duration.ofMinutes(70)), "");
        f.clock.set(windowStart.plus(Duration.ofMinutes(80)));
        f.timeTracking.start(read.id());
        f.clock.set(windowStart.plus(Duration.ofMinutes(95)));

        Map<TaskId, Duration> tracked = f.timeTracking.trackedBetween(windowStart, windowEnd);

        assertThat(tracked).containsEntry(gym.id(), Duration.ofMinutes(30))
                .containsEntry(read.id(), Duration.ofMinutes(25));
    }
}
