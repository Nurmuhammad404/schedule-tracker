package app.domain;

import java.time.LocalDate;
import java.util.Objects;

public sealed interface RecurrenceEnd {

    Never NEVER = new Never();

    record Never() implements RecurrenceEnd {
    }

    /** Last date (inclusive) on which the rule may generate an occurrence. */
    record Until(LocalDate date) implements RecurrenceEnd {
        public Until {
            Objects.requireNonNull(date, "date");
        }
    }

    /** Total occurrences in the series, counted from the start date. Skipped occurrences still count. */
    record Count(int occurrences) implements RecurrenceEnd {
        public Count {
            Checks.requireRange(occurrences, 1, Integer.MAX_VALUE, "occurrences");
        }
    }

    static RecurrenceEnd until(LocalDate date) {
        return new Until(date);
    }

    static RecurrenceEnd count(int occurrences) {
        return new Count(occurrences);
    }
}
