package app;

import app.infra.AppPaths;
import app.infra.mac.LoginItem;
import app.infra.mac.MacNotifier;
import app.ui.quickadd.QuickAddPanel;
import app.ui.quickadd.QuickAddPanelViewModel;
import app.ui.system.MenuBarExtra;
import app.ui.system.StatusMenuViewModel;
import app.service.settings.AppSettings;
import app.service.settings.ThemePreference;
import app.ui.ErrorReporter;
import app.ui.UiSupport;
import app.ui.shell.AppMenus;
import app.ui.shell.ShellView;
import app.ui.shell.ShellViewModel;
import app.ui.theme.SystemAppearance;
import app.ui.theme.ThemeManager;
import app.ui.timer.TimerView;
import app.ui.timer.TimerViewModel;
import java.time.Clock;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.MenuBar;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class App extends Application {

    private static final Logger log = LoggerFactory.getLogger(App.class);
    private static final double WIDTH = 1100;
    private static final double HEIGHT = 720;

    private final AppInfo info = AppInfo.load();
    private AppContext context;
    private ThemePreference initialTheme = ThemePreference.SYSTEM;
    private Exception startupFailure;
    private ThemeManager theme;
    private ShellViewModel shell;
    private ShellView shellView;
    private TimerViewModel timer;
    private MenuBarExtra menuBarExtra;
    private QuickAddPanel quickAddPanel;
    private javafx.animation.Timeline notificationTicker;
    private javafx.animation.Timeline backupTicker;
    private Stage mainStage;
    private UiSupport ui;

    // Application#init runs on the JavaFX launcher thread, so blocking I/O here never stalls the FX thread.
    @Override
    public void init() {
        try {
            AppPaths paths = AppPaths.forCurrentUser();
            log.info("{} {} starting; data directory: {}", info.name(), info.version(), paths.dataDir());
            // jpackage's launcher sets jpackage.app-path; its presence enables Open at Login.
            log.info("Packaged app: {}", System.getProperty("jpackage.app-path", "no (development run)"));
            context = MacNotifier.isAvailable()
                    ? AppContext.start(paths, Clock.systemDefaultZone(), new MacNotifier())
                    : AppContext.start(paths, Clock.systemDefaultZone());
            // A kill or logout skips Application.stop(); the hook still flushes queued writes.
            AppContext created = context;
            Runtime.getRuntime().addShutdownHook(new Thread(created::close, "shutdown-flush"));
            initialTheme = context.settings().get(AppSettings.THEME);
            context.executor().write(context.backups()::runIfDue);
        } catch (Exception e) {
            log.error("Startup failed", e);
            startupFailure = e;
        }
    }

    @Override
    public void start(Stage stage) {
        if (startupFailure != null) {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setHeaderText(info.name() + " could not start");
            alert.setContentText(startupFailure.getMessage());
            alert.showAndWait();
            Platform.exit();
            return;
        }

        theme = new ThemeManager(SystemAppearance.detect(), initialTheme);
        theme.start();

        ErrorReporter errors = new ErrorReporter();
        mainStage = stage;
        ui = new UiSupport(context.executor(), Platform::runLater, context.bus(), errors);
        shell = new ShellViewModel(ui, context.undo());
        timer = new TimerViewModel(ui, context.timeTracking(), context.tasks(), context.clock());
        timer.activate();
        ScreenFactory screens = new ScreenFactory(context, ui, theme, LoginItem.forCurrentUser(info.bundleId()));
        MenuBar menus = AppMenus.install(stage, shell, timer, info.name(), this::showAbout);
        shellView = new ShellView(shell, errors, screens::create, menus, new TimerView(timer));

        stage.setScene(new Scene(shellView.root(), WIDTH, HEIGHT));
        stage.setTitle(info.name());
        stage.setMinWidth(820);
        stage.setMinHeight(540);
        installSystemIntegration();
        stage.show();
    }

    /**
     * Menu bar extra, Dock menu and notifications. With the menu bar extra in place, closing the
     * window keeps the app running; it reopens from the extra or the Dock menu.
     */
    private void installSystemIntegration() {
        StatusMenuViewModel status = new StatusMenuViewModel(ui, context.timeTracking(), context.tasks(),
                context.stats(), context.clock());
        menuBarExtra = MenuBarExtra.install(status, info.name(), this::showQuickAdd, this::showMainWindow, Platform::exit);
        if (menuBarExtra != null) {
            Platform.setImplicitExit(false);
        }
        installDockMenu();

        notificationTicker = new javafx.animation.Timeline(new javafx.animation.KeyFrame(
                javafx.util.Duration.seconds(30), e -> checkNotifications()));
        notificationTicker.setCycleCount(javafx.animation.Animation.INDEFINITE);
        notificationTicker.setDelay(javafx.util.Duration.seconds(5));
        notificationTicker.play();

        // Daily backups for an app that stays open in the menu bar for days.
        backupTicker = new javafx.animation.Timeline(new javafx.animation.KeyFrame(
                javafx.util.Duration.hours(6), e -> context.executor().write(context.backups()::runIfDue)));
        backupTicker.setCycleCount(javafx.animation.Animation.INDEFINITE);
        backupTicker.play();

        // An import or restore can bring a different theme with it.
        context.bus().subscribe(app.service.settings.SettingChanged.class, Platform::runLater, change -> {
            if (change.key().equals("*")) {
                context.executor().read(() -> context.settings().get(AppSettings.THEME))
                        .thenAcceptAsync(preference -> theme.preferenceProperty().set(preference), Platform::runLater);
            }
        });
    }

    private void installDockMenu() {
        try {
            javafx.scene.control.MenuItem quick = new javafx.scene.control.MenuItem("Quick Add\u2026");
            quick.setOnAction(e -> showQuickAdd());
            javafx.scene.control.MenuItem open = new javafx.scene.control.MenuItem("Open " + info.name());
            open.setOnAction(e -> showMainWindow());
            de.jangassen.MenuToolkit.toolkit().setDockIconMenu(new javafx.scene.control.Menu("", null, quick, open));
        } catch (Throwable e) {
            log.debug("Dock menu unavailable", e);
        }
    }

    private void checkNotifications() {
        context.executor().read(context.notifications()::tick);
    }

    void showQuickAdd() {
        if (quickAddPanel == null) {
            quickAddPanel = new QuickAddPanel(new QuickAddPanelViewModel(ui, context.quickAdd(), context.categories(),
                    context.clock()), App::activate);
        }
        quickAddPanel.show();
    }

    void showMainWindow() {
        activate();
        mainStage.show();
        mainStage.setIconified(false);
        mainStage.toFront();
    }

    /** Brings this app to the front, as a click on its Dock icon would. */
    static void activate() {
        try {
            de.jangassen.jfa.foundation.Foundation.invoke(
                    de.jangassen.jfa.foundation.Foundation.invoke("NSApplication", "sharedApplication"),
                    "activateIgnoringOtherApps:", true);
        } catch (Throwable e) {
            log.debug("Could not activate the app", e);
        }
    }

    MenuBarExtra menuBarExtra() {
        return menuBarExtra;
    }

    QuickAddPanel quickAddPanel() {
        return quickAddPanel;
    }

    @Override
    public void stop() {
        if (notificationTicker != null) {
            notificationTicker.stop();
        }
        if (backupTicker != null) {
            backupTicker.stop();
        }
        if (menuBarExtra != null) {
            menuBarExtra.remove();
        }
        if (quickAddPanel != null) {
            quickAddPanel.close();
        }
        if (shellView != null) {
            shellView.close();
        }
        if (timer != null) {
            timer.close();
        }
        if (theme != null) {
            theme.stop();
        }
        if (context != null) {
            context.close();
        }
    }

    AppContext context() {
        return context;
    }

    ShellViewModel shell() {
        return shell;
    }

    ShellView shellView() {
        return shellView;
    }

    ThemeManager theme() {
        return theme;
    }

    private void showAbout(Stage owner) {
        Alert about = new Alert(Alert.AlertType.INFORMATION);
        about.initOwner(owner);
        about.setTitle("About " + info.name());
        about.setHeaderText(info.name());
        about.setContentText("Version " + info.version() + "\n\nData: " + context.paths().dataDir());
        about.showAndWait();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
