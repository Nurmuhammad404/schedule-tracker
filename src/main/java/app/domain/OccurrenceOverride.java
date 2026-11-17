package app.domain;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Objects;

/** A change to a single occurrence, identified by the date the recurrence rule generated. */
public sealed interface OccurrenceOverride {

    LocalDate originalDate();

    record Skip(LocalDate originalDate) implements OccurrenceOverride {
        public Skip {
            Objects.requireNonNull(originalDate, "originalDate");
        }
    }

    /** @param newStartTime null keeps the series' start time */
    record Move(LocalDate originalDate, LocalDate newDate, LocalTime newStartTime) implements OccurrenceOverride {
        public Move {
            Objects.requireNonNull(originalDate, "originalDate");
            Objects.requireNonNull(newDate, "newDate");
            Checks.wholeMinutesOrNull(newStartTime, "newStartTime");
            if (newDate.equals(originalDate) && newStartTime == null) {
                throw new IllegalArgumentException("Move of " + originalDate + " changes nothing");
            }
        }
    }

    static Skip skip(LocalDate originalDate) {
        return new Skip(originalDate);
    }

    static Move move(LocalDate originalDate, LocalDate newDate) {
        return new Move(originalDate, newDate, null);
    }

    static Move move(LocalDate originalDate, LocalDate newDate, LocalTime newStartTime) {
        return new Move(originalDate, newDate, newStartTime);
    }
}
