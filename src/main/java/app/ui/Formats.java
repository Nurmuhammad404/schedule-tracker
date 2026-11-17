package app.ui;

import app.domain.Recurrence;
import app.domain.RecurrenceEnd;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.format.TextStyle;
import java.util.EnumSet;
import java.util.Locale;
import java.util.stream.Collectors;

/** Display formatting. Locale-aware where macOS users expect it (times, weekday and month names). */
public final class Formats {

    private static final String NONE = "—";

    private Formats() {
    }

    /** "1h 30m", "45m", "2h"; an em dash for zero or null. */
    public static String duration(Duration duration) {
        return app.domain.DurationText.format(duration);
    }

    public static String time(LocalTime time, Locale locale) {
        return DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(time);
    }

    public static String time(LocalTime time) {
        return time(time, Locale.getDefault(Locale.Category.FORMAT));
    }

    /** "Tuesday, March 3". */
    public static String longDate(LocalDate date, Locale locale) {
        return DateTimeFormatter.ofPattern("EEEE, MMMM d", locale).format(date);
    }

    public static String longDate(LocalDate date) {
        return longDate(date, Locale.getDefault(Locale.Category.FORMAT));
    }

    /** "Mar 2 – 8, 2026", "Mar 30 – Apr 5, 2026", "Dec 28, 2026 – Jan 3, 2027". */
    public static String dateRange(LocalDate start, LocalDate end, Locale locale) {
        DateTimeFormatter monthDay = DateTimeFormatter.ofPattern("MMM d", locale);
        DateTimeFormatter day = DateTimeFormatter.ofPattern("d", locale);
        DateTimeFormatter full = DateTimeFormatter.ofPattern("MMM d, yyyy", locale);
        if (start.getYear() != end.getYear()) {
            return full.format(start) + " – " + full.format(end);
        }
        String endText = start.getMonth() == end.getMonth() ? day.format(end) : monthDay.format(end);
        return monthDay.format(start) + " – " + endText + ", " + end.getYear();
    }

    public static String dateRange(LocalDate start, LocalDate end) {
        return dateRange(start, end, Locale.getDefault(Locale.Category.FORMAT));
    }

    /** "Mon 2". */
    public static String shortDay(LocalDate date, Locale locale) {
        return DateTimeFormatter.ofPattern("EEE d", locale).format(date);
    }

    public static String shortDay(LocalDate date) {
        return shortDay(date, Locale.getDefault(Locale.Category.FORMAT));
    }

    /** Stopwatch style: "4:05" under an hour, "1:02:03" from an hour on. */
    public static String elapsed(Duration duration) {
        long seconds = Math.max(0, duration.toSeconds());
        long hours = seconds / 3600;
        long minutes = seconds % 3600 / 60;
        long rest = seconds % 60;
        return hours > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, rest)
                : String.format(Locale.ROOT, "%d:%02d", minutes, rest);
    }

    /** "Tue, Mar 3", with the year when it differs from {@code today}'s. */
    public static String shortDate(LocalDate date, LocalDate today, Locale locale) {
        String pattern = date.getYear() == today.getYear() ? "EEE, MMM d" : "EEE, MMM d, yyyy";
        return DateTimeFormatter.ofPattern(pattern, locale).format(date);
    }

    public static String shortDate(LocalDate date, LocalDate today) {
        return shortDate(date, today, Locale.getDefault(Locale.Category.FORMAT));
    }

    /** "Daily", "Every 2 weeks on Tue, Thu", "Weekdays", "Monthly on the 15th, until Mar 31". */
    public static String recurrence(Recurrence recurrence, Locale locale) {
        String rule = switch (recurrence) {
            case Recurrence.None none -> "Does not repeat";
            case Recurrence.Daily d -> d.interval() == 1 ? "Daily" : "Every " + d.interval() + " days";
            case Recurrence.Weekly w -> weekly(w, locale);
            case Recurrence.MonthlyByDay m -> (m.interval() == 1 ? "Monthly" : "Every " + m.interval() + " months")
                    + " on the " + ordinal(m.dayOfMonth());
        };
        return rule + switch (recurrence.end()) {
            case RecurrenceEnd.Never never -> "";
            case RecurrenceEnd.Until until -> ", until " + DateTimeFormatter.ofPattern("MMM d, yyyy", locale).format(until.date());
            case RecurrenceEnd.Count count -> count.occurrences() == 1 ? ", once" : ", " + count.occurrences() + " times";
        };
    }

    public static String recurrence(Recurrence recurrence) {
        return recurrence(recurrence, Locale.getDefault(Locale.Category.FORMAT));
    }

    private static String weekly(Recurrence.Weekly weekly, Locale locale) {
        if (weekly.interval() == 1 && weekly.days().equals(EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY))) {
            return "Weekdays";
        }
        if (weekly.interval() == 1 && weekly.days().equals(EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY))) {
            return "Weekends";
        }
        String days = weekly.orderedDays().stream()
                .map(d -> d.getDisplayName(TextStyle.SHORT, locale))
                .collect(Collectors.joining(", "));
        return (weekly.interval() == 1 ? "Every " : "Every " + weekly.interval() + " weeks on ") + days;
    }

    private static String ordinal(int day) {
        String suffix = day % 100 >= 11 && day % 100 <= 13 ? "th" : switch (day % 10) {
            case 1 -> "st";
            case 2 -> "nd";
            case 3 -> "rd";
            default -> "th";
        };
        return day + suffix;
    }
}
