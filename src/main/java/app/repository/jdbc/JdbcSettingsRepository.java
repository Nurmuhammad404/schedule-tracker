package app.repository.jdbc;

import app.repository.SettingsRepository;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class JdbcSettingsRepository implements SettingsRepository {

    private final JdbcTransactionManager tx;
    private final Clock clock;

    public JdbcSettingsRepository(JdbcTransactionManager tx, Clock clock) {
        this.tx = Objects.requireNonNull(tx, "tx");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Optional<String> find(String key) {
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT value FROM settings WHERE key = ?")) {
                ps.setString(1, key);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
                }
            }
        });
    }

    @Override
    public void put(String key, String value) {
        tx.write(c -> {
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO settings (key, value, updated_at) VALUES (?, ?, ?)
                    ON CONFLICT (key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at""")) {
                ps.setString(1, key);
                ps.setString(2, value);
                Jdbc.setInstant(ps, 3, clock.instant());
                return ps.executeUpdate();
            }
        });
    }

    @Override
    public Map<String, String> findAll() {
        return tx.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT key, value FROM settings ORDER BY key");
                 ResultSet rs = ps.executeQuery()) {
                Map<String, String> all = new LinkedHashMap<>();
                while (rs.next()) {
                    all.put(rs.getString(1), rs.getString(2));
                }
                return all;
            }
        });
    }
}
