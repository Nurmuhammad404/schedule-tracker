package app.service;

import java.time.Duration;
import java.time.LocalDate;

/** Planned and tracked time for one bucket {@code [start, end]} of a trend. */
public record TrendPoint(LocalDate start, LocalDate end, Duration planned, Duration tracked) {

    public enum Granularity { DAY, WEEK }
}
