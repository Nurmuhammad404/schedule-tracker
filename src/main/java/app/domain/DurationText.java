package app.domain;

import java.time.Duration;

/** Compact durations for display: "1h 30m", "45m", "2h"; an em dash for nothing. */
public final class DurationText {

    private DurationText() {
    }

    public static String format(Duration duration) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            return "—";
        }
        long minutes = duration.toMinutes();
        long hours = minutes / 60;
        long rest = minutes % 60;
        if (hours == 0) {
            return rest + "m";
        }
        return rest == 0 ? hours + "h" : hours + "h " + rest + "m";
    }
}
