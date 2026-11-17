package app.ui.shell;

import de.jangassen.MenuToolkit;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.scene.Scene;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The menu bar. On macOS File/Edit/View/Window go into the native menu bar through JavaFX's system
 * menu bar support, and the application menu (About, Settings…, Hide, Quit) is replaced through
 * NSMenuFX because JavaFX offers no API for it. Elsewhere everything lives in an in-window bar.
 */
public final class AppMenus {

    private static final Logger log = LoggerFactory.getLogger(AppMenus.class);
    private static final boolean MAC = System.getProperty("os.name", "").toLowerCase().contains("mac");

    private AppMenus() {
    }

    /**
     * @param about shows the About window; receives the owner stage
     */
    public static MenuBar install(Stage stage, ShellViewModel shell, app.ui.timer.TimerViewModel timer, String appName,
                                  Consumer<Stage> about) {
        MenuItem settings = item("Settings…", e -> shell.select(Screen.SETTINGS));
        MenuItem aboutItem = item("About " + appName, e -> about.accept(stage));
        // Quit through Platform.exit() so Application.stop() runs and queued writes are flushed.
        MenuItem quit = item((MAC ? "Quit " : "Exit ") + appName, e -> Platform.exit());

        MenuBar bar = new MenuBar(fileMenu(stage, shell), editMenu(stage, shell), viewMenu(shell), timerMenu(timer),
                windowMenu(stage));
        bar.setUseSystemMenuBar(MAC);

        if (MAC && installApplicationMenu(appName, aboutItem, settings, quit)) {
            return bar;
        }
        settings.setAccelerator(new KeyCodeCombination(KeyCode.COMMA, KeyCombination.SHORTCUT_DOWN));
        quit.setAccelerator(KeyCombination.keyCombination("Shortcut+Q"));
        bar.getMenus().getFirst().getItems().addAll(new SeparatorMenuItem(), settings, aboutItem,
                new SeparatorMenuItem(), quit);
        return bar;
    }

    private static boolean installApplicationMenu(String appName, MenuItem about, MenuItem settings, MenuItem quit) {
        try {
            MenuToolkit toolkit = MenuToolkit.toolkit();
            // NSMenuFX translates META (⌘) but not SHORTCUT into native key equivalents.
            settings.setAccelerator(new KeyCodeCombination(KeyCode.COMMA, KeyCombination.META_DOWN));
            quit.setAccelerator(new KeyCodeCombination(KeyCode.Q, KeyCombination.META_DOWN));
            Menu appMenu = new Menu(appName);
            appMenu.getItems().addAll(
                    about,
                    new SeparatorMenuItem(),
                    settings,
                    new SeparatorMenuItem(),
                    toolkit.createHideMenuItem(appName),
                    toolkit.createHideOthersMenuItem(),
                    toolkit.createUnhideAllMenuItem(),
                    new SeparatorMenuItem(),
                    quit);
            toolkit.setApplicationMenu(appMenu);
            return true;
        } catch (Throwable e) {
            log.warn("Native application menu unavailable; using in-window menus", e);
            return false;
        }
    }

    private static Menu fileMenu(Stage stage, ShellViewModel shell) {
        MenuItem newTask = item("New Task", e -> shell.newTask());
        newTask.setAccelerator(KeyCombination.keyCombination("Shortcut+N"));
        MenuItem newTaskEditor = item("New Task\u2026", e -> shell.newTaskWithEditor());
        newTaskEditor.setAccelerator(KeyCombination.keyCombination("Shift+Shortcut+N"));
        MenuItem close = item("Close Window", e -> stage.close());
        close.setAccelerator(KeyCombination.keyCombination("Shortcut+W"));
        return new Menu("File", null, newTask, newTaskEditor, new SeparatorMenuItem(), close);
    }

