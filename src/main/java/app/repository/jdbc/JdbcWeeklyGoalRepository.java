package app.repository.jdbc;

import app.domain.CategoryId;
import app.domain.WeeklyGoal;
import app.repository.WeeklyGoalRepository;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class JdbcWeeklyGoalRepository implements WeeklyGoalRepository {

    private static final String SELECT = "SELECT category_id, target_minutes FROM weekly_goals";

    private final JdbcTransactionManager tx;
    private final Clock clock;

    public JdbcWeeklyGoalRepository(JdbcTransactionManager tx, Clock clock) {
        this.tx = Objects.requireNonNull(tx, "tx");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Optional<WeeklyGoal> find(CategoryId categoryId) {
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT + " WHERE category_id = ?")) {
                ps.setLong(1, categoryId.value());
                return map(ps).stream().findFirst();
            }
        });
    }

    @Override
    public List<WeeklyGoal> findAll() {
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT + " ORDER BY category_id")) {
                return map(ps);
            }
        });
    }

    @Override
    public void put(WeeklyGoal goal) {
        tx.write(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO weekly_goals (category_id, target_minutes, updated_at) VALUES (?, ?, ?)
                    ON CONFLICT (category_id) DO UPDATE SET target_minutes = excluded.target_minutes,
                                                            updated_at = excluded.updated_at""")) {
                ps.setLong(1, goal.categoryId().value());
                ps.setLong(2, goal.target().toMinutes());
                Jdbc.setInstant(ps, 3, clock.instant());
                return ps.executeUpdate();
            }
        });
    }

    @Override
    public boolean delete(CategoryId categoryId) {
        return tx.write(c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM weekly_goals WHERE category_id = ?")) {
                ps.setLong(1, categoryId.value());
                return ps.executeUpdate() > 0;
            }
        });
    }

    private static List<WeeklyGoal> map(PreparedStatement ps) throws SQLException {
        List<WeeklyGoal> goals = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                goals.add(new WeeklyGoal(CategoryId.of(rs.getLong(1)), Duration.ofMinutes(rs.getLong(2))));
            }
        }
        return goals;
    }
}
