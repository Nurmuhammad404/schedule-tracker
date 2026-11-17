package app.repository.jdbc;

import app.domain.Completion;
import app.domain.TaskId;
import app.repository.CompletionRepository;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class JdbcCompletionRepository implements CompletionRepository {

    private static final String SELECT = "SELECT task_id, occurrence_date, completed_at FROM completions";

    private final JdbcTransactionManager tx;

    public JdbcCompletionRepository(JdbcTransactionManager tx) {
        this.tx = Objects.requireNonNull(tx, "tx");
    }

    @Override
    public void insert(Completion completion) {
        tx.write(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO completions (task_id, occurrence_date, completed_at) VALUES (?, ?, ?)")) {
                ps.setLong(1, completion.taskId().value());
                Jdbc.setDate(ps, 2, completion.occurrenceDate());
                Jdbc.setInstant(ps, 3, completion.completedAt());
                return ps.executeUpdate();
            }
        });
    }

    @Override
    public boolean delete(TaskId taskId, LocalDate occurrenceDate) {
        return tx.write(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM completions WHERE task_id = ? AND occurrence_date = ?")) {
                ps.setLong(1, taskId.value());
                Jdbc.setDate(ps, 2, occurrenceDate);
                return ps.executeUpdate() > 0;
            }
        });
    }

    @Override
    public Optional<Completion> find(TaskId taskId, LocalDate occurrenceDate) {
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT + " WHERE task_id = ? AND occurrence_date = ?")) {
                ps.setLong(1, taskId.value());
                Jdbc.setDate(ps, 2, occurrenceDate);
                return map(ps).stream().findFirst();
            }
        });
    }

    @Override
    public List<Completion> findBetween(LocalDate from, LocalDate to) {
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    SELECT + " WHERE occurrence_date BETWEEN ? AND ? ORDER BY occurrence_date, task_id")) {
                Jdbc.setDate(ps, 1, from);
                Jdbc.setDate(ps, 2, to);
                return map(ps);
            }
        });
    }

    @Override
    public List<Completion> findByTask(TaskId taskId) {
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT + " WHERE task_id = ? ORDER BY occurrence_date")) {
                ps.setLong(1, taskId.value());
                return map(ps);
            }
        });
    }

    @Override
    public List<Completion> findAll() {
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT + " ORDER BY task_id, occurrence_date")) {
                return map(ps);
            }
        });
    }

    private static List<Completion> map(PreparedStatement ps) throws SQLException {
        List<Completion> result = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new Completion(
                        TaskId.of(rs.getLong("task_id")),
                        Jdbc.getDate(rs, "occurrence_date"),
                        Jdbc.getInstant(rs, "completed_at")));
            }
        }
        return result;
    }
}
