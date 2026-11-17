package app.ui.theme;

import static org.assertj.core.api.Assertions.assertThat;

import app.service.settings.ThemePreference;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ThemeTest {

    @ParameterizedTest
    @CsvSource({
            "SYSTEM, LIGHT, LIGHT", "SYSTEM, DARK, DARK",
            "LIGHT, DARK, LIGHT", "LIGHT, LIGHT, LIGHT",
            "DARK, LIGHT, DARK", "DARK, DARK, DARK"})
    void preferenceOverridesSystemUnlessSetToSystem(ThemePreference preference, Theme system, Theme expected) {
        assertThat(Theme.resolve(preference, system)).isEqualTo(expected);
    }
}
