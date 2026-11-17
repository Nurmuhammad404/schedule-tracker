package app.service;

import app.domain.Category;
import app.domain.CategoryDraft;
import app.domain.CategoryId;
import app.domain.QuickAdd;
import app.domain.QuickAddParser;
import app.domain.Task;
import app.domain.TaskDraft;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Turns a quick-add line into a task. An unknown {@code #category} is created on the spot with the
 * next palette color; undoing the task leaves such a category in place.
 */
public final class QuickAddService {

    /** macOS system colors, in the order new categories receive them. */
    static final List<String> PALETTE = List.of(
            "#007AFF", "#34C759", "#FF9500", "#AF52DE", "#FF2D55", "#5AC8FA", "#FFCC00", "#A2845E");

    private final TaskService tasks;
    private final CategoryService categories;
    private final Clock clock;

    public QuickAddService(TaskService tasks, CategoryService categories, Clock clock) {
        this.tasks = Objects.requireNonNull(tasks, "tasks");
        this.categories = Objects.requireNonNull(categories, "categories");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** @throws app.domain.QuickAddException when the line cannot become a task */
    public QuickAdd parse(String line, LocalDate viewedDate) {
        return QuickAddParser.parse(line, LocalDate.now(clock), viewedDate);
    }

    /** Whether the parsed category would be created rather than reused. */
    public boolean isNewCategory(QuickAdd parsed) {
        return parsed.categoryName() != null && findCategory(parsed.categoryName()).isEmpty();
    }

    /** Creates the task at the end of the manual order, for callers that do not show a list. */
    public Task create(QuickAdd parsed) {
        int next = tasks.findAll(true).stream().mapToInt(Task::sortOrder).max().orElse(-1) + 1;
        return create(parsed, next);
    }

    public Task create(QuickAdd parsed, int sortOrder) {
        CategoryId categoryId = parsed.categoryName() == null ? null : resolveCategory(parsed.categoryName()).id();
        return tasks.create(new TaskDraft(categoryId, parsed.title(), "", parsed.schedule(),
                parsed.plannedDuration(), sortOrder));
    }

    private Category resolveCategory(String name) {
        return findCategory(name).orElseGet(() -> {
            int count = categories.findAll(true).size();
            return categories.create(new CategoryDraft(name, PALETTE.get(count % PALETTE.size()), count));
        });
    }

    private Optional<Category> findCategory(String name) {
        return categories.findAll(true).stream().filter(c -> c.name().equalsIgnoreCase(name)).findFirst();
    }
}
