package app.service;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Decides which timed occurrences are due for a reminder. Pure: callers supply time and history. */
public final class Reminders {

    /** A reminder is still worth showing this long after the start (e.g. the app was just launched). */
    static final Duration GRACE = Duration.ofMinutes(5);

    /** @param key identifies the occurrence and its time, so a moved occurrence is reminded again */
    public record Reminder(String key, String title, String message) {
    }

    private Reminders() {
    }

    public static List<Reminder> due(List<AgendaItem> items, ZoneId zone, Instant now, Duration lead, Set<String> sent,
                                     Locale locale) {
        DateTimeFormatter time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale);
        List<Reminder> due = new ArrayList<>();
        for (AgendaItem item : items) {
            if (item.completed() || item.occurrence().isAllDay()) {
                continue;
            }
            ZonedDateTime start = item.occurrence().start(zone).orElseThrow();
            Instant startInstant = start.toInstant();
            if (now.isBefore(startInstant.minus(lead)) || !now.isBefore(startInstant.plus(GRACE))) {
                continue;
            }
            String key = key(item, start);
            if (sent.contains(key)) {
                continue;
            }
            String when = now.isBefore(startInstant) ? "Starts at " : "Started at ";
            String planned = item.occurrence().plannedDuration() == null ? ""
                    : " · " + app.domain.DurationText.format(item.occurrence().plannedDuration()) + " planned";
            due.add(new Reminder(key, item.task().title(), when + time.format(start) + planned));
        }
        return due;
    }

    static String key(AgendaItem item, ZonedDateTime start) {
        return item.task().id().value() + "/" + item.occurrence().originalDate() + "@" + start.toLocalDateTime();
    }
}
