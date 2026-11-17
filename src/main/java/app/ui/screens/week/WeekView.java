package app.ui.screens.week;

import app.ui.Icons;
import app.ui.ScreenView;
import app.ui.Spacing;
import app.ui.Ui;
import app.ui.ViewModel;
import app.ui.editor.TaskEditorDialog;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/** Time-blocking week: navigation, weekly totals, and the calendar grid. */
public final class WeekView implements ScreenView {

    private final WeekViewModel viewModel;
    private final Node root;

    public WeekView(WeekViewModel viewModel) {
        this.viewModel = viewModel;

        Label title = Ui.label("Week", "text-large-title");
        Label range = Ui.label("", "text-secondary", "text-headline");
        range.textProperty().bind(viewModel.rangeTextProperty());
        Button previous = iconButton(Icons.CHEVRON_LEFT, "Previous week (⌘[)", viewModel::previousWeek);
        Button next = iconButton(Icons.CHEVRON_RIGHT, "Next week (⌘])", viewModel::nextWeek);
        Button thisWeek = new Button("This Week");
        thisWeek.setTooltip(new Tooltip("Go to this week (⌘T)"));
        thisWeek.setOnAction(e -> viewModel.thisWeek());
        Node header = Ui.row(Spacing.S, Ui.column(Spacing.XS, title, range), Ui.grow(), previous, thisWeek, next);

        Label summary = Ui.label("", "text-secondary", "text-callout");
        summary.textProperty().bind(viewModel.summaryProperty());
        Label legend = Ui.label("Bars on each day’s right edge show tracked time. Drag blocks to reschedule, "
                + "drag the bottom edge to change planned time.", "text-tertiary", "text-caption");

        WeekCalendar calendar = new WeekCalendar(viewModel);
        VBox.setVgrow(calendar, Priority.ALWAYS);
        VBox body = Ui.column(Spacing.S, Ui.row(Spacing.M, summary, Ui.grow(), legend), calendar);
        root = Ui.screen(header, body);

        viewModel.setOnOpenEditor(editor -> TaskEditorDialog.show(root.getScene().getWindow(), editor));
        Timeline minutely = new Timeline(new KeyFrame(Duration.minutes(1), e -> calendar.refreshNow()));
        minutely.setCycleCount(Animation.INDEFINITE);
        minutely.play();
    }

    @Override
    public Node root() {
        return root;
    }

    @Override
    public ViewModel viewModel() {
        return viewModel;
    }

    private static Button iconButton(String icon, String tooltip, Runnable action) {
        Button button = new Button();
        button.setGraphic(Icons.icon(icon));
        button.getStyleClass().add("flat");
        button.setTooltip(new Tooltip(tooltip));
        button.setOnAction(e -> action.run());
        return button;
    }
}
