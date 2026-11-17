package app.ui.screens.categories;

import app.domain.Category;
import app.domain.CategoryDraft;
import app.domain.CategoryId;
import app.domain.WeeklyGoal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.collections.ObservableMap;
import app.repository.ConstraintViolationException;
import app.service.CategoryService;
import app.service.DataChanged;
import app.ui.UiSupport;
import app.ui.ViewModel;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

public final class CategoriesViewModel extends ViewModel {

    public static final String DEFAULT_COLOR = "#007AFF";
    private static final Pattern GOAL = Pattern.compile(
            "^(?:(\\d+(?:[.,]\\d+)?)\\s*h(?:ours?|rs?)?)?\\s*(?:(\\d+)\\s*m(?:in(?:utes?)?)?)?$");

    private record Loaded(List<Category> categories, Map<CategoryId, Duration> goals) {
    }

    private final CategoryService categories;
    private final ObservableList<Category> items = FXCollections.observableArrayList();
    private final ObservableMap<CategoryId, Duration> goals = FXCollections.observableHashMap();
    private final StringProperty newName = new SimpleStringProperty(this, "newName", "");
    private final StringProperty newColor = new SimpleStringProperty(this, "newColor", DEFAULT_COLOR);
    private final BooleanProperty showArchived = new SimpleBooleanProperty(this, "showArchived");
    private final ReadOnlyStringWrapper validation = new ReadOnlyStringWrapper(this, "validation", "");
    private final BooleanBinding canAdd = Bindings.createBooleanBinding(
            () -> newName.get() != null && !newName.get().isBlank(), newName);

    public CategoriesViewModel(UiSupport ui, CategoryService categories) {
        super(ui);
        this.categories = categories;
        refreshOn(DataChanged.Categories.class);
        showArchived.addListener((obs, old, now) -> invalidate());
        newName.addListener((obs, old, now) -> validation.set(""));
    }

    public ObservableList<Category> items() {
        return items;
    }

    /** Weekly tracked-time targets by category. */
    public ObservableMap<CategoryId, Duration> goals() {
        return goals;
    }

    /**
     * Sets or (with blank text) clears a weekly goal. Accepts "5h", "7.5h", "90m", "2h 30m" or a bare
     * number of hours; weekly goals may exceed a day.
     */
    public void setGoal(Category category, String text) {
        if (text == null || text.isBlank()) {
            perform(() -> categories.setWeeklyGoal(category.id(), null));
            return;
        }
        Optional<Duration> target = parseGoal(text);
        if (target.isEmpty()) {
            validation.set("Enter a weekly goal like 5h or 2h 30m, up to 168h.");
            return;
        }
        validation.set("");
        perform(() -> categories.setWeeklyGoal(category.id(), target.get()));
    }

    static Optional<Duration> parseGoal(String text) {
        String input = text.strip().toLowerCase(java.util.Locale.ROOT);
        if (input.matches("\\d+(?:[.,]\\d+)?")) {
            input = input + "h";
        }
        Matcher m = GOAL.matcher(input);
        if (input.isEmpty() || !m.matches() || (m.group(1) == null && m.group(2) == null)) {
            return Optional.empty();
        }
        long minutes = 0;
        if (m.group(1) != null) {
            minutes += Math.round(Double.parseDouble(m.group(1).replace(',', '.')) * 60);
        }
        if (m.group(2) != null) {
            minutes += Long.parseLong(m.group(2));
        }
        Duration target = Duration.ofMinutes(minutes);
        return target.isZero() || target.compareTo(WeeklyGoal.MAX) > 0 ? Optional.empty() : Optional.of(target);
    }

    public StringProperty newNameProperty() {
        return newName;
    }

    /** #RRGGBB. */
    public StringProperty newColorProperty() {
        return newColor;
    }

    public BooleanProperty showArchivedProperty() {
        return showArchived;
    }

    public ReadOnlyStringProperty validationProperty() {
        return validation.getReadOnlyProperty();
    }

    public BooleanBinding canAddProperty() {
        return canAdd;
    }

    public void add() {
        if (!canAdd.get()) {
            validation.set("Enter a name.");
            return;
        }
        String name = newName.get().strip();
        CategoryDraft draft = new CategoryDraft(name, newColor.get(), items.size());
        perform(() -> categories.create(draft), failure -> showIfDuplicate(failure, name))
                .thenAccept(created -> newName.set(""));
    }

    public void rename(Category category, String name) {
        if (name == null || name.isBlank() || name.strip().equals(category.name())) {
            return;
        }
        String stripped = name.strip();
        perform(() -> categories.update(copy(category, stripped, category.color(), category.archived())),
                failure -> showIfDuplicate(failure, stripped));
    }

    public void setColor(Category category, String color) {
        perform(() -> categories.update(copy(category, category.name(), color, category.archived())));
    }

    public void toggleArchived(Category category) {
        perform(() -> categories.setArchived(category.id(), !category.archived()));
    }

    public void delete(Category category) {
        perform(() -> {
            categories.delete(category.id());
        });
    }

    @Override
    protected void refresh() {
        boolean includeArchived = showArchived.get();
        load(() -> new Loaded(categories.findAll(includeArchived), categories.weeklyGoals()), loaded -> {
            goals.clear();
            goals.putAll(loaded.goals());
            items.setAll(loaded.categories());
        });
    }

    private boolean showIfDuplicate(Throwable failure, String name) {
        if (failure instanceof ConstraintViolationException c && c.kind() == ConstraintViolationException.Kind.UNIQUE) {
            validation.set("A category named “" + name + "” already exists.");
            return true;
        }
        return false;
    }

    private static Category copy(Category c, String name, String color, boolean archived) {
        return new Category(c.id(), name, color, c.sortOrder(), archived, c.createdAt(), c.updatedAt());
    }
}
