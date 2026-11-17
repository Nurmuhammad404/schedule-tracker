package app.ui.shell;

/**
 * Published (on the FX thread) when the user asks for a new task.
 *
 * @param withEditor true for the full editor (⇧⌘N), false for the keyboard quick-add bar (⌘N)
 */
public record NewTaskRequested(boolean withEditor) {
}
