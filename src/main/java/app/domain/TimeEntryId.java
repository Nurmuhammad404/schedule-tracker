package app.domain;

public record TimeEntryId(long value) {

    public TimeEntryId {
        if (value <= 0) {
            throw new IllegalArgumentException("TimeEntryId must be positive but was " + value);
        }
    }

    public static TimeEntryId of(long value) {
        return new TimeEntryId(value);
    }
}
