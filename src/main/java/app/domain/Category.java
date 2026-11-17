package app.domain;

import java.time.Instant;
import java.util.Objects;

public record Category(
        CategoryId id,
        String name,
        String color,
        int sortOrder,
        boolean archived,
        Instant createdAt,
        Instant updatedAt) {

    public Category {
        Objects.requireNonNull(id, "id");
        name = Checks.requireText(name, "name");
        color = Checks.requireColor(color);
        createdAt = Checks.millis(createdAt, "createdAt");
        updatedAt = Checks.millis(updatedAt, "updatedAt");
    }

    public Category withUpdatedAt(Instant instant) {
        return new Category(id, name, color, sortOrder, archived, createdAt, instant);
    }
}
