package app.service.settings;

import app.repository.SettingsRepository;
import app.repository.TransactionManager;
import app.service.EventBus;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SettingsService {

    private static final Logger log = LoggerFactory.getLogger(SettingsService.class);

    private final TransactionManager tx;
    private final SettingsRepository repository;
    private final EventBus bus;

    public SettingsService(TransactionManager tx, SettingsRepository repository, EventBus bus) {
        this.tx = Objects.requireNonNull(tx, "tx");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.bus = Objects.requireNonNull(bus, "bus");
    }

    /** The stored value, or the default when absent or unreadable (e.g. written by a newer version). */
    public <T> T get(Setting<T> setting) {
        return repository.find(setting.key()).map(raw -> {
            try {
                return setting.parser().apply(raw);
            } catch (RuntimeException e) {
                log.warn("Ignoring unreadable value {} for setting {}", raw, setting.key());
                return setting.defaultValue();
            }
        }).orElse(setting.defaultValue());
    }

    public <T> void set(Setting<T> setting, T value) {
        Objects.requireNonNull(value, "value");
        tx.runInTransaction(() -> {
            repository.put(setting.key(), setting.formatter().apply(value));
            tx.afterCommit(() -> bus.publish(new SettingChanged(setting.key())));
        });
    }
}
