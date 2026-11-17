package app.domain;

public record CategoryId(long value) {

    public CategoryId {
        if (value <= 0) {
            throw new IllegalArgumentException("CategoryId must be positive but was " + value);
        }
    }

    public static CategoryId of(long value) {
        return new CategoryId(value);
    }
}
