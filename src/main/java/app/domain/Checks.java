package app.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

final class Checks {

    static final Duration MAX_PLANNED_DURATION = Duration.ofHours(24);
    private static final Pattern HEX_COLOR = Pattern.compile("#[0-9A-F]{6}");

    private Checks() {
    }

    static String requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        String stripped = value.strip();
        if (stripped.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return stripped;
    }

    static String textOrEmpty(String value) {
        return value == null ? "" : value.strip();
    }

    static int requireRange(int value, int min, int max, String field) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(field + " must be in [" + min + ", " + max + "] but was " + value);
        }
        return value;
    }

    // Storage keeps epoch millis; truncating here keeps entities equal across a save/load round trip.
    static Instant millis(Instant value, String field) {
        return Objects.requireNonNull(value, field).truncatedTo(ChronoUnit.MILLIS);
    }

    static Instant millisOrNull(Instant value) {
        return value == null ? null : value.truncatedTo(ChronoUnit.MILLIS);
    }

    static LocalTime wholeMinutesOrNull(LocalTime value, String field) {
        if (value != null && (value.getSecond() != 0 || value.getNano() != 0)) {
            throw new IllegalArgumentException(field + " must be a whole minute but was " + value);
        }
        return value;
    }

    static String requireColor(String value) {
        String color = Objects.requireNonNull(value, "color").strip().toUpperCase(Locale.ROOT);
        if (!HEX_COLOR.matcher(color).matches()) {
            throw new IllegalArgumentException("color must be #RRGGBB but was " + value);
        }
        return color;
    }

    /** Null means unplanned; otherwise whole minutes in (0, 24h]. */
    static Duration plannedDurationOrNull(Duration value) {
        if (value == null) {
            return null;
        }
        if (value.isZero() || value.isNegative() || value.compareTo(MAX_PLANNED_DURATION) > 0) {
            throw new IllegalArgumentException("plannedDuration must be in (0, 24h] but was " + value);
        }
        if (value.toSecondsPart() != 0 || value.toNanosPart() != 0) {
            throw new IllegalArgumentException("plannedDuration must be whole minutes but was " + value);
        }
        return value;
    }
}
