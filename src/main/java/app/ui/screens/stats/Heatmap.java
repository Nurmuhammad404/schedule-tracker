package app.ui.screens.stats;

import app.service.HeatmapDay;
import app.ui.Formats;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;

/** Completion per day as a weeks-by-weekdays grid; darker means more of the day's tasks were done. */
final class Heatmap extends GridPane {

    private static final double CELL = 12;

    Heatmap() {
        setHgap(3);
        setVgap(3);
        getStyleClass().add("heatmap");
    }

    /** @param days consecutive days starting on a Monday */
    void show(List<HeatmapDay> days, LocalDate today) {
        getChildren().clear();
        Locale locale = Locale.getDefault(Locale.Category.FORMAT);
        String[] weekdayLabels = {"Mon", "", "Wed", "", "Fri", "", ""};
        for (int row = 0; row < 7; row++) {
            add(label(weekdayLabels[row]), 0, row + 1);
        }
        int previousMonth = -1;
        Label lastMonthLabel = null;
        int lastMonthColumn = Integer.MIN_VALUE;
        for (int i = 0; i < days.size(); i++) {
            HeatmapDay day = days.get(i);
            int column = i / 7 + 1;
            int row = i % 7 + 1;
            if (row == 1 && day.date().getMonthValue() != previousMonth) {
                previousMonth = day.date().getMonthValue();
                // A month that only got a sliver of columns gives its label to the next one instead of overlapping.
                if (lastMonthLabel != null && column - lastMonthColumn < 3) {
                    getChildren().remove(lastMonthLabel);
                }
                lastMonthLabel = label(day.date().getMonth().getDisplayName(TextStyle.SHORT, locale));
                lastMonthColumn = column;
                add(lastMonthLabel, column, 0, 3, 1);
            }
            Region cell = new Region();
            cell.setMinSize(CELL, CELL);
            cell.setPrefSize(CELL, CELL);
            cell.setMaxSize(CELL, CELL);
            cell.getStyleClass().add("heat-cell");
            boolean future = day.date().isAfter(today);
            cell.getStyleClass().add(future ? "heat-future" : day.level() < 0 ? "heat-none" : "heat-" + day.level());
            if (day.date().equals(today)) {
                cell.getStyleClass().add("heat-today");
            }
            if (!future) {
                Tooltip.install(cell, new Tooltip(Formats.shortDate(day.date(), today) + ": "
                        + (day.scheduled() == 0 ? "nothing scheduled" : day.completed() + " of " + day.scheduled() + " done")));
            }
            add(cell, column, row);
        }
    }

    private static Label label(String text) {
        Label label = new Label(text);
        label.getStyleClass().addAll("text-tertiary", "heat-label");
        label.setMinWidth(Region.USE_PREF_SIZE);
        return label;
    }
}
