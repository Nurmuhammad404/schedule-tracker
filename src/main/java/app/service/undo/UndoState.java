package app.service.undo;

/** Published on the event bus whenever the undo or redo stack changes. Labels are empty when unavailable. */
public record UndoState(boolean canUndo, boolean canRedo, String undoLabel, String redoLabel) {

    public static final UndoState EMPTY = new UndoState(false, false, "", "");
}
