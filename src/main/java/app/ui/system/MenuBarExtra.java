package app.ui.system;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Installs the status item and keeps its title and menu in step with {@link StatusMenuViewModel}. */
public final class MenuBarExtra {

    private static final Logger log = LoggerFactory.getLogger(MenuBarExtra.class);

    private final StatusMenuViewModel viewModel;
    private final MacStatusItem item;
    private final Menu menu = new Menu();
    private final MenuItem timerLine = info();
    private final MenuItem stop = new MenuItem("Stop Timer");
    private final MenuItem todayLine = info();
    private final MenuItem quickAdd = new MenuItem("Quick Add…");
    private final MenuItem open = new MenuItem();
    private final MenuItem quit = new MenuItem();
    private final Timeline ticker = new Timeline(new KeyFrame(Duration.seconds(1), e -> tick()));

    private MenuBarExtra(StatusMenuViewModel viewModel, String appName, Runnable onQuickAdd, Runnable onOpen,
                         Runnable onQuit) {
        this.viewModel = viewModel;
        timerLine.textProperty().bind(viewModel.timerLineProperty());
        todayLine.textProperty().bind(viewModel.todayLineProperty());
        stop.setOnAction(e -> viewModel.stopTimer());
        quickAdd.setOnAction(e -> onQuickAdd.run());
        open.setText("Open " + appName);
        open.setOnAction(e -> onOpen.run());
        quit.setText("Quit " + appName);
        quit.setOnAction(e -> onQuit.run());
        rebuild(false);

        item = new MacStatusItem(menu);
        viewModel.titleProperty().addListener((obs, old, title) -> item.setTitle(title));
        viewModel.runningProperty().addListener((obs, was, running) -> {
            rebuild(running);
            if (running) {
                ticker.play();
            } else {
                ticker.stop();
            }
        });
        ticker.setCycleCount(Animation.INDEFINITE);
        viewModel.activate();
        item.setTitle(viewModel.titleProperty().get().isEmpty() ? "✓" : viewModel.titleProperty().get());
    }

    /** @return the installed extra, or null when the native status bar is unavailable */
    public static MenuBarExtra install(StatusMenuViewModel viewModel, String appName, Runnable onQuickAdd,
                                       Runnable onOpen, Runnable onQuit) {
        try {
            return new MenuBarExtra(viewModel, appName, onQuickAdd, onOpen, onQuit);
        } catch (Throwable e) {
            log.warn("Menu bar item unavailable", e);
            return null;
        }
    }

    /** The title as AppKit currently shows it; for diagnostics. */
    public String title() {
        return item.title();
    }

    /** The native NSMenu; for diagnostics. */
    public de.jangassen.jfa.foundation.ID nativeMenu() {
        return item.nativeMenu();
    }

    public void remove() {
        ticker.stop();
        item.remove();
        viewModel.close();
    }

    private void tick() {
        viewModel.tick();
    }

    /** Stop Timer is listed only while a timer runs; changing the list updates the native menu. */
    private void rebuild(boolean running) {
        menu.getItems().setAll(timerLine);
        if (running) {
            menu.getItems().add(stop);
        }
        menu.getItems().addAll(new SeparatorMenuItem(), todayLine, new SeparatorMenuItem(), quickAdd, open,
                new SeparatorMenuItem(), quit);
    }

    private static MenuItem info() {
        MenuItem item = new MenuItem();
        item.setDisable(true);
        return item;
    }
}
