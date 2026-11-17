package app.service.undo;

import app.service.EventBus;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Linear undo/redo history. A command that throws while undoing or redoing is dropped (it usually
 * means the data it referred to has changed underneath it), together with the redo history.
 */
public final class UndoManager {

    public static final int DEFAULT_LIMIT = 100;

    private final EventBus bus;
    private final int limit;
    private final Deque<Command<?>> undoStack = new ArrayDeque<>();
    private final Deque<Command<?>> redoStack = new ArrayDeque<>();

    public UndoManager(EventBus bus, int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }
        this.bus = Objects.requireNonNull(bus, "bus");
        this.limit = limit;
    }

    public UndoManager(EventBus bus) {
        this(bus, DEFAULT_LIMIT);
    }

    /** Runs the command and records it; a command that throws is not recorded. */
    public synchronized <T> T execute(Command<T> command) {
        T result = command.execute();
        undoStack.push(command);
        if (undoStack.size() > limit) {
            undoStack.removeLast();
        }
        redoStack.clear();
        publish();
        return result;
    }

    /** @return false when there is nothing to undo */
    public synchronized boolean undo() {
        Command<?> command = undoStack.poll();
        if (command == null) {
            return false;
        }
        try {
            command.undo();
        } catch (RuntimeException e) {
            redoStack.clear();
            publish();
            throw e;
        }
        redoStack.push(command);
        publish();
        return true;
    }

    /** @return false when there is nothing to redo */
    public synchronized boolean redo() {
        Command<?> command = redoStack.poll();
        if (command == null) {
            return false;
        }
        try {
            command.execute();
        } catch (RuntimeException e) {
            redoStack.clear();
            publish();
            throw e;
        }
        undoStack.push(command);
        publish();
        return true;
    }

    public synchronized void clear() {
        undoStack.clear();
        redoStack.clear();
        publish();
    }

    public synchronized UndoState state() {
        Command<?> nextUndo = undoStack.peek();
        Command<?> nextRedo = redoStack.peek();
        return new UndoState(
                nextUndo != null,
                nextRedo != null,
                nextUndo != null ? nextUndo.label() : "",
                nextRedo != null ? nextRedo.label() : "");
    }

    private void publish() {
        bus.publish(state());
    }
}
