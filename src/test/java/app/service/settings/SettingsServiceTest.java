package app.service.settings;

import static org.assertj.core.api.Assertions.assertThat;

import app.repository.SettingsRepository;
import app.service.EventBus;
import app.service.FakeTransactionManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SettingsServiceTest {

    private final Map<String, String> stored = new HashMap<>();
    private final FakeTransactionManager tx = new FakeTransactionManager();
    private final EventBus bus = new EventBus();
    private final SettingsService settings = new SettingsService(tx, new SettingsRepository() {
        @Override
        public Optional<String> find(String key) {
            return Optional.ofNullable(stored.get(key));
        }

        @Override
        public void put(String key, String value) {
            stored.put(key, value);
        }

        @Override
        public Map<String, String> findAll() {
            return Map.copyOf(stored);
        }
    }, bus);

    @Test
    void returnsDefaultUntilSetThenTheStoredValue() {
        assertThat(settings.get(AppSettings.THEME)).isEqualTo(ThemePreference.SYSTEM);

        settings.set(AppSettings.THEME, ThemePreference.DARK);

        assertThat(settings.get(AppSettings.THEME)).isEqualTo(ThemePreference.DARK);
    }

    @Test
    void unreadableStoredValueFallsBackToDefault() {
        stored.put("appearance.theme", "SEPIA");

        assertThat(settings.get(AppSettings.THEME)).isEqualTo(ThemePreference.SYSTEM);
    }

    @Test
    void publishesAfterCommit() {
        List<Boolean> insideTransaction = new ArrayList<>();
        bus.subscribe(SettingChanged.class, e -> insideTransaction.add(tx.active()));

        settings.set(AppSettings.THEME, ThemePreference.LIGHT);

        assertThat(insideTransaction).containsExactly(false);
    }

    @Test
    void typedCodecsRoundTrip() {
        Setting<Integer> limit = Setting.ofInt("limit", 480);
        Setting<Boolean> flag = Setting.ofBoolean("flag", false);

        settings.set(limit, 600);
        settings.set(flag, true);

        assertThat(settings.get(limit)).isEqualTo(600);
        assertThat(settings.get(flag)).isTrue();
    }
}
