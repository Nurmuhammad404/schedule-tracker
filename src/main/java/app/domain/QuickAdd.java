package app.domain;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The result of parsing a quick-add line: a title plus whatever scheduling details were recognized.
 *
 * @param startTime       null when no time was given
 * @param plannedDuration null when no duration was given
 * @param categoryName    the {@code #tag} without the hash, or null
 * @param tokens          recognized fragments in input order, for previewing what was understood
 */
public record QuickAdd(
        String title,
        LocalDate date,
        LocalTime startTime,
        Duration plannedDuration,
        Recurrence recurrence,
        String categoryName,
        List<Token> tokens) {

    public enum Kind { REPEAT, END, TIME, DURATION, DATE, CATEGORY }

    /** @param text the fragment as typed */
    public record Token(Kind kind, String text) {
    }

    public QuickAdd {
        title = Checks.requireText(title, "title");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(recurrence, "recurrence");
        tokens = List.copyOf(tokens);
    }

    public Schedule schedule() {
        return new Schedule(date, startTime, recurrence, Map.of());
    }
}
