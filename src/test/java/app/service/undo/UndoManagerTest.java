package app.service.undo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.service.EventBus;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class UndoManagerTest {

    private final EventBus bus = new EventBus();
    private final List<UndoState> states = new ArrayList<>();
    private final List<String> log = new ArrayList<>();

    UndoManagerTest() {
        bus.subscribe(UndoState.class, states::add);
    }

    private Command<String> command(String name) {
        return new Command<>() {
            @Override
            public String label() {
                return name;
            }

            @Override
            public String execute() {
                log.add("do " + name);
                return name;
            }

            @Override
            public void undo() {
                log.add("undo " + name);
            }
        };
    }

    @Test
    void undoAndRedoReplayInLifoOrder() {
        UndoManager undo = new UndoManager(bus);

        assertThat(undo.execute(command("a"))).isEqualTo("a");
        undo.execute(command("b"));
        undo.undo();
        undo.undo();
        assertThat(undo.undo()).isFalse();
        undo.redo();

        assertThat(log).containsExactly("do a", "do b", "undo b", "undo a", "do a");
        assertThat(undo.state()).isEqualTo(new UndoState(true, true, "a", "b"));
    }

    @Test
    void newCommandClearsRedoHistory() {
        UndoManager undo = new UndoManager(bus);
        undo.execute(command("a"));
        undo.undo();

        undo.execute(command("b"));

        assertThat(undo.state()).isEqualTo(new UndoState(true, false, "b", ""));
        assertThat(undo.redo()).isFalse();
    }

    @Test
    void historyIsBoundedDroppingOldest() {
        UndoManager undo = new UndoManager(bus, 2);
        undo.execute(command("a"));
        undo.execute(command("b"));
        undo.execute(command("c"));

        undo.undo();
        undo.undo();

        assertThat(undo.undo()).isFalse();
        assertThat(log).endsWith("undo c", "undo b");
    }

    @Test
    void failingCommandIsNotRecorded() {
        UndoManager undo = new UndoManager(bus);
        Command<Void> failing = new Command<>() {
            @Override
            public String label() {
                return "fail";
            }

            @Override
            public Void execute() {
                throw new IllegalStateException("nope");
            }

            @Override
            public void undo() {
            }
        };

        assertThatThrownBy(() -> undo.execute(failing)).isInstanceOf(IllegalStateException.class);
        assertThat(undo.state()).isEqualTo(UndoState.EMPTY);
    }

    @Test
    void failingUndoDropsTheCommandAndRedoHistory() {
        UndoManager undo = new UndoManager(bus);
        undo.execute(command("a"));
        undo.execute(command("b"));
        undo.undo();
        undo.execute(new Command<Void>() {
            @Override
            public String label() {
                return "stale";
            }

            @Override
            public Void execute() {
                return null;
            }

            @Override
            public void undo() {
                throw new IllegalStateException("data changed");
            }
        });

        assertThatThrownBy(undo::undo).isInstanceOf(IllegalStateException.class);
        assertThat(undo.state()).isEqualTo(new UndoState(true, false, "a", ""));
    }

    @Test
    void publishesStateOnEveryChange() {
        UndoManager undo = new UndoManager(bus);

        undo.execute(command("a"));
        undo.undo();
        undo.redo();
        undo.clear();

        assertThat(states).containsExactly(
                new UndoState(true, false, "a", ""),
                new UndoState(false, true, "", "a"),
                new UndoState(true, false, "a", ""),
                UndoState.EMPTY);
    }
}
