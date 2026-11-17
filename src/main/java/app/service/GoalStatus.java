package app.service;

import java.time.Duration;
import java.time.Instant;

/**
 * Where a weekly goal stands. Pace is linear over the week's real duration (167 or 169 hours in
 * DST weeks), so "expected" is target × elapsed fraction.
 */
public enum GoalStatus {
    ACHIEVED, ON_TRACK, BEHIND, AT_RISK, MISSED;

    /** Needing more than this multiple of the even pace for the rest of the week counts as at risk. */
    static final double AT_RISK_PACE = 2.0;

    public static GoalStatus evaluate(Duration target, Duration tracked, Instant weekStart, Instant weekEnd, Instant now) {
        if (tracked.compareTo(target) >= 0) {
            return ACHIEVED;
        }
        if (!now.isBefore(weekEnd)) {
            return MISSED;
        }
        double elapsed = elapsedFraction(weekStart, weekEnd, now);
        if (tracked.toSeconds() >= target.toSeconds() * elapsed) {
            return ON_TRACK;
        }
        double remainingShare = (double) target.minus(tracked).toSeconds() / target.toSeconds();
        double requiredPace = remainingShare / (1 - elapsed);
        return requiredPace > AT_RISK_PACE ? AT_RISK : BEHIND;
    }

    static double elapsedFraction(Instant weekStart, Instant weekEnd, Instant now) {
        if (!now.isAfter(weekStart)) {
            return 0;
        }
        if (!now.isBefore(weekEnd)) {
            return 1;
        }
        return (double) Duration.between(weekStart, now).toSeconds() / Duration.between(weekStart, weekEnd).toSeconds();
    }
}
