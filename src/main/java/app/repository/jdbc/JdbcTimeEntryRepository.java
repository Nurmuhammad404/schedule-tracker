package app.repository.jdbc;

import app.domain.TaskId;
import app.domain.TimeEntry;
import app.domain.TimeEntryDraft;
import app.domain.TimeEntryId;
import app.repository.EntityNotFoundException;
import app.repository.TimeEntryRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class JdbcTimeEntryRepository implements TimeEntryRepository {

    private static final String SELECT =
            "SELECT id, task_id, started_at, ended_at, note, created_at, updated_at FROM time_entries";

    private final JdbcTransactionManager tx;
    private final Clock clock;

    public JdbcTimeEntryRepository(JdbcTransactionManager tx, Clock clock) {
        this.tx = Objects.requireNonNull(tx, "tx");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public TimeEntry create(TimeEntryDraft draft) {
        Instant now = clock.instant();
        return tx.write(c -> {
            // The placeholder id is never written: insertRow binds NULL so SQLite assigns the real one.
            TimeEntry unsaved = draft.toTimeEntry(TimeEntryId.of(Long.MAX_VALUE), now);
            return draft.toTimeEntry(TimeEntryId.of(insertRow(c, null, unsaved)), now);
        });
    }

    @Override
    public void insert(TimeEntry entry) {
        tx.write(c -> insertRow(c, entry.id().value(), entry));
    }

    @Override
    public TimeEntry update(TimeEntry entry) {
        Instant now = clock.instant();
        return tx.write(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    UPDATE time_entries SET task_id = ?, started_at = ?, ended_at = ?, note = ?, updated_at = ?
                    WHERE id = ?""")) {
                ps.setLong(1, entry.taskId().value());
                Jdbc.setInstant(ps, 2, entry.startedAt());
                Jdbc.setInstant(ps, 3, entry.endedAt());
                Jdbc.setText(ps, 4, entry.note());
                Jdbc.setInstant(ps, 5, now);
                ps.setLong(6, entry.id().value());
                if (ps.executeUpdate() == 0) {
                    throw new EntityNotFoundException("TimeEntry", entry.id().value());
                }
            }
            return entry.withUpdatedAt(now);
        });
    }

    @Override
    public boolean delete(TimeEntryId id) {
        return tx.write(c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM time_entries WHERE id = ?")) {
                ps.setLong(1, id.value());
                return ps.executeUpdate() > 0;
            }
        });
    }

    @Override
    public Optional<TimeEntry> findById(TimeEntryId id) {
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT + " WHERE id = ?")) {
                ps.setLong(1, id.value());
                return map(ps).stream().findFirst();
            }
        });
    }

    @Override
    public List<TimeEntry> findRunning() {
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT + " WHERE ended_at IS NULL ORDER BY started_at, id")) {
                return map(ps);
            }
        });
    }

    @Override
    public List<TimeEntry> findOverlapping(Instant from, Instant to) {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from " + from + " is after to " + to);
        }
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT
                    + " WHERE started_at < ? AND (ended_at IS NULL OR ended_at > ?) ORDER BY started_at, id")) {
                Jdbc.setInstant(ps, 1, to);
                Jdbc.setInstant(ps, 2, from);
                return map(ps);
            }
        });
    }

    @Override
    public List<TimeEntry> findByTask(TaskId taskId) {
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT + " WHERE task_id = ? ORDER BY started_at, id")) {
                ps.setLong(1, taskId.value());
                return map(ps);
            }
        });
    }

    @Override
    public List<TimeEntry> findAll() {
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT + " ORDER BY started_at, id")) {
                return map(ps);
            }
        });
    }

    private static long insertRow(Connection c, Long id, TimeEntry entry) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO time_entries (id, task_id, started_at, ended_at, note, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id""")) {
            if (id == null) {
                ps.setNull(1, Types.INTEGER);
            } else {
                ps.setLong(1, id);
            }
            ps.setLong(2, entry.taskId().value());
            Jdbc.setInstant(ps, 3, entry.startedAt());
            Jdbc.setInstant(ps, 4, entry.endedAt());
            Jdbc.setText(ps, 5, entry.note());
            Jdbc.setInstant(ps, 6, entry.createdAt());
            Jdbc.setInstant(ps, 7, entry.updatedAt());
            return Jdbc.insertReturningId(ps);
        }
    }

    private static List<TimeEntry> map(PreparedStatement ps) throws SQLException {
        List<TimeEntry> result = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new TimeEntry(
                        TimeEntryId.of(rs.getLong("id")),
                        TaskId.of(rs.getLong("task_id")),
                        Jdbc.getInstant(rs, "started_at"),
                        Jdbc.getInstant(rs, "ended_at"),
                        Jdbc.getText(rs, "note"),
                        Jdbc.getInstant(rs, "created_at"),
                        Jdbc.getInstant(rs, "updated_at")));
            }
        }
        return result;
    }
}
