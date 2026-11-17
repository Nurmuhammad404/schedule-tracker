package app.repository.jdbc;

import app.domain.Category;
import app.domain.CategoryDraft;
import app.domain.CategoryId;
import app.repository.CategoryRepository;
import app.repository.EntityNotFoundException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class JdbcCategoryRepository implements CategoryRepository {

    private static final String SELECT =
            "SELECT id, name, color, sort_order, archived, created_at, updated_at FROM categories";
    private static final String INSERT = """
            INSERT INTO categories (id, name, color, sort_order, archived, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id""";

    private final JdbcTransactionManager tx;
    private final Clock clock;

    public JdbcCategoryRepository(JdbcTransactionManager tx, Clock clock) {
        this.tx = Objects.requireNonNull(tx, "tx");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Category create(CategoryDraft draft) {
        Instant now = clock.instant();
        return tx.write(c -> {
            // The placeholder id is never written: insertRow binds NULL so SQLite assigns the real one.
            Category unsaved = draft.toCategory(CategoryId.of(Long.MAX_VALUE), now);
            long id = insertRow(c, null, unsaved);
            return draft.toCategory(CategoryId.of(id), now);
        });
    }

    @Override
    public void insert(Category category) {
        tx.write(c -> insertRow(c, category.id().value(), category));
    }

    @Override
    public Category update(Category category) {
        Instant now = clock.instant();
        return tx.write(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    UPDATE categories SET name = ?, color = ?, sort_order = ?, archived = ?, updated_at = ?
                    WHERE id = ?""")) {
                ps.setString(1, category.name());
                ps.setString(2, category.color());
                ps.setInt(3, category.sortOrder());
                Jdbc.setBoolean(ps, 4, category.archived());
                Jdbc.setInstant(ps, 5, now);
                ps.setLong(6, category.id().value());
                if (ps.executeUpdate() == 0) {
                    throw new EntityNotFoundException("Category", category.id().value());
                }
            }
            return category.withUpdatedAt(now);
        });
    }

    @Override
    public boolean delete(CategoryId id) {
        return tx.write(c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM categories WHERE id = ?")) {
                ps.setLong(1, id.value());
                return ps.executeUpdate() > 0;
            }
        });
    }

    @Override
    public Optional<Category> findById(CategoryId id) {
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT + " WHERE id = ?")) {
                ps.setLong(1, id.value());
                return map(ps).stream().findFirst();
            }
        });
    }

    @Override
    public List<Category> findAll(boolean includeArchived) {
        String where = includeArchived ? "" : " WHERE archived = 0";
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement(SELECT + where + " ORDER BY sort_order, name, id")) {
                return map(ps);
            }
        });
    }

    private static long insertRow(Connection c, Long id, Category category) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(INSERT)) {
            if (id == null) {
                ps.setNull(1, java.sql.Types.INTEGER);
            } else {
                ps.setLong(1, id);
            }
            ps.setString(2, category.name());
            ps.setString(3, category.color());
            ps.setInt(4, category.sortOrder());
            Jdbc.setBoolean(ps, 5, category.archived());
            Jdbc.setInstant(ps, 6, category.createdAt());
            Jdbc.setInstant(ps, 7, category.updatedAt());
            return Jdbc.insertReturningId(ps);
        }
    }

    private static List<Category> map(PreparedStatement ps) throws SQLException {
        List<Category> result = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new Category(
                        CategoryId.of(rs.getLong("id")),
                        rs.getString("name"),
                        rs.getString("color"),
                        rs.getInt("sort_order"),
                        rs.getInt("archived") != 0,
                        Jdbc.getInstant(rs, "created_at"),
                        Jdbc.getInstant(rs, "updated_at")));
            }
        }
        return result;
    }
}
