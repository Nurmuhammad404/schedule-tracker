package app.ui.screens.stats;

import app.service.CategoryHours;
import app.ui.Formats;
import app.ui.Spacing;
import app.ui.Ui;
import java.time.Duration;
import java.util.List;
import javafx.geometry.HPos;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

/** Horizontal bars of tracked time per category, scaled to the largest. */
final class CategoryBars extends GridPane {

    CategoryBars() {
        setHgap(Spacing.S);
        setVgap(Spacing.S);
        ColumnConstraints name = new ColumnConstraints();
        name.setMinWidth(Region.USE_PREF_SIZE);
        ColumnConstraints bar = new ColumnConstraints();
        bar.setHgrow(Priority.ALWAYS);
        ColumnConstraints value = new ColumnConstraints();
        value.setHalignment(HPos.RIGHT);
        value.setMinWidth(Region.USE_PREF_SIZE);
        getColumnConstraints().setAll(name, bar, value);
    }

    void show(List<CategoryHours> hours) {
        getChildren().clear();
        if (hours.isEmpty()) {
            add(Ui.label("No time tracked in this period.", "text-secondary"), 0, 0, 3, 1);
            return;
        }
        Duration max = hours.getFirst().tracked();
        for (int row = 0; row < hours.size(); row++) {
            CategoryHours h = hours.get(row);
            Circle swatch = new Circle(4, Color.web(h.color()));
            add(Ui.row(Spacing.S, swatch, Ui.label(h.name())), 0, row);
            add(new Bar(h.color(), (double) h.tracked().toSeconds() / max.toSeconds()), 1, row);
            add(Ui.label(Formats.duration(h.tracked()), "text-secondary", "text-callout"), 2, row);
        }
    }

    /** A track with a fill whose width follows the available space. */
    static final class Bar extends Pane {
        private final Region fill = new Region();
        private final double fraction;

        Bar(String color, double fraction) {
            this.fraction = Math.max(0, Math.min(1, fraction));
            getStyleClass().add("bar-track");
            fill.getStyleClass().add("bar-fill");
            if (color != null) {
                fill.setStyle("-bar-color: " + color + ";");
            }
            getChildren().add(fill);
            setMinHeight(8);
            setPrefHeight(8);
            setMaxHeight(8);
        }

        @Override
        protected void layoutChildren() {
            fill.resizeRelocate(0, 0, Math.max(fraction > 0 ? 3 : 0, getWidth() * fraction), getHeight());
        }
    }
}
