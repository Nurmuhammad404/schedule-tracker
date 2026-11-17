package app.ui.theme;

import app.service.settings.ThemePreference;

/** The resolved look applied to every window. */
public enum Theme {
    LIGHT("theme-light"), DARK("theme-dark");

    private final String styleClass;

    Theme(String styleClass) {
        this.styleClass = styleClass;
    }

    public String styleClass() {
        return styleClass;
    }

    public static Theme resolve(ThemePreference preference, Theme system) {
        return switch (preference) {
            case SYSTEM -> system;
            case LIGHT -> LIGHT;
            case DARK -> DARK;
        };
    }
}
