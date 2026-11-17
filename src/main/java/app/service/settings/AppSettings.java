package app.service.settings;

/** Every persisted preference in one place. */
public final class AppSettings {

    public static final Setting<ThemePreference> THEME = Setting.ofEnum("appearance.theme", ThemePreference.SYSTEM);

    /** Planned minutes per day above which a day counts as overloaded. */
    public static final Setting<Integer> DAILY_LIMIT_MINUTES = Setting.ofInt("planning.dailyLimitMinutes", 8 * 60);

    public static final Setting<Boolean> REMINDERS_ENABLED = Setting.ofBoolean("notifications.reminders", true);

    /** How long before a timed task's start its reminder appears; 0 means at the start. */
    public static final Setting<Integer> REMINDER_LEAD_MINUTES = Setting.ofInt("notifications.reminderLeadMinutes", 5);

    public static final Setting<Boolean> OVERLOAD_WARNINGS = Setting.ofBoolean("notifications.overload", true);

    private AppSettings() {
    }
}
