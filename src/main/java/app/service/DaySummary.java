package app.service;

import java.time.Duration;
import java.time.LocalDate;

/**
 * Plan versus reality for one day.
 *
 * @param planned   sum of planned durations of the day's occurrences
 * @param actual    tracked time within the day's bounds in the clock's zone
 * @param scheduled number of occurrences falling on the day
 * @param completed how many of those are completed
 */
public record DaySummary(LocalDate date, Duration planned, Duration actual, int scheduled, int completed) {

    public double completionRate() {
        return scheduled == 0 ? 0 : (double) completed / scheduled;
    }
}
