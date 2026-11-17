package app.repository;

import app.domain.Category;
import app.domain.CategoryDraft;
import app.domain.CategoryId;
import java.util.List;
import java.util.Optional;

public interface CategoryRepository {

    Category create(CategoryDraft draft);

    /** Stores a category with its existing id and timestamps, e.g. to undo a delete or import data. */
    void insert(Category category);

    /** @return the stored category with a refreshed {@code updatedAt} */
    Category update(Category category);

    boolean delete(CategoryId id);

    Optional<Category> findById(CategoryId id);

    /** Ordered by sort order, then name. */
    List<Category> findAll(boolean includeArchived);
}
