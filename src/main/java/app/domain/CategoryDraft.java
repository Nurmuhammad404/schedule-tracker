package app.domain;

import java.time.Instant;

/** A category that has not been stored yet. */
public record CategoryDraft(String name, String color, int sortOrder) {

    public CategoryDraft {
        name = Checks.requireText(name, "name");
        color = Checks.requireColor(color);
    }

    public Category toCategory(CategoryId id, Instant now) {
        return new Category(id, name, color, sortOrder, false, now, now);
    }
}
