package app.service;

import app.domain.Category;
import app.domain.CategoryDraft;
import app.domain.CategoryId;
import app.domain.WeeklyGoal;
import app.repository.WeeklyGoalRepository;
import java.time.Duration;
import app.repository.CategoryRepository;
import app.repository.EntityNotFoundException;
import app.repository.TransactionManager;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Category management. Not part of the undo history. */
public final class CategoryService {

    private final TransactionManager tx;
    private final CategoryRepository categories;
    private final WeeklyGoalRepository goals;
    private final EventBus bus;

    public CategoryService(TransactionManager tx, CategoryRepository categories, WeeklyGoalRepository goals, EventBus bus) {
        this.tx = Objects.requireNonNull(tx, "tx");
        this.categories = Objects.requireNonNull(categories, "categories");
        this.goals = Objects.requireNonNull(goals, "goals");
        this.bus = Objects.requireNonNull(bus, "bus");
    }

    /** Sets the category's weekly target of tracked time, or removes it when {@code target} is null. */
    public void setWeeklyGoal(CategoryId id, Duration target) {
        tx.runInTransaction(() -> {
            require(id);
            if (target == null) {
                goals.delete(id);
            } else {
                goals.put(new WeeklyGoal(id, target));
            }
            tx.afterCommit(() -> bus.publish(DataChanged.CATEGORIES));
        });
    }

    public Optional<Duration> weeklyGoal(CategoryId id) {
        return goals.find(id).map(WeeklyGoal::target);
    }

    public java.util.Map<CategoryId, Duration> weeklyGoals() {
        return goals.findAll().stream().collect(java.util.stream.Collectors.toMap(WeeklyGoal::categoryId, WeeklyGoal::target));
    }

    /** @throws app.repository.ConstraintViolationException if the name is taken (case-insensitive) */
    public Category create(CategoryDraft draft) {
        return tx.inTransaction(() -> {
            Category created = categories.create(draft);
            tx.afterCommit(() -> bus.publish(DataChanged.CATEGORIES));
            return created;
        });
    }

    public Category update(Category category) {
        return tx.inTransaction(() -> {
            Category updated = categories.update(category);
            tx.afterCommit(() -> bus.publish(DataChanged.CATEGORIES));
            return updated;
        });
    }

    public Category setArchived(CategoryId id, boolean archived) {
        return tx.inTransaction(() -> {
            Category current = require(id);
            return update(new Category(current.id(), current.name(), current.color(), current.sortOrder(),
                    archived, current.createdAt(), current.updatedAt()));
        });
    }

    /** Tasks in the category become uncategorized. */
    public void delete(CategoryId id) {
        tx.runInTransaction(() -> {
            if (!categories.delete(id)) {
                throw new EntityNotFoundException("Category", id.value());
            }
            tx.afterCommit(() -> {
                bus.publish(DataChanged.CATEGORIES);
                bus.publish(DataChanged.TASKS);
            });
        });
    }

    public Optional<Category> find(CategoryId id) {
        return categories.findById(id);
    }

    public List<Category> findAll(boolean includeArchived) {
        return categories.findAll(includeArchived);
    }

    private Category require(CategoryId id) {
        return categories.findById(id).orElseThrow(() -> new EntityNotFoundException("Category", id.value()));
    }
}
