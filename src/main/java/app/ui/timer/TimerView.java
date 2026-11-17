package app.ui.timer;

import app.ui.Icons;
import app.ui.Spacing;
import app.ui.Ui;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.shape.Circle;
import javafx.util.Duration;

/** Sidebar footer showing the running timer, ticking once a second while visible. */
public final class TimerView extends HBox {

    public TimerView(TimerViewModel viewModel) {
        super(Spacing.S);
        getStyleClass().add("timer");

        Circle dot = new Circle(4);
        dot.getStyleClass().add("timer-dot");
        Label title = Ui.label("", "timer-title");
        title.textProperty().bind(viewModel.titleProperty());
        Label elapsed = Ui.label("", "timer-elapsed");
        elapsed.textProperty().bind(viewModel.elapsedProperty());
        Button stop = new Button();
        stop.setGraphic(Icons.icon(Icons.STOP));
        stop.getStyleClass().addAll("flat", "timer-stop");
        stop.setTooltip(new Tooltip("Stop timer (⌥⌘S)"));
        stop.setOnAction(e -> viewModel.stop());

        getChildren().addAll(dot, Ui.column(0, title, elapsed), Ui.grow(), stop);
        setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        visibleProperty().bind(viewModel.activeProperty());
        managedProperty().bind(visibleProperty());

        Timeline ticker = new Timeline(new KeyFrame(Duration.seconds(1), e -> viewModel.tick()));
        ticker.setCycleCount(Animation.INDEFINITE);
        viewModel.activeProperty().addListener((obs, was, now) -> {
            if (now) {
                ticker.play();
            } else {
                ticker.stop();
            }
        });
        if (viewModel.activeProperty().get()) {
            ticker.play();
        }
    }
}
