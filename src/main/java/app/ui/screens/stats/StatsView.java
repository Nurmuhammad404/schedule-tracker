package app.ui.screens.stats;

import app.service.TaskStreak;
import app.service.TrendPoint;
import app.ui.Formats;
import app.ui.ScreenView;
import app.ui.Segmented;
import app.ui.Spacing;
import app.ui.Ui;
import app.ui.ViewModel;
import app.ui.screens.stats.StatsViewModel.Period;
import app.ui.screens.stats.StatsViewModel.Snapshot;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Metrics, category hours, goals, planned-vs-tracked trend, completion heatmap and streaks. */
public final class StatsView implements ScreenView {

    private final StatsViewModel viewModel;
    private final Node root;

    private final Label subtitle = Ui.label("", "text-secondary", "text-headline");
    private final Label tracked = Ui.label("—", "text-title");
    private final Label trackedDetail = Ui.label("", "text-secondary", "text-callout");
    private final Label completion = Ui.label("—", "text-title");
    private final Label completionDetail = Ui.label("", "text-secondary", "text-callout");
    private final Label dayStreak = Ui.label("—", "text-title");
    private final Label overloads = Ui.label("—", "text-title");
    private final Label overloadsDetail = Ui.label("", "text-secondary", "text-callout");
    private final CategoryBars categoryBars = new CategoryBars();
    private final GoalList goals = new GoalList();
    private final Heatmap heatmap = new Heatmap();
    private final VBox streaks = new VBox(Spacing.S);
    private final CategoryAxis trendX = new CategoryAxis();
    private final NumberAxis trendY = new NumberAxis();
    private final LineChart<String, Number> trend = new LineChart<>(trendX, trendY);

    public StatsView(StatsViewModel viewModel) {
        this.viewModel = viewModel;

        Segmented<Period> period = new Segmented<>(viewModel.periodProperty(), List.of(Period.values()), Period::label);
        Node header = Ui.row(Spacing.S, Ui.column(Spacing.XS, Ui.label("Stats", "text-large-title"), subtitle),
                Ui.grow(), period);

        HBox metrics = Ui.row(Spacing.M,
                metric("Tracked", tracked, trackedDetail),
                metric("Completion", completion, completionDetail),
                metric("Day streak", dayStreak, Ui.label("days with everything done", "text-secondary", "text-callout")),
                metric("Overloaded days", overloads, overloadsDetail));

        trend.setAnimated(false);
        trend.setCreateSymbols(true);
        trend.setLegendVisible(true);
        trend.setPrefHeight(240);
        trend.setMinHeight(200);
        trendY.setLabel("Hours");
        trendY.setForceZeroInRange(true);
        trend.getStyleClass().add("trend-chart");

        VBox hoursCard = card("Hours by category", categoryBars);
        VBox goalsCard = card("Weekly goals", goals);
        HBox.setHgrow(hoursCard, Priority.ALWAYS);
        HBox.setHgrow(goalsCard, Priority.ALWAYS);
        hoursCard.setPrefWidth(0);
        goalsCard.setPrefWidth(0);
        HBox columns = new HBox(Spacing.M, hoursCard, goalsCard);

        Label heatmapLegend = Ui.label("Darker squares mean more of that day’s tasks were completed.",
                "text-tertiary", "text-caption");
        VBox content = Ui.column(Spacing.L, metrics, columns, card("Planned vs. tracked", trend),
                card("Completion, last 26 weeks", heatmap, heatmapLegend), card("Streaks", streaks));

        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("plain-scroll");
        root = Ui.screen(header, scroll);

        viewModel.snapshotProperty().addListener((obs, old, snapshot) -> show(snapshot));
    }

    @Override
    public Node root() {
        return root;
    }

    @Override
    public ViewModel viewModel() {
        return viewModel;
    }

    private void show(Snapshot s) {
        subtitle.setText(s.rangeText());
        tracked.setText(Formats.duration(s.tracked()));
        trackedDetail.setText("of " + Formats.duration(s.planned()) + " planned");
        completion.setText(s.completionRate());
        completionDetail.setText(s.completed() + " of " + s.scheduled() + " occurrences");
        dayStreak.setText(String.valueOf(s.dayStreak()));
        overloads.setText(String.valueOf(s.overloadedDays()));
        overloadsDetail.setText("planned over " + Formats.duration(s.dailyLimit()));
        overloads.getStyleClass().remove("text-warning");
        if (s.overloadedDays() > 0) {
            overloads.getStyleClass().add("text-warning");
        }
        categoryBars.show(s.hours());
        goals.show(s.goals());
        heatmap.show(s.heatmap(), s.today());
        showTrend(s);
        showStreaks(s.streaks());
    }

    private void showTrend(Snapshot s) {
        XYChart.Series<String, Number> planned = new XYChart.Series<>();
        planned.setName("Planned");
        XYChart.Series<String, Number> actual = new XYChart.Series<>();
        actual.setName("Tracked");
        for (TrendPoint point : s.trend()) {
            String label = s.granularity() == TrendPoint.Granularity.DAY ? Formats.shortDay(point.start())
                    : Formats.dateRange(point.start(), point.end()).replaceAll(", \\d{4}$", "");
            planned.getData().add(new XYChart.Data<>(label, point.planned().toMinutes() / 60.0));
            actual.getData().add(new XYChart.Data<>(label, point.tracked().toMinutes() / 60.0));
        }
        trend.getData().setAll(List.of(planned, actual));
    }

    private void showStreaks(List<TaskStreak> list) {
        streaks.getChildren().clear();
        if (list.isEmpty()) {
            streaks.getChildren().add(Ui.label("Complete a repeating task a few times to start a streak.", "text-secondary"));
            return;
        }
        for (TaskStreak streak : list) {
            int current = streak.streak().current();
            streaks.getChildren().add(Ui.row(Spacing.S, Ui.label(streak.task().title()), Ui.grow(),
                    Ui.label(current + " in a row", current > 0 ? "streak-current" : "text-tertiary"),
                    Ui.label("best " + streak.streak().longest(), "text-secondary", "text-callout")));
        }
    }

    private static VBox metric(String title, Label value, Label detail) {
        VBox card = Ui.column(Spacing.XS, Ui.label(title, "text-secondary", "text-callout"), value, detail);
        card.getStyleClass().add("card");
        HBox.setHgrow(card, Priority.ALWAYS);
        card.setPrefWidth(0);
        return card;
    }

    private static VBox card(String title, Node... content) {
        VBox card = Ui.column(Spacing.M, Ui.label(title, "section-title"));
        card.getChildren().addAll(content);
        card.getStyleClass().add("card");
        return card;
    }
}
