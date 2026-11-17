package app.ui.quickadd;

import app.domain.Category;
import app.domain.QuickAdd;
import app.domain.QuickAddException;
import app.domain.Recurrence;
import app.service.QuickAddService;
import app.ui.Formats;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * The quick-add line and its live preview, shared by Today and the floating Quick Add panel.
 * Parsing is pure CPU work, so it runs on the FX thread as the user types.
 */
public final class QuickAddModel {

    private final QuickAddService service;
    private final Clock clock;
    private final Supplier<LocalDate> viewedDate;
    private final StringProperty text = new SimpleStringProperty(this, "text", "");
    private final ObservableList<String> chips = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper error = new ReadOnlyStringWrapper(this, "error", "");
    private List<Category> categories = List.of();
    private QuickAdd parsed;

    /** @param viewedDate where a line without a date is placed */
    public QuickAddModel(QuickAddService service, Clock clock, Supplier<LocalDate> viewedDate) {
        this.service = service;
        this.clock = clock;
        this.viewedDate = viewedDate;
        text.addListener((obs, old, now) -> update());
    }

    public StringProperty textProperty() {
        return text;
    }

    /** What the line will create: title, date, time, repeat, duration, category. */
    public ObservableList<String> chips() {
        return chips;
    }

    public ReadOnlyStringProperty errorProperty() {
        return error.getReadOnlyProperty();
    }

    /** Known categories, so a #tag that would create a new one can be marked "(new)". */
    public void setCategories(List<Category> known) {
        categories = List.copyOf(known);
        update();
    }

    public void clear() {
        text.set("");
    }

    /** The parsed line if it can be submitted; otherwise shows why not. */
    public Optional<QuickAdd> submittable() {
        update();
        if (parsed == null && error.get().isEmpty()) {
            error.set("Type a task first.");
        }
        return Optional.ofNullable(parsed);
    }

    public void update() {
        String line = text.get();
        parsed = null;
        chips.clear();
        error.set("");
        if (line == null || line.isBlank()) {
            return;
        }
        try {
            parsed = service.parse(line, viewedDate.get());
        } catch (QuickAddException e) {
            error.set(e.getMessage());
            return;
        }
        List<String> result = new ArrayList<>();
        result.add("“" + parsed.title() + "”");
        result.add(Formats.shortDate(parsed.date(), LocalDate.now(clock)));
        if (parsed.startTime() != null) {
            result.add(Formats.time(parsed.startTime()));
        }
        if (!(parsed.recurrence() instanceof Recurrence.None)) {
            result.add(Formats.recurrence(parsed.recurrence()));
        }
        if (parsed.plannedDuration() != null) {
            result.add(Formats.duration(parsed.plannedDuration()));
        }
        if (parsed.categoryName() != null) {
            boolean known = categories.stream().anyMatch(c -> c.name().equalsIgnoreCase(parsed.categoryName()));
            result.add("#" + parsed.categoryName() + (known ? "" : " (new)"));
        }
        chips.setAll(result);
    }
}
