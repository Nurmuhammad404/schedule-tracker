package app.service;

import app.domain.Category;
import java.time.Duration;

/** @param expected what an even pace would have tracked by now */
public record GoalProgress(Category category, Duration target, Duration tracked, Duration expected, GoalStatus status) {

    /** Tracked over target, capped at 1. */
    public double fraction() {
        return Math.min(1, (double) tracked.toSeconds() / target.toSeconds());
    }

    public double expectedFraction() {
        return Math.min(1, (double) expected.toSeconds() / target.toSeconds());
    }
}
