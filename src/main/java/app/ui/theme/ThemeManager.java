package app.ui.theme;

import app.service.settings.ThemePreference;
import java.util.Objects;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.ListChangeListener;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Window;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Applies the stylesheet and the light/dark class to every window, including dialogs, and follows
 * the OS appearance when the preference is SYSTEM.
 * <p>
 * The OS appearance is polled: on JavaFX 21 there is no change notification without registering an
 * Objective-C observer. The check is an in-process NSUserDefaults read every couple of seconds plus
 * one whenever a window gains focus, so a switch shows up almost immediately.
 */
public final class ThemeManager {

    public static final String STYLESHEET = Objects.requireNonNull(
            ThemeManager.class.getResource("/app/ui/theme/app.css"), "app.css").toExternalForm();

    private static final Logger log = LoggerFactory.getLogger(ThemeManager.class);
    private static final Duration POLL_INTERVAL = Duration.seconds(2);

    private final SystemAppearance system;
    private final ObjectProperty<ThemePreference> preference;
    private final ReadOnlyObjectWrapper<Theme> systemTheme = new ReadOnlyObjectWrapper<>(this, "systemTheme", Theme.LIGHT);
    private final ReadOnlyObjectWrapper<Theme> effective = new ReadOnlyObjectWrapper<>(this, "effective", Theme.LIGHT);
    private Timeline poll;

    public ThemeManager(SystemAppearance system, ThemePreference initial) {
        this.system = Objects.requireNonNull(system, "system");
        this.preference = new SimpleObjectProperty<>(this, "preference", Objects.requireNonNull(initial, "initial"));
    }

    /** Call once on the FX thread before the first window is shown. */
    public void start() {
        refreshSystemTheme();
        updateEffective();
        applyNative();
        systemTheme.addListener((obs, old, now) -> updateEffective());
        preference.addListener((obs, old, now) -> {
            updateEffective();
            applyNative();
        });
        effective.addListener((obs, old, now) -> Window.getWindows().forEach(this::style));

        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                change.getAddedSubList().forEach(this::attach);
            }
        });
        Window.getWindows().forEach(this::attach);

        poll = new Timeline(new KeyFrame(POLL_INTERVAL, e -> refreshSystemTheme()));
        poll.setCycleCount(Animation.INDEFINITE);
        poll.play();
    }

    public void stop() {
        if (poll != null) {
            poll.stop();
        }
    }

    public ObjectProperty<ThemePreference> preferenceProperty() {
        return preference;
    }

    public ReadOnlyObjectProperty<Theme> effectiveProperty() {
        return effective.getReadOnlyProperty();
    }

    /** Styles a scene that is not (yet) in a window, e.g. for snapshots. */
    public void style(Scene scene) {
        if (!scene.getStylesheets().contains(STYLESHEET)) {
            scene.getStylesheets().add(STYLESHEET);
        }
        Parent root = scene.getRoot();
        if (root != null) {
            for (Theme theme : Theme.values()) {
                root.getStyleClass().remove(theme.styleClass());
            }
            root.getStyleClass().add(effective.get().styleClass());
        }
    }

    private void attach(Window window) {
        window.sceneProperty().addListener((obs, old, scene) -> {
            if (scene != null) {
                watchRoot(scene);
                style(scene);
            }
        });
        if (window.getScene() != null) {
            watchRoot(window.getScene());
        }
        window.focusedProperty().addListener((obs, was, focused) -> {
            if (focused) {
                refreshSystemTheme();
            }
        });
        style(window);
    }

    private void watchRoot(Scene scene) {
        scene.rootProperty().addListener((obs, old, root) -> style(scene));
    }

    private void style(Window window) {
        if (window.getScene() != null) {
            style(window.getScene());
        }
    }

    private void refreshSystemTheme() {
        try {
            systemTheme.set(system.current());
        } catch (RuntimeException e) {
            log.debug("Could not read system appearance", e);
        }
    }

    private void updateEffective() {
        effective.set(Theme.resolve(preference.get(), systemTheme.get()));
    }

    private void applyNative() {
        try {
            system.applyNative(preference.get());
        } catch (RuntimeException e) {
            log.debug("Could not apply native appearance", e);
        }
    }
}
