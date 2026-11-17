package app.service;

import app.service.settings.AppSettings;
import app.service.settings.SettingsService;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reminders before timed tasks and a once-a-day warning when today is planned beyond the daily limit.
 * Driven by {@link #tick()} from a periodic background job. What was already sent is remembered in
 * memory only, so a reminder can repeat if the app restarts within its grace window.
 */
public final class NotificationService {

    private final TaskService tasks;
    private final StatsService stats;
    private final SettingsService settings;
    private final Notifier notifier;
    private final Clock clock;
    private final Set<String> sent = ConcurrentHashMap.newKeySet();
    private LocalDate overloadWarned;

    public NotificationService(TaskService tasks, StatsService stats, SettingsService settings, Notifier notifier,
                               Clock clock) {
        this.tasks = Objects.requireNonNull(tasks, "tasks");
        this.stats = Objects.requireNonNull(stats, "stats");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.notifier = Objects.requireNonNull(notifier, "notifier");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** @return the titles of notifications shown during this tick */
    public synchronized List<String> tick() {
        LocalDate today = LocalDate.now(clock);
        List<String> shown = new ArrayList<>();
        sent.removeIf(key -> !key.contains("/" + today) && !key.contains("/" + today.plusDays(1)));

        if (settings.get(AppSettings.REMINDERS_ENABLED)) {
            Duration lead = Duration.ofMinutes(Math.max(0, settings.get(AppSettings.REMINDER_LEAD_MINUTES)));
            // Tomorrow is included so a reminder for just after midnight can appear before it.
            List<AgendaItem> items = tasks.agenda(today, today.plusDays(1));
            for (Reminders.Reminder reminder : Reminders.due(items, clock.getZone(), clock.instant(), lead, sent,
                    Locale.getDefault(Locale.Category.FORMAT))) {
                notifier.show(reminder.title(), reminder.message());
                sent.add(reminder.key());
                shown.add(reminder.title());
            }
        }

        if (settings.get(AppSettings.OVERLOAD_WARNINGS) && !today.equals(overloadWarned)) {
            Duration limit = Duration.ofMinutes(settings.get(AppSettings.DAILY_LIMIT_MINUTES));
            Duration planned = stats.day(today).planned();
            if (planned.compareTo(limit) > 0) {
                String title = "Today is overloaded";
                notifier.show(title, app.domain.DurationText.format(planned) + " planned, "
                        + app.domain.DurationText.format(planned.minus(limit)) + " over your "
                        + app.domain.DurationText.format(limit) + " daily limit.");
                overloadWarned = today;
                shown.add(title);
            }
        }
        return shown;
    }
}
