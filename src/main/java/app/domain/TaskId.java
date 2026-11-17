package app.domain;

public record TaskId(long value) {

    public TaskId {
        if (value <= 0) {
            throw new IllegalArgumentException("TaskId must be positive but was " + value);
        }
    }

    public static TaskId of(long value) {
        return new TaskId(value);
    }
}
