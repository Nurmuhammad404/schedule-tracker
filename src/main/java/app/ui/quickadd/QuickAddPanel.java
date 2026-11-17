package app.ui.quickadd;

import app.ui.Spacing;
import app.ui.Ui;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

/** A small always-on-top window for adding a task without bringing up the main window. */
public final class QuickAddPanel {

    private static final double WIDTH = 560;

    private final QuickAddPanelViewModel viewModel;
    private final Runnable activateApp;
    private final Stage stage = new Stage(StageStyle.UTILITY);
    private final TextField field = new TextField();

    /** @param activateApp brings the app to the front so the panel can take keyboard focus */
    public QuickAddPanel(QuickAddPanelViewModel viewModel, Runnable activateApp) {
        this.viewModel = viewModel;
        this.activateApp = activateApp;
        QuickAddModel model = viewModel.model();

        field.getStyleClass().add("quick-add");
        field.setPromptText("gym every mon,wed 1.5h #health tomorrow");
        field.textProperty().bindBidirectional(model.textProperty());
        field.setOnAction(e -> viewModel.submit().thenAccept(done -> {
            if (done) {
                stage.hide();
            }
        }));
        field.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                model.clear();
                stage.hide();
            }
        });

        FlowPane chips = new FlowPane(Spacing.XS, Spacing.XS);
        model.chips().addListener((ListChangeListener<String>) c ->
                chips.getChildren().setAll(model.chips().stream().map(t -> Ui.label(t, "chip")).toList()));
        Label error = Ui.label("", "text-danger", "text-callout");
        error.textProperty().bind(model.errorProperty());
        error.visibleProperty().bind(model.errorProperty().isNotEmpty());
        error.managedProperty().bind(error.visibleProperty());
        Label hint = Ui.label("↩ to add  ·  esc to close", "text-tertiary", "text-caption");

        VBox root = Ui.column(Spacing.S, field, chips, error, hint);
        root.setPadding(new Insets(Spacing.L));
        root.getStyleClass().add("screen");
        // Height follows the content.
        stage.setScene(new Scene(root, WIDTH, Region.USE_COMPUTED_SIZE));
        stage.setTitle("Quick Add");
        stage.setAlwaysOnTop(true);
        stage.setResizable(false);
    }

    public void show() {
        viewModel.activate();
        activateApp.run();
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        stage.setX(screen.getMinX() + (screen.getWidth() - WIDTH) / 2);
        stage.setY(screen.getMinY() + screen.getHeight() / 4);
        stage.show();
        stage.toFront();
        field.requestFocus();
    }

    public boolean isShowing() {
        return stage.isShowing();
    }

    public void close() {
        stage.hide();
        viewModel.close();
    }
}
