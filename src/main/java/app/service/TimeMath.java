package app.service;

import app.domain.TimeEntry;
import java.time.Duration;
import java.time.Instant;

final class TimeMath {

    private TimeMath() {
    }

    /** Portion of {@code entry} inside {@code [from, to)}; a running entry counts up to {@code now}. */
    static Duration overlap(TimeEntry entry, Instant from, Instant to, Instant now) {
        Instant end = entry.endedAt() != null ? entry.endedAt() : now;
        Instant start = entry.startedAt().isAfter(from) ? entry.startedAt() : from;
        Instant finish = end.isBefore(to) ? end : to;
        return finish.isAfter(start) ? Duration.between(start, finish) : Duration.ZERO;
    }
}
