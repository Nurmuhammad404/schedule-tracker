package app.service.undo;

/**
 * A reversible user action. {@link #execute()} runs once initially and again on every redo, so it
 * must restore the exact same state each time (same ids, same timestamps).
 */
public interface Command<T> {

    /** Shown in the Edit menu, e.g. "Undo Delete Task". */
    String label();

    T execute();

    void undo();
}
