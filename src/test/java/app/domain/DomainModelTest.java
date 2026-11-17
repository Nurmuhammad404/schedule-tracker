package app.domain;

import static app.domain.TestTasks.T0;
import static app.domain.TestTasks.d;
import static java.time.DayOfWeek.FRIDAY;
import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.WEDNESDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class DomainModelTest {

    @Nested
    class Validation {

        static Stream<Executable> invalidConstructions() {
            Schedule once = Schedule.once(d("2026-03-02"));
            return Stream.of(
                    () -> TaskId.of(0),
                    () -> new Task(TaskId.of(1), null, "  ", "", once, null, 0, false, T0, T0),
                    () -> new Task(TaskId.of(1), null, "x", "", once, Duration.ZERO, 0, false, T0, T0),
                    () -> new Task(TaskId.of(1), null, "x", "", once, Duration.ofMinutes(-5), 0, false, T0, T0),
                    () -> new Task(TaskId.of(1), null, "x", "", once, Duration.ofHours(25), 0, false, T0, T0),
                    () -> new Task(TaskId.of(1), null, "x", "", once, Duration.ofSeconds(90), 0, false, T0, T0),
                    () -> new Category(CategoryId.of(1), "Work", "blue", 0, false, T0, T0),
                    () -> new Category(CategoryId.of(1), "Work", "#12345", 0, false, T0, T0),
                    () -> new TimeEntry(TimeEntryId.of(1), TaskId.of(1), T0, T0.minusMillis(1), "", T0, T0),
                    () -> Recurrence.everyNDays(0),
                    () -> Recurrence.everyNDays(Recurrence.MAX_INTERVAL + 1),
                    () -> Recurrence.everyNWeeks(1, Set.of()),
                    () -> Recurrence.monthlyOnDay(0),
                    () -> Recurrence.monthlyOnDay(32),
                    () -> RecurrenceEnd.count(0),
                    () -> Recurrence.NONE.withEnd(RecurrenceEnd.count(1)),
                    () -> Schedule.repeating(d("2026-03-02"), Recurrence.daily().withEnd(RecurrenceEnd.until(d("2026-03-01")))),
                    () -> Schedule.once(d("2026-03-02"), LocalTime.of(9, 0, 30)),
                    () -> new Schedule(d("2026-03-02"), null, Recurrence.daily(),
                            Map.of(d("2026-03-03"), OccurrenceOverride.skip(d("2026-03-04")))),
                    () -> OccurrenceOverride.move(d("2026-03-02"), d("2026-03-02")));
        }

        @ParameterizedTest
        @MethodSource("invalidConstructions")
        void rejectsInvalidValues(Executable construction) {
            assertThatThrownBy(construction::execute)
                    .isInstanceOfAny(IllegalArgumentException.class, UnsupportedOperationException.class);
        }
    }

    @Test
    void normalizesTextColorAndTimestamps() {
        Instant withNanos = Instant.parse("2026-03-02T10:15:30.123456789Z");

        Task task = new Task(TaskId.of(1), null, "  Gym  ", null, Schedule.once(d("2026-03-02")), null, 0, false,
                withNanos, withNanos);
        Category category = new Category(CategoryId.of(1), " Health ", "#34c759", 0, false, withNanos, withNanos);

        assertThat(task.title()).isEqualTo("Gym");
        assertThat(task.notes()).isEmpty();
        assertThat(task.createdAt()).isEqualTo(Instant.parse("2026-03-02T10:15:30.123Z"));
        assertThat(category.name()).isEqualTo("Health");
        assertThat(category.color()).isEqualTo("#34C759");
    }

    @Test
    void timeEntryDuration() {
        TimeEntry running = new TimeEntry(TimeEntryId.of(1), TaskId.of(1), T0, null, null, T0, T0);
        TimeEntry finished = new TimeEntry(TimeEntryId.of(2), TaskId.of(1), T0, T0.plusSeconds(1800), null, T0, T0);

        assertThat(running.isRunning()).isTrue();
        assertThat(running.duration(T0.plusSeconds(60))).isEqualTo(Duration.ofMinutes(1));
        assertThat(running.duration(T0.minusSeconds(60))).isEqualTo(Duration.ZERO);
        assertThat(finished.isRunning()).isFalse();
        assertThat(finished.duration(T0.plusSeconds(99_999))).isEqualTo(Duration.ofMinutes(30));
    }

    @Test
    void weeklyDaysAreImmutableAndIsoOrdered() {
        Recurrence.Weekly weekly = Recurrence.everyNWeeks(1, Set.of(FRIDAY, MONDAY, WEDNESDAY));

        assertThat(weekly.orderedDays()).containsExactly(MONDAY, WEDNESDAY, FRIDAY);
        assertThatThrownBy(() -> weekly.days().add(DayOfWeek.SUNDAY)).isInstanceOf(UnsupportedOperationException.class);
        assertThat(weekly).isEqualTo(Recurrence.weekly(MONDAY, WEDNESDAY, FRIDAY));
    }

    @Test
    void scheduleOverridesAreReplacedAndRemovedImmutably() {
        LocalDate date = d("2026-03-09");
        Schedule base = Schedule.repeating(d("2026-03-02"), Recurrence.weekly(MONDAY));

        Schedule skipped = base.withOverride(OccurrenceOverride.skip(date));
        Schedule moved = skipped.withOverride(OccurrenceOverride.move(date, d("2026-03-10")));

        assertThat(base.overrides()).isEmpty();
        assertThat(skipped.overrides()).containsOnlyKeys(date);
        assertThat(moved.overrides().get(date)).isInstanceOf(OccurrenceOverride.Move.class);
        assertThat(moved.withoutOverride(date)).isEqualTo(base);
        assertThatThrownBy(() -> moved.overrides().clear()).isInstanceOf(UnsupportedOperationException.class);
    }
}
