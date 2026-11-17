package app.service.settings;

/** Published after a setting is committed. */
public record SettingChanged(String key) {
}
