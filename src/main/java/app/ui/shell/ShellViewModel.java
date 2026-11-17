package app.ui.shell;

import app.service.undo.UndoManager;
import app.service.undo.UndoState;
import app.ui.UiSupport;
import app.ui.ViewModel;
import java.util.Objects;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleObjectProperty;

/** Navigation and app-wide commands: undo/redo state for the Edit menu, new task, screen selection. */
public final class ShellViewModel extends ViewModel {

    private final UndoManager undo;
    private final ObjectProperty<Screen> selected = new SimpleObjectProperty<>(this, "selected", Screen.TODAY);
    private final ReadOnlyBooleanWrapper canUndo = new ReadOnlyBooleanWrapper(this, "canUndo");
    private final ReadOnlyBooleanWrapper canRedo = new ReadOnlyBooleanWrapper(this, "canRedo");
    private final ReadOnlyStringWrapper undoText = new ReadOnlyStringWrapper(this, "undoText", "Undo");
    private final ReadOnlyStringWrapper redoText = new ReadOnlyStringWrapper(this, "redoText", "Redo");

    public ShellViewModel(UiSupport ui, UndoManager undo) {
        super(ui);
        this.undo = Objects.requireNonNull(undo, "undo");
        apply(undo.state());
        on(UndoState.class, this::apply);
        selected.addListener((obs, old, now) -> {
            if (now == null) {
                selected.set(old);
            }
        });
    }

    public ObjectProperty<Screen> selectedProperty() {
        return selected;
    }

    public void select(Screen screen) {
        selected.set(Objects.requireNonNull(screen, "screen"));
    }

    public ReadOnlyBooleanProperty canUndoProperty() {
        return canUndo.getReadOnlyProperty();
    }

    public ReadOnlyBooleanProperty canRedoProperty() {
        return canRedo.getReadOnlyProperty();
    }

    /** "Undo" or "Undo <action>", as the Edit menu shows it. */
    public ReadOnlyStringProperty undoTextProperty() {
        return undoText.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty redoTextProperty() {
        return redoText.getReadOnlyProperty();
    }

    public void undo() {
        perform(() -> {
            undo.undo();
        });
    }

    public void redo() {
        perform(() -> {
            undo.redo();
        });
    }

    /** ⌘N: jump to Today's quick-add bar. */
    public void newTask() {
        select(Screen.TODAY);
        ui.bus().publish(new NewTaskRequested(false));
    }

    /** ⇧⌘N: open the full task editor on Today. */
    public void newTaskWithEditor() {
        select(Screen.TODAY);
        ui.bus().publish(new NewTaskRequested(true));
    }

    public void navigate(NavigateRequested.Direction direction) {
        ui.bus().publish(new NavigateRequested(direction));
    }

    private void apply(UndoState state) {
        canUndo.set(state.canUndo());
        canRedo.set(state.canRedo());
        undoText.set(state.canUndo() ? "Undo " + state.undoLabel() : "Undo");
        redoText.set(state.canRedo() ? "Redo " + state.redoLabel() : "Redo");
    }
}
