package app.service;

import java.time.Duration;
import java.time.LocalDate;

/** A day planned beyond the daily limit. */
public record Overload(LocalDate date, Duration planned, Duration limit) {

    public Duration excess() {
        return planned.minus(limit);
    }
}
