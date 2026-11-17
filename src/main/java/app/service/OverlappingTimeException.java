package app.service;

import app.domain.TimeEntry;

/** A time entry would overlap another one; tracked totals would double count. */
public class OverlappingTimeException extends IllegalArgumentException {

    private final transient TimeEntry conflict;

    public OverlappingTimeException(TimeEntry conflict) {
        super("This overlaps another time entry.");
        this.conflict = conflict;
    }

    public TimeEntry conflict() {
        return conflict;
    }
}
