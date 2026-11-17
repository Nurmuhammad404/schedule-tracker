package app.ui.screens.stats;

import app.service.GoalProgress;
import app.service.GoalStatus;
import app.ui.Formats;
import app.ui.Spacing;
import app.ui.Ui;
import java.util.List;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** This week's goals: progress against target with a marker for where an even pace would be. */
final class GoalList extends VBox {

    GoalList() {
        super(Spacing.M);
    }

    void show(List<GoalProgress> goals) {
        getChildren().clear();
        if (goals.isEmpty()) {
            getChildren().add(Ui.label("Set weekly goals on the Categories screen.", "text-secondary"));
            return;
        }
        for (GoalProgress goal : goals) {
            Label status = Ui.label(label(goal.status()), "status-pill", "status-" + goal.status().name().toLowerCase().replace('_', '-'));
            Label numbers = Ui.label(Formats.duration(goal.tracked()) + " of " + Formats.duration(goal.target()),
                    "text-secondary", "text-callout");
            ProgressWithPace bar = new ProgressWithPace(goal);
            Tooltip.install(bar, new Tooltip("An even pace would be at " + Formats.duration(goal.expected()) + " by now"));
            getChildren().add(Ui.column(Spacing.XS,
                    Ui.row(Spacing.S, Ui.label(goal.category().name()), status, Ui.grow(), numbers), bar));
        }
    }

    static String label(GoalStatus status) {
        return switch (status) {
            case ACHIEVED -> "Achieved";
            case ON_TRACK -> "On track";
            case BEHIND -> "Behind";
            case AT_RISK -> "At risk";
            case MISSED -> "Missed";
        };
    }

    private static final class ProgressWithPace extends Pane {
        private final Region fill = new Region();
        private final Region pace = new Region();
        private final GoalProgress goal;

        ProgressWithPace(GoalProgress goal) {
            this.goal = goal;
            getStyleClass().add("bar-track");
            fill.getStyleClass().add("bar-fill");
            fill.setStyle("-bar-color: " + goal.category().color() + ";");
            pace.getStyleClass().add("pace-marker");
            getChildren().addAll(fill, pace);
            setMinHeight(8);
            setPrefHeight(8);
            setMaxHeight(8);
        }

        @Override
        protected void layoutChildren() {
            double width = getWidth();
            fill.resizeRelocate(0, 0, width * goal.fraction(), getHeight());
            boolean showPace = goal.expectedFraction() > 0 && goal.expectedFraction() < 1;
            pace.setVisible(showPace);
            pace.resizeRelocate(Math.round(width * goal.expectedFraction()) - 1, -2, 2, getHeight() + 4);
        }
    }
}
