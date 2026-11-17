package app.repository;

import java.util.Map;
import java.util.Optional;

public interface SettingsRepository {

    Optional<String> find(String key);

    /** Inserts or replaces. */
    void put(String key, String value);

    Map<String, String> findAll();
}
