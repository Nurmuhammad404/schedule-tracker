package app.domain;

import java.time.Duration;
import java.util.Objects;

/** A target of tracked time per ISO week for one category, in whole minutes up to a full week. */
public record WeeklyGoal(CategoryId categoryId, Duration target) {

    public static final Duration MAX = Duration.ofDays(7);

    public WeeklyGoal {
        Objects.requireNonNull(categoryId, "categoryId");
        Objects.requireNonNull(target, "target");
        if (target.isZero() || target.isNegative() || target.compareTo(MAX) > 0) {
            throw new IllegalArgumentException("A weekly goal must be between 1 minute and 7 days.");
        }
        if (target.toSecondsPart() != 0 || target.toNanosPart() != 0) {
            throw new IllegalArgumentException("A weekly goal must be whole minutes.");
        }
    }
}