    private static Menu editMenu(Stage stage, ShellViewModel shell) {
        MenuItem undo = item("Undo", e -> {
            // Text editing keeps its own history; it takes precedence while a field has something to undo.
            if (focusedText(stage) instanceof TextInputControl text && text.isUndoable()) {
                text.undo();
            } else {
                shell.undo();
            }
        });
        undo.textProperty().bind(shell.undoTextProperty());
        undo.disableProperty().bind(shell.canUndoProperty().not());
        undo.setAccelerator(KeyCombination.keyCombination("Shortcut+Z"));

        MenuItem redo = item("Redo", e -> {
            if (focusedText(stage) instanceof TextInputControl text && text.isRedoable()) {
                text.redo();
            } else {
                shell.redo();
            }
        });
        redo.textProperty().bind(shell.redoTextProperty());
        redo.disableProperty().bind(shell.canRedoProperty().not());
        redo.setAccelerator(KeyCombination.keyCombination("Shift+Shortcut+Z"));

        MenuItem cut = textItem(stage, "Cut", "Shortcut+X", TextInputControl::cut);
        MenuItem copy = textItem(stage, "Copy", "Shortcut+C", TextInputControl::copy);
        MenuItem paste = textItem(stage, "Paste", "Shortcut+V", TextInputControl::paste);
        MenuItem selectAll = textItem(stage, "Select All", "Shortcut+A", TextInputControl::selectAll);
        return new Menu("Edit", null, undo, redo, new SeparatorMenuItem(), cut, copy, paste, selectAll);
    }

    private static Menu viewMenu(ShellViewModel shell) {
        ToggleGroup group = new ToggleGroup();
        Menu menu = new Menu("View");
        int index = 1;
        for (Screen screen : Screen.values()) {
            if (screen == Screen.SETTINGS) {
                continue;
            }
            RadioMenuItem item = new RadioMenuItem(screen.title());
            item.setToggleGroup(group);
            item.setAccelerator(KeyCombination.keyCombination("Shortcut+" + index++));
            item.setSelected(shell.selectedProperty().get() == screen);
            item.setOnAction(e -> shell.select(screen));
            shell.selectedProperty().addListener((obs, old, now) -> item.setSelected(now == screen));
            menu.getItems().add(item);
        }
        MenuItem previous = item("Previous", e -> shell.navigate(NavigateRequested.Direction.PREVIOUS));
        previous.setAccelerator(new KeyCodeCombination(KeyCode.OPEN_BRACKET, KeyCombination.SHORTCUT_DOWN));
        MenuItem next = item("Next", e -> shell.navigate(NavigateRequested.Direction.NEXT));
        next.setAccelerator(new KeyCodeCombination(KeyCode.CLOSE_BRACKET, KeyCombination.SHORTCUT_DOWN));
        MenuItem today = item("Go to Today", e -> shell.navigate(NavigateRequested.Direction.TODAY));
        today.setAccelerator(KeyCombination.keyCombination("Shortcut+T"));
        menu.getItems().addAll(new SeparatorMenuItem(), previous, next, today);
        return menu;
    }

    private static Menu timerMenu(app.ui.timer.TimerViewModel timer) {
        MenuItem stop = item("Stop Timer", e -> timer.stop());
        stop.setAccelerator(KeyCombination.keyCombination("Alt+Shortcut+S"));
        stop.disableProperty().bind(timer.activeProperty().not());
        return new Menu("Timer", null, stop);
    }

    private static Menu windowMenu(Stage stage) {
        MenuItem minimize = item("Minimize", e -> stage.setIconified(true));
        minimize.setAccelerator(KeyCombination.keyCombination("Shortcut+M"));
        MenuItem zoom = item("Zoom", e -> stage.setMaximized(!stage.isMaximized()));
        return new Menu("Window", null, minimize, zoom);
    }

    private static MenuItem textItem(Stage stage, String text, String accelerator, Consumer<TextInputControl> action) {
        MenuItem item = item(text, e -> {
            if (focusedText(stage) instanceof TextInputControl input) {
                action.accept(input);
            }
        });
        item.setAccelerator(KeyCombination.keyCombination(accelerator));
        // Disabled when no text field has focus, so the key event reaches the focused control instead.
        stage.sceneProperty().addListener((obs, old, scene) -> bindTextEnabled(item, scene));
        bindTextEnabled(item, stage.getScene());
        return item;
    }

    private static void bindTextEnabled(MenuItem item, Scene scene) {
        if (scene == null) {
            return;
        }
        BooleanBinding noTextFocus = Bindings.createBooleanBinding(
                () -> !(scene.getFocusOwner() instanceof TextInputControl), scene.focusOwnerProperty());
        item.disableProperty().bind(noTextFocus);
    }

    private static Object focusedText(Stage stage) {
        return stage.getScene() == null ? null : stage.getScene().getFocusOwner();
    }

    private static MenuItem item(String text, javafx.event.EventHandler<javafx.event.ActionEvent> action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(action);
        return item;
    }
}
