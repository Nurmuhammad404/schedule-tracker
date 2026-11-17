package app.ui.shell;

import app.ui.ErrorReporter;
import app.ui.Icons;
import app.ui.ScreenView;
import app.ui.Spacing;
import app.ui.Ui;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Function;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuBar;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Window layout: sidebar, error banner, and the active screen. Screens are created on first visit and kept. */
public final class ShellView implements AutoCloseable {

    private static final double SIDEBAR_WIDTH = 210;

    private final ShellViewModel viewModel;
    private final Function<Screen, ScreenView> factory;
    private final Map<Screen, ScreenView> screens = new EnumMap<>(Screen.class);
    private final BorderPane root = new BorderPane();
    private final StackPane content = new StackPane();
    private ScreenView current;
    private final javafx.scene.Node sidebarFooter;

    /** @param sidebarFooter shown below the navigation, e.g. the running timer */
    public ShellView(ShellViewModel viewModel, ErrorReporter errors, Function<Screen, ScreenView> factory, MenuBar menuBar,
                     javafx.scene.Node sidebarFooter) {
        this.sidebarFooter = sidebarFooter;
        this.viewModel = viewModel;
        this.factory = factory;

        content.getStyleClass().add("content");
        VBox.setVgrow(content, Priority.ALWAYS);
        VBox center = new VBox(banner(errors), content);

        // With the system menu bar the node takes no space; elsewhere it sits above the window content.
        root.setTop(menuBar);
        root.setLeft(sidebar());
        root.setCenter(center);

        viewModel.selectedProperty().addListener((obs, old, screen) -> show(screen));
        show(viewModel.selectedProperty().get());
    }

    public Parent root() {
        return root;
    }

    public ScreenView current() {
        return current;
    }

    private VBox sidebar() {
        ListView<Screen> list = new ListView<>();
        list.getItems().setAll(Screen.values());
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(Screen screen, boolean empty) {
                super.updateItem(screen, empty);
                setText(empty || screen == null ? null : screen.title());
                setGraphic(empty || screen == null ? null : Icons.icon(screen.icon()));
            }
        });
        list.getSelectionModel().select(viewModel.selectedProperty().get());
        list.getSelectionModel().selectedItemProperty().addListener((obs, old, screen) -> {
            if (screen != null) {
                viewModel.select(screen);
            } else {
                list.getSelectionModel().select(old);
            }
        });
        viewModel.selectedProperty().addListener((obs, old, screen) -> list.getSelectionModel().select(screen));
        VBox.setVgrow(list, Priority.ALWAYS);

        VBox sidebar = new VBox(Spacing.XS, list, sidebarFooter);
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPrefWidth(SIDEBAR_WIDTH);
        sidebar.setMinWidth(SIDEBAR_WIDTH);
        return sidebar;
    }

    private HBox banner(ErrorReporter errors) {
        Label message = new Label();
        message.textProperty().bind(errors.messageProperty());
        message.setWrapText(true);
        Button dismiss = new Button("Dismiss");
        dismiss.getStyleClass().add("flat");
        dismiss.setOnAction(e -> errors.dismiss());
        HBox banner = Ui.row(Spacing.M, message, Ui.grow(), dismiss);
        banner.getStyleClass().add("banner");
        banner.visibleProperty().bind(errors.messageProperty().isNotEmpty());
        banner.managedProperty().bind(banner.visibleProperty());
        return banner;
    }

    private void show(Screen screen) {
        ScreenView next = screens.computeIfAbsent(screen, factory);
        if (next == current) {
            return;
        }
        if (current != null) {
            current.viewModel().deactivate();
        }
        current = next;
        content.getChildren().setAll(next.root());
        next.viewModel().activate();
        next.focusPrimary();
    }

    @Override
    public void close() {
        screens.values().forEach(s -> s.viewModel().close());
        viewModel.close();
    }
}
