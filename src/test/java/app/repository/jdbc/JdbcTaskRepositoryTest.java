package app.repository.jdbc;

import static app.repository.jdbc.TestDatabase.T0;
import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SUNDAY;
import static java.time.DayOfWeek.WEDNESDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.Category;
import app.domain.CategoryDraft;
import app.domain.CategoryId;
import app.domain.Completion;
import app.domain.OccurrenceOverride;
import app.domain.Recurrence;
import app.domain.RecurrenceEnd;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.domain.TaskId;
import app.domain.TimeEntryDraft;
import app.repository.ConstraintViolationException;
import app.repository.EntityNotFoundException;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class JdbcTaskRepositoryTest {

    private static final LocalDate MAR_2 = LocalDate.of(2026, 3, 2);

    @TempDir
    Path dir;

    private TestDatabase db;
    private Category health;

    @BeforeEach
    void setUp() {
        db = TestDatabase.in(dir);
        health = db.categories.create(new CategoryDraft("Health", "#34C759", 0));
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    private Task create(String title, Schedule schedule) {
        return db.tasks.create(new TaskDraft(null, title, "", schedule, null, 0));
    }

    static Stream<Schedule> schedules() {
        return Stream.of(
                Schedule.once(MAR_2),
                Schedule.once(MAR_2, LocalTime.of(23, 59)),
                Schedule.repeating(MAR_2, Recurrence.everyNDays(2).withEnd(RecurrenceEnd.until(LocalDate.of(2026, 6, 30)))),
                Schedule.repeating(MAR_2, LocalTime.of(6, 30),
                        Recurrence.weekly(MONDAY, WEDNESDAY, SUNDAY).withEnd(RecurrenceEnd.count(10))),
                Schedule.repeating(LocalDate.of(2026, 1, 31), Recurrence.everyNMonthsOnDay(3, 31)),
                Schedule.repeating(MAR_2, LocalTime.of(9, 0), Recurrence.daily())
                        .withOverride(OccurrenceOverride.skip(LocalDate.of(2026, 3, 3)))
                        .withOverride(OccurrenceOverride.move(LocalDate.of(2026, 3, 4), LocalDate.of(2026, 3, 6)))
                        .withOverride(OccurrenceOverride.move(LocalDate.of(2026, 3, 5), LocalDate.of(2026, 3, 5),
                                LocalTime.of(18, 15))));
    }

    @ParameterizedTest
    @MethodSource("schedules")
    void roundTripsEveryScheduleShape(Schedule schedule) {
        Task created = db.tasks.create(new TaskDraft(health.id(), "Gym", "Leg day", schedule, Duration.ofMinutes(90), 4));

        assertThat(db.tasks.findById(created.id())).contains(created);
        assertThat(created.createdAt()).isEqualTo(T0);
    }

    @Test
    void createWithUnknownCategoryFailsAtomically() {
        Schedule schedule = Schedule.repeating(MAR_2, Recurrence.daily())
                .withOverride(OccurrenceOverride.skip(MAR_2));

        assertThatThrownBy(() -> db.tasks.create(new TaskDraft(CategoryId.of(999), "x", "", schedule, null, 0)))
                .isInstanceOfSatisfying(ConstraintViolationException.class,
                        e -> assertThat(e.kind()).isEqualTo(ConstraintViolationException.Kind.FOREIGN_KEY));
        assertThat(db.count("tasks")).isZero();
        assertThat(db.count("recurrence_rules")).isZero();
        assertThat(db.count("occurrence_overrides")).isZero();
    }

    @Test
    void updateReplacesRuleAndOverrides() {
        Task task = create("Gym", Schedule.repeating(MAR_2, Recurrence.weekly(MONDAY))
                .withOverride(OccurrenceOverride.skip(LocalDate.of(2026, 3, 9))));

        Task daily = db.tasks.update(task.withSchedule(Schedule.repeating(MAR_2, Recurrence.daily())));
        assertThat(db.tasks.findById(task.id())).contains(daily);
        assertThat(db.count("occurrence_overrides")).isZero();

        Task once = db.tasks.update(daily.withSchedule(Schedule.once(MAR_2)));
        assertThat(db.tasks.findById(task.id())).contains(once);
        assertThat(db.count("recurrence_rules")).isZero();
    }

    @Test
    void updateRefreshesUpdatedAtAndKeepsCreatedAtOfUntouchedOverrides() {
        LocalDate first = LocalDate.of(2026, 3, 9);
        LocalDate second = LocalDate.of(2026, 3, 16);
        Task task = create("Gym", Schedule.repeating(MAR_2, Recurrence.weekly(MONDAY))
                .withOverride(OccurrenceOverride.skip(first)));
        Instant later = db.clock.advance(Duration.ofHours(1));

        Task updated = db.tasks.update(task.withSchedule(task.schedule().withOverride(OccurrenceOverride.skip(second))));

        assertThat(updated.updatedAt()).isEqualTo(later);
        assertThat(updated.createdAt()).isEqualTo(T0);
        assertThat(overrideCreatedAt(task.id(), first)).isEqualTo(T0.toEpochMilli());
        assertThat(overrideCreatedAt(task.id(), second)).isEqualTo(later.toEpochMilli());
    }

    @Test
    void updateInsideFailedTransactionIsRolledBack() {
        Task task = create("Gym", Schedule.repeating(MAR_2, Recurrence.weekly(MONDAY))
                .withOverride(OccurrenceOverride.skip(LocalDate.of(2026, 3, 9))));

        assertThatThrownBy(() -> db.tx.runInTransaction(() -> {
            db.tasks.update(task.withSchedule(Schedule.once(MAR_2)));
            throw new IllegalStateException("abort");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(db.tasks.findById(task.id())).contains(task);
    }

    @Test
    void updateOfMissingTaskThrows() {
        Task ghost = new TaskDraft(null, "Ghost", "", Schedule.once(MAR_2), null, 0).toTask(TaskId.of(99), T0);

        assertThatThrownBy(() -> db.tasks.update(ghost)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void deleteCascadesToAllChildRowsOfThatTaskOnly() {
        Schedule schedule = Schedule.repeating(MAR_2, Recurrence.daily())
                .withOverride(OccurrenceOverride.skip(LocalDate.of(2026, 3, 3)));
        Task doomed = create("Doomed", schedule);
        Task kept = create("Kept", schedule);
        for (Task task : new Task[] {doomed, kept}) {
            db.completions.insert(new Completion(task.id(), MAR_2, T0));
            db.timeEntries.create(new TimeEntryDraft(task.id(), T0, T0.plusSeconds(600), ""));
            db.timeEntries.create(new TimeEntryDraft(task.id(), T0.plusSeconds(900), null, ""));
        }

        assertThat(db.tasks.delete(doomed.id())).isTrue();

        assertThat(db.count("tasks")).isEqualTo(1);
        assertThat(db.count("recurrence_rules")).isEqualTo(1);
        assertThat(db.count("occurrence_overrides")).isEqualTo(1);
        assertThat(db.count("completions")).isEqualTo(1);
        assertThat(db.count("time_entries")).isEqualTo(2);
        assertThat(db.tasks.findById(kept.id())).contains(kept);
        assertThat(db.tasks.delete(doomed.id())).isFalse();
    }

    @Test
    void insertRestoresDeletedTaskExactly() {
        Task original = db.tasks.create(new TaskDraft(health.id(), "Gym", "notes",
                Schedule.repeating(MAR_2, LocalTime.of(7, 0), Recurrence.weekly(MONDAY))
                        .withOverride(OccurrenceOverride.move(LocalDate.of(2026, 3, 9), LocalDate.of(2026, 3, 10))),
                Duration.ofMinutes(45), 2));
        db.tasks.delete(original.id());
        db.clock.advance(Duration.ofDays(1));

        db.tasks.insert(original);

        assertThat(db.tasks.findById(original.id())).contains(original);
    }

    @Test
    void findAllOrdersBySortOrderAndCanHideArchived() {
        Task second = db.tasks.create(new TaskDraft(null, "Second", "", Schedule.once(MAR_2), null, 1));
        Task first = db.tasks.create(new TaskDraft(null, "First", "", Schedule.once(MAR_2), null, 0));
        Task archived = db.tasks.update(archive(db.tasks.create(new TaskDraft(null, "Old", "", Schedule.once(MAR_2), null, 0))));

        assertThat(db.tasks.findAll(false)).containsExactly(first, second);
        assertThat(db.tasks.findAll(true)).extracting(Task::title).containsExactly("First", "Old", "Second");
        assertThat(archived.archived()).isTrue();
    }

    @Test
    void findScheduledBetweenReturnsCandidatesForTheRange() {
        LocalDate from = LocalDate.of(2026, 3, 9);
        LocalDate to = LocalDate.of(2026, 3, 15);
        create("one-off inside", Schedule.once(LocalDate.of(2026, 3, 15)));
        create("one-off before", Schedule.once(LocalDate.of(2026, 3, 8)));
        create("one-off after", Schedule.once(LocalDate.of(2026, 3, 16)));
        create("one-off moved in", Schedule.once(LocalDate.of(2026, 2, 1))
                .withOverride(OccurrenceOverride.move(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 10))));
        create("recurring open-ended", Schedule.repeating(LocalDate.of(2025, 1, 1), Recurrence.daily()));
        create("recurring ends on from", Schedule.repeating(MAR_2, Recurrence.daily().withEnd(RecurrenceEnd.until(from))));
        create("recurring ended", Schedule.repeating(MAR_2, Recurrence.daily().withEnd(RecurrenceEnd.until(from.minusDays(1)))));
        create("recurring ended, moved in", Schedule.repeating(MAR_2,
                        Recurrence.daily().withEnd(RecurrenceEnd.until(LocalDate.of(2026, 3, 3))))
                .withOverride(OccurrenceOverride.move(LocalDate.of(2026, 3, 3), LocalDate.of(2026, 3, 12))));
        create("recurring starts after", Schedule.repeating(to.plusDays(1), Recurrence.daily()));
        db.tasks.update(archive(create("archived", Schedule.repeating(MAR_2, Recurrence.daily()))));

        assertThat(db.tasks.findScheduledBetween(from, to)).extracting(Task::title).containsExactlyInAnyOrder(
                "one-off inside", "one-off moved in", "recurring open-ended", "recurring ends on from",
                "recurring ended, moved in");
    }

    private static Task archive(Task task) {
        return new Task(task.id(), task.categoryId(), task.title(), task.notes(), task.schedule(),
                task.plannedDuration(), task.sortOrder(), true, task.createdAt(), task.updatedAt());
    }

    private long overrideCreatedAt(TaskId taskId, LocalDate originalDate) {
        return db.tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT created_at FROM occurrence_overrides WHERE task_id = ? AND original_date = ?")) {
                ps.setLong(1, taskId.value());
                ps.setString(2, originalDate.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
    }
}
