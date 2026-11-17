package app.repository.jdbc;

import app.domain.CategoryId;
import app.domain.OccurrenceOverride;
import app.domain.Recurrence;
import app.domain.RecurrenceEnd;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.domain.TaskId;
import app.repository.DataAccessException;
import app.repository.EntityNotFoundException;
import app.repository.TaskRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class JdbcTaskRepository implements TaskRepository {

    private static final String FROM = " FROM tasks t LEFT JOIN recurrence_rules r ON r.task_id = t.id";
    private static final String SELECT_TASKS = """
            SELECT t.id, t.category_id, t.title, t.notes, t.start_date, t.start_time, t.planned_minutes,
                   t.sort_order, t.archived, t.created_at, t.updated_at,
                   r.frequency, r.interval_count, r.weekdays, r.month_day, r.until_date, r.occurrence_count""" + FROM;
    private static final String SELECT_OVERRIDES = """
            SELECT task_id, original_date, kind, new_date, new_start_time FROM occurrence_overrides
            WHERE task_id IN (SELECT t.id""" + FROM + " WHERE %s)";
    private static final String ORDER = " ORDER BY t.sort_order, t.id";

    // Numbered parameters: ?1 = from, ?2 = to.
    private static final String SCHEDULED_BETWEEN = """
            t.archived = 0 AND (
                (r.task_id IS NULL AND t.start_date BETWEEN ?1 AND ?2)
                OR (r.task_id IS NOT NULL AND t.start_date <= ?2 AND (r.until_date IS NULL OR r.until_date >= ?1))
                OR EXISTS (SELECT 1 FROM occurrence_overrides o WHERE o.task_id = t.id AND o.new_date BETWEEN ?1 AND ?2))""";

    private final JdbcTransactionManager tx;
    private final Clock clock;

    public JdbcTaskRepository(JdbcTransactionManager tx, Clock clock) {
        this.tx = Objects.requireNonNull(tx, "tx");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Task create(TaskDraft draft) {
        Instant now = clock.instant();
        return tx.write(c -> {
            // The placeholder id is never written: insertRow binds NULL so SQLite assigns the real one.
            Task unsaved = draft.toTask(TaskId.of(Long.MAX_VALUE), now);
            TaskId id = TaskId.of(insertRow(c, null, unsaved));
            writeChildren(c, id, unsaved.schedule(), now);
            return draft.toTask(id, now);
        });
    }

    @Override
    public void insert(Task task) {
        Instant now = clock.instant();
        tx.write(c -> {
            insertRow(c, task.id().value(), task);
            writeChildren(c, task.id(), task.schedule(), now);
            return null;
        });
    }

    @Override
    public Task update(Task task) {
        Instant now = clock.instant();
        return tx.write(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    UPDATE tasks SET category_id = ?, title = ?, notes = ?, start_date = ?, start_time = ?,
                                     planned_minutes = ?, sort_order = ?, archived = ?, updated_at = ?
                    WHERE id = ?""")) {
                setCategory(ps, 1, task.categoryId());
                ps.setString(2, task.title());
                Jdbc.setText(ps, 3, task.notes());
                Jdbc.setDate(ps, 4, task.schedule().startDate());
                Jdbc.setTime(ps, 5, task.schedule().startTime());
                Jdbc.setMinutes(ps, 6, task.plannedDuration());
                ps.setInt(7, task.sortOrder());
                Jdbc.setBoolean(ps, 8, task.archived());
                Jdbc.setInstant(ps, 9, now);
                ps.setLong(10, task.id().value());
                if (ps.executeUpdate() == 0) {
                    throw new EntityNotFoundException("Task", task.id().value());
                }
            }
            writeChildren(c, task.id(), task.schedule(), now);
            return task.withUpdatedAt(now);
        });
    }

    @Override
    public boolean delete(TaskId id) {
        return tx.write(c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM tasks WHERE id = ?")) {
                ps.setLong(1, id.value());
                return ps.executeUpdate() > 0;
            }
        });
    }

    @Override
    public Optional<Task> findById(TaskId id) {
        return tx.read(c -> load(c, "t.id = ?1", ps -> ps.setLong(1, id.value())).stream().findFirst());
    }

    @Override
    public List<Task> findAll(boolean includeArchived) {
        return tx.read(c -> load(c, includeArchived ? "1 = 1" : "t.archived = 0", ps -> { }));
    }

    @Override
    public List<Task> findScheduledBetween(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from " + from + " is after to " + to);
        }
        return tx.read(c -> load(c, SCHEDULED_BETWEEN, ps -> {
            Jdbc.setDate(ps, 1, from);
            Jdbc.setDate(ps, 2, to);
        }));
    }

    @FunctionalInterface
    private interface Binder {
        void bind(PreparedStatement ps) throws SQLException;
    }

    /** {@code where} is always one of this class's constants; values are bound through {@code binder}. */
    private static List<Task> load(Connection c, String where, Binder binder) throws SQLException {
        Map<Long, Map<LocalDate, OccurrenceOverride>> overrides = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement(SELECT_OVERRIDES.formatted(where))) {
            binder.bind(ps);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    OccurrenceOverride override = mapOverride(rs);
                    overrides.computeIfAbsent(rs.getLong("task_id"), k -> new HashMap<>())
                            .put(override.originalDate(), override);
                }
            }
        }

        List<Task> tasks = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(SELECT_TASKS + " WHERE " + where + ORDER)) {
            binder.bind(ps);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long id = rs.getLong("id");
                    tasks.add(mapTask(rs, overrides.getOrDefault(id, Map.of())));
                }
            }
        }
        return tasks;
    }

    private static Task mapTask(ResultSet rs, Map<LocalDate, OccurrenceOverride> overrides) throws SQLException {
        Long categoryId = Jdbc.getLong(rs, "category_id");
        Schedule schedule = new Schedule(
                Jdbc.getDate(rs, "start_date"),
                Jdbc.getTime(rs, "start_time"),
                mapRecurrence(rs),
                overrides);
        return new Task(
                TaskId.of(rs.getLong("id")),
                categoryId == null ? null : CategoryId.of(categoryId),
                rs.getString("title"),
                Jdbc.getText(rs, "notes"),
                schedule,
                Jdbc.getMinutes(rs, "planned_minutes"),
                rs.getInt("sort_order"),
                rs.getInt("archived") != 0,
                Jdbc.getInstant(rs, "created_at"),
                Jdbc.getInstant(rs, "updated_at"));
    }

    private static Recurrence mapRecurrence(ResultSet rs) throws SQLException {
        String frequency = rs.getString("frequency");
        if (frequency == null) {
            return Recurrence.NONE;
        }
        int interval = rs.getInt("interval_count");
        LocalDate until = Jdbc.getDate(rs, "until_date");
        Integer count = Jdbc.getInteger(rs, "occurrence_count");
        RecurrenceEnd end = until != null ? RecurrenceEnd.until(until)
                : count != null ? RecurrenceEnd.count(count)
                : RecurrenceEnd.NEVER;
        return switch (frequency) {
            case "DAILY" -> new Recurrence.Daily(interval, end);
            case "WEEKLY" -> new Recurrence.Weekly(interval, WeekdayMask.fromMask(rs.getInt("weekdays")), end);
            case "MONTHLY" -> new Recurrence.MonthlyByDay(interval, rs.getInt("month_day"), end);
            default -> throw new DataAccessException("Unknown recurrence frequency " + frequency);
        };
    }

    private static OccurrenceOverride mapOverride(ResultSet rs) throws SQLException {
        LocalDate original = Jdbc.getDate(rs, "original_date");
        String kind = rs.getString("kind");
        return switch (kind) {
            case "SKIP" -> OccurrenceOverride.skip(original);
            case "MOVE" -> OccurrenceOverride.move(original, Jdbc.getDate(rs, "new_date"),
                    Jdbc.getTime(rs, "new_start_time"));
            default -> throw new DataAccessException("Unknown override kind " + kind);
        };
    }

    private static long insertRow(Connection c, Long id, Task task) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO tasks (id, category_id, title, notes, start_date, start_time, planned_minutes,
                                   sort_order, archived, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id""")) {
            if (id == null) {
                ps.setNull(1, Types.INTEGER);
            } else {
                ps.setLong(1, id);
            }
            setCategory(ps, 2, task.categoryId());
            ps.setString(3, task.title());
            Jdbc.setText(ps, 4, task.notes());
            Jdbc.setDate(ps, 5, task.schedule().startDate());
            Jdbc.setTime(ps, 6, task.schedule().startTime());
            Jdbc.setMinutes(ps, 7, task.plannedDuration());
            ps.setInt(8, task.sortOrder());
            Jdbc.setBoolean(ps, 9, task.archived());
            Jdbc.setInstant(ps, 10, task.createdAt());
            Jdbc.setInstant(ps, 11, task.updatedAt());
            return Jdbc.insertReturningId(ps);
        }
    }

    private static void setCategory(PreparedStatement ps, int index, CategoryId categoryId) throws SQLException {
        if (categoryId == null) {
            ps.setNull(index, Types.INTEGER);
        } else {
            ps.setLong(index, categoryId.value());
        }
    }

    private static void writeChildren(Connection c, TaskId taskId, Schedule schedule, Instant now) throws SQLException {
        writeRule(c, taskId, schedule.recurrence());
        writeOverrides(c, taskId, schedule.overrides(), now);
    }

    private record RuleRow(String frequency, int interval, Integer weekdays, Integer monthDay) {
    }

    private static void writeRule(Connection c, TaskId taskId, Recurrence recurrence) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM recurrence_rules WHERE task_id = ?")) {
            ps.setLong(1, taskId.value());
            ps.executeUpdate();
        }
        RuleRow row = switch (recurrence) {
            case Recurrence.None none -> null;
            case Recurrence.Daily d -> new RuleRow("DAILY", d.interval(), null, null);
            case Recurrence.Weekly w -> new RuleRow("WEEKLY", w.interval(), WeekdayMask.toMask(w.days()), null);
            case Recurrence.MonthlyByDay m -> new RuleRow("MONTHLY", m.interval(), null, m.dayOfMonth());
        };
        if (row == null) {
            return;
        }
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO recurrence_rules (task_id, frequency, interval_count, weekdays, month_day, until_date, occurrence_count)
                VALUES (?, ?, ?, ?, ?, ?, ?)""")) {
            ps.setLong(1, taskId.value());
            ps.setString(2, row.frequency());
            ps.setInt(3, row.interval());
            Jdbc.setInteger(ps, 4, row.weekdays());
            Jdbc.setInteger(ps, 5, row.monthDay());
            Jdbc.setDate(ps, 6, recurrence.end() instanceof RecurrenceEnd.Until u ? u.date() : null);
            Jdbc.setInteger(ps, 7, recurrence.end() instanceof RecurrenceEnd.Count n ? n.occurrences() : null);
            ps.executeUpdate();
        }
    }

    /** Upserts so untouched overrides keep their original {@code created_at}. */
    private static void writeOverrides(Connection c, TaskId taskId, Map<LocalDate, OccurrenceOverride> overrides,
                                       Instant now) throws SQLException {
        Set<LocalDate> stale = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT original_date FROM occurrence_overrides WHERE task_id = ?")) {
            ps.setLong(1, taskId.value());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    stale.add(Jdbc.getDate(rs, "original_date"));
                }
            }
        }
        stale.removeAll(overrides.keySet());

        if (!stale.isEmpty()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM occurrence_overrides WHERE task_id = ? AND original_date = ?")) {
                for (LocalDate date : stale) {
                    ps.setLong(1, taskId.value());
                    Jdbc.setDate(ps, 2, date);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        }

        if (!overrides.isEmpty()) {
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO occurrence_overrides (task_id, original_date, kind, new_date, new_start_time, created_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    ON CONFLICT (task_id, original_date) DO UPDATE SET
                        kind = excluded.kind, new_date = excluded.new_date, new_start_time = excluded.new_start_time""")) {
                for (OccurrenceOverride override : overrides.values()) {
                    ps.setLong(1, taskId.value());
                    Jdbc.setDate(ps, 2, override.originalDate());
                    switch (override) {
                        case OccurrenceOverride.Skip skip -> {
                            ps.setString(3, "SKIP");
                            Jdbc.setDate(ps, 4, null);
                            Jdbc.setTime(ps, 5, null);
                        }
                        case OccurrenceOverride.Move move -> {
                            ps.setString(3, "MOVE");
                            Jdbc.setDate(ps, 4, move.newDate());
                            Jdbc.setTime(ps, 5, move.newStartTime());
                        }
                    }
                    Jdbc.setInstant(ps, 6, now);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        }
    }
}
